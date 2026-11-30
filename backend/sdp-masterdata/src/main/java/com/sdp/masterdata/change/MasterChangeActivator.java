package com.sdp.masterdata.change;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.masterdata.change.persistence.biz.JdbcMasterChangeStore;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 待生效 → 已生效：到生效日期，下发字典（SM-25）。
 *
 * <p>一张变更单的生效是一个业务库事务：状态改成已生效（带条件：现在还是待生效）、各个操作依次交给所属模块生效、
 * 待回补项补上变更日志的标识、涉及的字典版本号加一。有一步不成整张单回滚，状态还是待生效，记下原因，过一会儿再试
 * （间隔逐次加倍，最长一小时）；SM-25 没有“生效失败”这个状态，所以不另起状态。各模块的事件等事务提交以后才发。
 *
 * <p>业务后台有多个实例时每个实例都会来试，靠带条件的更新保证只生效一次。
 */
public class MasterChangeActivator {

    public static final String TASK_NAME = "主数据变更生效";

    private static final Logger log = LoggerFactory.getLogger(MasterChangeActivator.class);
    private static final int FETCH = 20;
    private static final Duration MAX_BACKOFF = Duration.ofHours(1);

    private final JdbcMasterChangeStore store;
    private final ChangeJson json;
    private final ChangeOpExecutor executor;
    private final NormBackfillService backfill;
    private final DictVersionService dictVersions;
    private final MasterChangeNotifier notifier;
    private final TransactionTemplate bizTransaction;
    private final AuditLogger auditLogger;
    private final ChangeClock clock;

    public MasterChangeActivator(JdbcMasterChangeStore store, ChangeJson json, ChangeOpExecutor executor,
            NormBackfillService backfill, DictVersionService dictVersions, MasterChangeNotifier notifier,
            TransactionTemplate bizTransaction, AuditLogger auditLogger, ChangeClock clock) {
        this.store = store;
        this.json = json;
        this.executor = executor;
        this.backfill = backfill;
        this.dictVersions = dictVersions;
        this.notifier = notifier;
        this.bizTransaction = bizTransaction;
        this.auditLogger = auditLogger;
        this.clock = clock;
    }

    /** 把到了生效日期的变更逐张生效。一张不成不影响别的。返回这一轮生效了几张。 */
    public int activateDue() {
        LocalDateTime now = clock.now();
        int activated = 0;
        for (Long changeId : store.due(now.toLocalDate(), now, FETCH)) {
            if (activate(changeId)) {
                activated++;
            }
        }
        return activated;
    }

    /** 让一张待生效的变更生效。没到生效日期、已经不是待生效的不动，返回 false；生效没成也返回 false。 */
    public boolean activate(long changeId) {
        MasterChange change = store.find(changeId).orElse(null);
        LocalDateTime now = clock.now();
        if (change == null || change.status() != MasterChangeStatus.PENDING_EFFECTIVE
                || change.effectiveDate().isAfter(now.toLocalDate())) {
            return false;
        }
        List<ChangeOp> ops = json.readOps(change.ops());
        MasterChangeImpact impact = json.readImpact(change.impact());
        OpContext context = new OpContext(change.changeNo(), change.submitterId(), change.submitterName(),
                change.reason(), impact == null ? null : impact.history().detail(), change.reviewedAt(),
                change.effectiveDate());
        Set<DictType> dicts = EnumSet.noneOf(DictType.class);
        ops.forEach(op -> dicts.addAll(op.kind().dicts()));
        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE)
                .object(MasterChangeService.AUDIT_OBJECT, changeId).summary("主数据变更生效：" + change.target())
                .reason(change.reason()).refNo(change.changeNo())
                .before(AuditValues.builder().put("status", change.status()).build())
                .after(AuditValues.builder().put("status", MasterChangeStatus.EFFECTIVE)
                        .put("effectiveDate", change.effectiveDate()).put("content", change.content()).build())
                .build();
        try {
            AuditActors.runAs(AuditActor.system(TASK_NAME), () -> auditLogger.run(event,
                    operation -> bizTransaction.executeWithoutResult(tx -> {
                        if (!store.activate(changeId, notifier.hasEffectiveNotices(change), now)) {
                            throw new BizException(MasterChangeErrorCode.STATE_CHANGED);
                        }
                        List<OpResult> results = executor.execute(ops, context, false);
                        backfill.bindLogs(changeId, results);
                        dictVersions.bump(dicts, change.changeNo(), now);
                    })));
        } catch (RuntimeException e) {
            if (e instanceof BizException biz && biz.errorCode() == MasterChangeErrorCode.STATE_CHANGED) {
                log.info("主数据变更 {} 已经由别的实例生效", change.changeNo());
                return false;
            }
            Duration wait = Duration.ofMinutes(1L << Math.min(change.applyAttempts(), 6));
            String reason = e instanceof BizException ? e.getMessage() : "系统出错，见日志";
            store.recordApplyFailure(changeId, reason, now.plus(wait.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : wait),
                    now);
            log.error("主数据变更 {} 到期生效没成，状态仍是待生效，稍后再试", change.changeNo(), e);
            return false;
        }
        log.info("主数据变更 {} 已生效，字典 {} 出了新版本", change.changeNo(), dicts);
        try {
            notifier.dispatch(changeId);
        } catch (RuntimeException e) {
            log.error("主数据变更 {} 生效后的通知没有发完，下一轮再发", change.changeNo(), e);
        }
        return true;
    }
}
