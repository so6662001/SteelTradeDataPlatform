package com.sdp.enterprise.scope;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.QualifiedCategory;
import com.sdp.enterprise.qualification.RegisteredCategory;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 到生效日执行范围变更（SM-02“待生效 → 已执行”，调度任务触发）：增加的把新大类登记到资格上，减少的把大类从资格上移除。
 * 可见范围不存表，由登记的资格大类现算，所以登记一改，{@link QualificationScopeQueries} 读到的范围就跟着变。
 *
 * <p>一张变更单一个业务库事务：带条件改变更单的状态（只有一个改得动）、改资格大类、写操作记录、通知厂家的企业管理员，
 * 一起提交；留痕记在调度任务名下，填被操作的企业。提交以后发 {@link VisibleScopeChanged}，订阅方出错只记日志。
 * 可以重复跑、可以几个实例同时跑；一张出错不影响别的，下一轮再来。
 *
 * <p>资格这时不是“已通过”（暂停、到期）也照常执行：登记的内容要和变更单的结论一致，看不看得到仍然由资格的状态决定。
 * 减少的连带处理（导出停止下载、定时任务和查询方案失效、只因这个大类入池的企业列入移出、预聚合和缓存重建）
 * 在各自的模块里订阅事件做，这里只管资格大类。
 */
public class ScopeChangeExecutor {

    static final String TASK = "scope-change-execute";
    static final String TASK_LABEL = "系统";

    private static final int BATCH = 100;
    private static final Logger log = LoggerFactory.getLogger(ScopeChangeExecutor.class);

    private final JdbcScopeChangeStore changes;
    private final JdbcQualificationStore qualifications;
    private final QualificationScopeQueries scope;
    private final ScopeChangeNotifier notifier;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;
    /** “可见范围变了”的领域事件交给谁；应用里没有人要时什么都不做。 */
    private volatile Consumer<VisibleScopeChanged> publisher = event -> { };

    public ScopeChangeExecutor(JdbcScopeChangeStore changes, JdbcQualificationStore qualifications,
            QualificationScopeQueries scope, ScopeChangeNotifier notifier, IdGenerator ids, AuditLogger auditLogger,
            TransactionOperations bizTransaction, Clock clock) {
        this.changes = changes;
        this.qualifications = qualifications;
        this.scope = scope;
        this.notifier = notifier;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /** “可见范围变了”的领域事件交给谁。由自动配置接到 Spring 的事件发布上；不设就不发。 */
    public void setPublisher(Consumer<VisibleScopeChanged> publisher) {
        this.publisher = Objects.requireNonNull(publisher, "publisher");
    }

    /**
     * 把到了生效日的变更单都执行掉。
     *
     * @return 这一遍执行了几张
     */
    public int executeDue() {
        return AuditActors.callAs(AuditActor.system(TASK), () -> {
            LocalDate today = EnterpriseTime.now(clock).toLocalDate();
            int executed = 0;
            while (true) {
                List<ScopeChange> batch = changes.findDue(today, BATCH);
                int done = 0;
                for (ScopeChange change : batch) {
                    done += execute(change, today) ? 1 : 0;
                }
                executed += done;
                // 这一批一张都没执行成就停：剩下的是这一轮执行不了的，不在这里打转
                if (batch.size() < BATCH || done == 0) {
                    return executed;
                }
            }
        });
    }

    /**
     * 复核通过时生效日已经到了的，当场执行这一张，不等下一轮。触发的一方仍然是调度任务。
     *
     * @return 执行了没有（没到生效日、已经被别的实例执行了都是 false）
     */
    public boolean executeIfDue(long changeId) {
        return AuditActors.callAs(AuditActor.system(TASK), () -> changes.find(changeId)
                .filter(change -> change.status() == ScopeChangeStatus.PENDING_EFFECTIVE)
                .map(change -> execute(change, EnterpriseTime.now(clock).toLocalDate())).orElse(false));
    }

    private boolean execute(ScopeChange change, LocalDate today) {
        if (change.effectiveDate() == null || change.effectiveDate().isAfter(today)) {
            return false;
        }
        ScopeChangeStatus target = ScopeChangeStateMachine.target(change.status(), ScopeChangeTransition.EXECUTE,
                ScopeChangeActor.SCHEDULER);
        AuditEvent event = AuditEvent.of(AuditAction.VISIBLE_SCOPE_CHANGE)
                .object(ScopeChangeService.OBJECT, change.changeId()).targetEnterprise(change.enterpriseId())
                .summary("可见范围变更：到生效日执行（" + change.type().label() + "）").build();
        List<String> codes;
        try {
            codes = auditLogger.call(event, op -> bizTransaction.execute(tx -> {
                LocalDateTime now = EnterpriseTime.now(clock);
                ScopeChange after = change.executed(now);
                if (after.status() != target || !changes.update(change, after, now)) {
                    throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_STATUS_CONFLICT);
                }
                MillQualification qualification = qualifications.find(change.qualificationId())
                        .orElseThrow(() -> new IllegalStateException("变更单的厂家资格不存在"));
                List<ScopeChangeCategory> categories = changes.categoriesOf(change.changeId());
                Map<String, RegisteredCategory> registered = new LinkedHashMap<>();
                qualifications.categoriesOf(change.qualificationId())
                        .forEach(row -> registered.put(row.categoryCode(), row));
                List<String> before = activeCodes(registered.values());
                for (ScopeChangeCategory category : categories) {
                    RegisteredCategory old = registered.get(category.categoryCode());
                    if (change.type() == ScopeChangeType.ADD) {
                        add(change, qualification, category, old, now);
                    } else if (old != null && old.active()) {
                        // 最近一次登记它的申请照原样留着：到期复核要按它找上一次通过时用的证明材料
                        qualifications.removeCategory(change.qualificationId(), category.categoryCode(),
                                old.sourceApplicationId(), now);
                    }
                }
                List<RegisteredCategory> current = qualifications.categoriesOf(change.qualificationId());
                syncFlags(qualification, current, now);
                changes.closeCategories(change.changeId(), now);
                List<String> changed = categories.stream().map(ScopeChangeCategory::categoryCode).toList();
                changes.insertRecord(new ScopeChangeRecord(ids.nextId(), change.changeId(), change.changeNo(),
                        change.buyerName(), change.enterpriseId(), change.enterpriseName(),
                        ScopeChangeAction.EXECUTE, target, ScopeChangeActor.SCHEDULER, null, TASK_LABEL,
                        (change.type() == ScopeChangeType.ADD ? "已加入可见范围：" : "已移出可见范围：")
                                + String.join("、", changed) + "；已通知厂家的企业管理员",
                        now));
                notifier.effective(after);
                op.before(AuditValues.builder().put("变更单状态", change.status()).putCodes("登记的资格品类", before)
                        .build());
                op.after(AuditValues.builder().put("变更单状态", target).put("生效日", change.effectiveDate())
                        .putCodes("登记的资格品类", activeCodes(current)).build());
                return changed;
            }));
        } catch (RuntimeException e) {
            log.warn("范围变更执行：这一张没有执行成，下一轮再试。changeId={}，原因：{}", change.changeId(), e.toString());
            return false;
        }
        publish(change, codes);
        return true;
    }

