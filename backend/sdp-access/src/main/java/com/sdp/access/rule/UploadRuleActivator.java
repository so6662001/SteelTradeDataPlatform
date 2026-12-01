package com.sdp.access.rule;

import com.sdp.access.AccessTime;
import com.sdp.access.rule.persistence.biz.JdbcUploadRuleStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.error.BizException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 到生效时间，把待生效的规则版本标成生效中，同时把原来生效中的那个标成已失效（SM-09 的“到生效时间”“新版本生效”两条）。
 * 到时间执行的入口：{@link UploadRuleScheduler} 定时调 {@link #activateDue}；企业自己改规则以前，
 * {@link UploadRuleService} 也会先调 {@link #settle} 把本企业到期的标掉。
 *
 * <p>某一刻执行哪个版本不等这个任务：过滤和给 ERP 的查询只看生效时间，到了时间新版本就在执行，
 * 任务晚跑几分钟只是状态晚一点改、留痕晚一点记。
 *
 * <p>几个实例同时跑也没事：改状态是带条件的更新，同一个版本只有一个实例改得成，别的在留痕里记一条失败。
 * 不发通知：PRD 08 第 8 节没有上传条件规则的通知事件。
 */
public class UploadRuleActivator {

    /** 留痕里系统任务的名字。 */
    public static final String TASK = "upload-rule-activate";

    private static final Logger log = LoggerFactory.getLogger(UploadRuleActivator.class);

    private final JdbcUploadRuleStore versions;
    private final TransactionOperations bizTransaction;
    private final AuditLogger auditLogger;
    private final Clock clock;

    public UploadRuleActivator(JdbcUploadRuleStore versions, TransactionOperations bizTransaction,
            AuditLogger auditLogger, Clock clock) {
        this.versions = versions;
        this.bizTransaction = bizTransaction;
        this.auditLogger = auditLogger;
        this.clock = clock;
    }

    /**
     * 把生效时间已经到了的待生效版本标成生效中。
     *
     * @param limit 这一次最多处理多少个
     * @return 处理成了多少个
     */
    public int activateDue(int limit) {
        List<UploadRuleVersion> due = versions.due(AccessTime.now(clock), limit);
        int activated = 0;
        for (UploadRuleVersion each : due) {
            try {
                AuditActors.runAs(AuditActor.systemOnBehalfOf(each.enterpriseId(), TASK), () -> activate(each));
                activated++;
            } catch (RuntimeException e) {
                // 不带异常的消息：只说哪一个、什么类型的错
                log.warn("规则版本到期生效的处理没有做成，下一轮再试。versionId={} 原因={}", each.versionId(),
                        e.getClass().getSimpleName());
            }
        }
        return activated;
    }

    /**
     * 这家企业这种数据类型有到了生效时间还标着待生效的版本，就现在标掉；没有就什么都不做。
     * 留痕记在系统任务名下（替这家企业做的），不记在正在操作的人名下。
     */
    public void settle(long enterpriseId, UploadRuleDataType dataType) {
        LocalDateTime now = AccessTime.now(clock);
        versions.open(enterpriseId, dataType)
                .filter(open -> open.status() == UploadRuleStatus.PENDING && !open.effectiveAt().isAfter(now))
                .ifPresent(open -> AuditActors.runAs(AuditActor.systemOnBehalfOf(enterpriseId, TASK),
                        () -> activate(open)));
    }

    /** 调用方已经指定了系统任务的身份。这个版本在这期间被取消了、或者还没有到生效时间，报 3962、3963，留痕里记成失败。 */
    UploadRuleVersion activate(UploadRuleVersion current) {
        UploadRuleStateMachine.require(current.status(), UploadRuleAction.ACTIVATE);
        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_RULE_CHANGE)
                .object(UploadRuleService.OBJECT_VERSION, current.versionId())
                .targetEnterprise(current.enterpriseId())
                .summary("上传条件规则（" + current.dataType().label() + "）的新版本到生效时间，已生效").build();
        return auditLogger.call(event, op -> {
            LocalDateTime now = AccessTime.now(clock);
            UploadRuleVersion after = bizTransaction.execute(tx -> {
                if (!versions.activate(current.versionId(), now)) {
                    throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
                }
                // 原来生效中的那个被取代（生效中 → 已失效）；第一次设规则的企业没有
                versions.retireActive(current.enterpriseId(), current.dataType(), current.versionId(), now);
                return versions.find(current.versionId())
                        .orElseThrow(() -> new BizException(UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND));
            });
            op.before(UploadRuleService.versionValues(current));
            op.after(UploadRuleService.versionValues(after));
            return after;
        });
    }
}
