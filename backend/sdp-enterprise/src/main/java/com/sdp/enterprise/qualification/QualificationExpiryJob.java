package com.sdp.enterprise.qualification;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 到期检查（US-U04、UP-117）：把过了有效期的资格改成已到期（SM-01 的“有效期届满未通过复核”，调度任务触发），
 * 给快到期的资格发“即将到期”的提醒。
 *
 * <p>可以重复跑、可以几个实例同时跑：改状态带条件（只有一个改得动），提醒先记下“这一档发过了”再发，同一档只发一次。
 * 一家出错不影响别的，下一轮再来。到期复核还在审的资格到了有效期一样改成已到期，复核通过以后回到已通过。
 * 通知事件的词表里没有“已到期”，所以改成已到期时不另发通知。
 */
public class QualificationExpiryJob {

    static final String TASK = "qualification-expiry-check";
    static final String TASK_LABEL = "到期检查任务";

    private static final int BATCH = 200;
    private static final Logger log = LoggerFactory.getLogger(QualificationExpiryJob.class);

    private final JdbcQualificationStore qualifications;
    private final QualificationNotifier notifier;
    private final QualificationProperties properties;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public QualificationExpiryJob(JdbcQualificationStore qualifications, QualificationNotifier notifier,
            QualificationProperties properties, IdGenerator ids, AuditLogger auditLogger,
            TransactionOperations bizTransaction, Clock clock) {
        this.qualifications = qualifications;
        this.notifier = notifier;
        this.properties = properties;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /** 跑一遍。 */
    public Result runOnce() {
        return AuditActors.callAs(AuditActor.system(TASK), () -> {
            LocalDate today = QualificationSupport.today(clock);
            return new Result(expireOverdue(today), remindExpiring(today));
        });
    }

    private int expireOverdue(LocalDate today) {
        int expired = 0;
        while (true) {
            List<MillQualification> batch = qualifications.findOverdue(today, BATCH);
            int done = 0;
            for (MillQualification qualification : batch) {
                done += expire(qualification) ? 1 : 0;
            }
            expired += done;
            // 这一批一份都没改动就停：剩下的是这一轮改不动的，不在这里打转
            if (batch.size() < BATCH || done == 0) {
                return expired;
            }
        }
    }

    private boolean expire(MillQualification qualification) {
        QualificationStatus target = QualificationStateMachine.target(qualification.status(),
                QualificationTransition.EXPIRE, QualificationActor.SCHEDULER);
        AuditEvent event = AuditEvent.of(AuditAction.QUALIFICATION_STATUS_CHANGE)
                .object(QualificationSupport.OBJECT_QUALIFICATION, qualification.qualificationId())
                .targetEnterprise(qualification.enterpriseId()).summary("厂家资格：有效期届满，改为已到期").build();
        try {
            auditLogger.run(event, op -> bizTransaction.executeWithoutResult(tx -> {
                LocalDateTime now = EnterpriseTime.now(clock);
                MillQualification after = QualificationSupport.changed(qualification, target, null, null, null, now);
                if (!qualifications.update(qualification, after, now)) {
                    throw new BizException(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT);
                }
                qualifications.insertRecord(new ReviewRecord(ids.nextId(), qualification.qualificationId(), null,
                        qualification.enterpriseId(), qualification.enterpriseName(), RecordStep.EXPIRE, false, null,
                        qualification.status(), target, QualificationActor.SCHEDULER, null, TASK_LABEL, null,
                        "有效期至 " + qualification.validTo(), now));
                op.before(QualificationSupport.values(qualification));
                op.after(QualificationSupport.values(after));
            }));
            return true;
        } catch (RuntimeException e) {
            log.warn("厂家资格到期检查：这一份没有改成已到期，下一轮再试。qualificationId={}，原因：{}",
                    qualification.qualificationId(), e.toString());
            return false;
        }
    }

    private int remindExpiring(LocalDate today) {
        int reminded = 0;
        // 从最近的一档开始：离到期只剩 5 天、从来没有提醒过的，发 7 天这一档，不再补发 30 天、60 天的
        List<Integer> thresholds = properties.getExpiryRemindDays().stream().sorted().toList();
        for (int days : thresholds) {
            while (true) {
                List<MillQualification> batch = qualifications.findToRemind(today, today.plusDays(days), days, BATCH);
                int done = 0;
                for (MillQualification qualification : batch) {
                    done += remind(qualification, days) ? 1 : 0;
                }
                reminded += done;
                if (batch.size() < BATCH || done == 0) {
                    break;
                }
            }
        }
        return reminded;
    }

    private boolean remind(MillQualification qualification, int days) {
        try {
            Boolean sent = bizTransaction.execute(tx -> {
                if (!qualifications.markReminded(qualification, days, EnterpriseTime.now(clock))) {
                    return false;
                }
                notifier.expiring(qualification, days);
                return true;
            });
            return Boolean.TRUE.equals(sent);
        } catch (RuntimeException e) {
            log.warn("厂家资格到期检查：这一份的到期提醒没有发出，下一轮再试。qualificationId={}，原因：{}",
                    qualification.qualificationId(), e.toString());
            return false;
        }
    }

    /**
     * 跑一遍的结果。
     *
     * @param expired  改成已到期的份数
     * @param reminded 发了即将到期提醒的份数
     */
    public record Result(int expired, int reminded) {
    }
}