    private void add(ScopeChange change, MillQualification qualification, ScopeChangeCategory category,
            RegisteredCategory old, LocalDateTime now) {
        if (old != null && old.active()) {
            // 等生效日的这段时间里它已经由别的路登记上了（例如撤销以后重新申请）：以那一次登记为准
            return;
        }
        // 新大类的有效期跟着资格现在的走，到期复核时一起续
        LocalDate validTo = qualification.validTo() == null ? change.effectiveDate() : qualification.validTo();
        qualifications.registerCategory(new RegisteredCategory(change.qualificationId(), change.enterpriseId(),
                category.categoryCode(), category.steel(), category.productIds(), true, change.effectiveDate(),
                validTo, change.applicationId()), now);
    }

    /** 资格上“有没有钢材、有没有非钢材”两个标志跟着登记的大类走；没有变就不动资格这一行。 */
    private void syncFlags(MillQualification qualification, List<RegisteredCategory> current, LocalDateTime now) {
        boolean steel = current.stream().anyMatch(row -> row.active() && row.steel());
        boolean nonSteel = current.stream().anyMatch(row -> row.active() && !row.steel());
        if (steel == qualification.hasSteel() && nonSteel == qualification.hasNonSteel()) {
            return;
        }
        MillQualification next = new MillQualification(qualification.qualificationId(), qualification.enterpriseId(),
                qualification.enterpriseName(), qualification.status(), qualification.statusVersion() + 1, steel,
                nonSteel, qualification.validFrom(), qualification.validTo(), qualification.reasonCode(),
                qualification.statusNote(), qualification.affiliates(), qualification.currentApplicationId(),
                qualification.remindedDays(), qualification.revokeProposal(), qualification.statusChangedAt(),
                qualification.createdAt());
        if (!qualifications.update(qualification, next, now)) {
            // 资格刚被别的操作改了：整张回滚，下一轮按新的样子再执行
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_STATUS_CONFLICT);
        }
    }

    private static List<String> activeCodes(Collection<RegisteredCategory> rows) {
        return rows.stream().filter(RegisteredCategory::active).map(RegisteredCategory::categoryCode).sorted()
                .toList();
    }

    /** 执行已经生效了：订阅方出什么错都不能让这次执行看起来没成。 */
    private void publish(ScopeChange change, List<String> codes) {
        try {
            List<String> scopeAfter = scope.categoriesOfBuyer(change.buyerId()).stream()
                    .map(QualifiedCategory::categoryCode).sorted().toList();
            publisher.accept(new VisibleScopeChanged(change.buyerId(), change.enterpriseId(), change.changeId(),
                    change.type(), codes, change.effectiveDate(), scopeAfter));
        } catch (RuntimeException e) {
            log.error("可见范围变更的事件有订阅方处理失败，变更本身已经执行：changeId={}", change.changeId(), e);
        }
    }
}
