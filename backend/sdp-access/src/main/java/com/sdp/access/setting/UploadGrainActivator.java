package com.sdp.access.setting;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.setting.persistence.biz.JdbcUploadGrainSwitchStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.error.BizException;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 到生效业务日期把切换标成已生效（SM-10：待生效 → 已生效，由系统触发），并发“粒度切换已生效”的通知（PRD 08 第 8 节，DN-84）。
 * 到时间执行的入口：{@link UploadGrainScheduler} 定时调它，也可以由别的调度直接调 {@link #activateDue}。
 *
 * <p>粒度从哪天起用不等这个任务：{@link UploadGrainTimeline} 只看生效业务日期，到了那一天新粒度就在起作用，
 * 任务晚跑几分钟只是状态晚一点从待生效变成已生效、通知晚一点发。在它标成已生效之前，这个来源系统提交不了新的切换（3946）。
 *
 * <p>几个实例同时跑也没事：改状态是带条件的更新，同一条只有一个实例改得成，别的在留痕里记一条失败；
 * 通知和改状态在同一个业务库事务里，改不成就不发，幂等键是切换的标识。
 *
 * <p>沙箱环境的切换到期一样标成已生效、一样留痕，但不发通知〔自行决定〕：通知的内容只有生效业务日期，
 * 分不出是正式环境还是沙箱环境，沙箱里联调用的切换发出去会被当成正式数据的粒度变了。
 */
public class UploadGrainActivator {

    /** 留痕里系统任务的名字。 */
    public static final String TASK = "upload-grain-activate";

    private static final Logger log = LoggerFactory.getLogger(UploadGrainActivator.class);

    private final JdbcUploadGrainSwitchStore switches;
    private final TransactionOperations bizTransaction;
    private final AuditLogger auditLogger;
    private final NotificationPublisher publisher;
    private final Clock clock;

    public UploadGrainActivator(JdbcUploadGrainSwitchStore switches, TransactionOperations bizTransaction,
            AuditLogger auditLogger, NotificationPublisher publisher, Clock clock) {
        this.switches = switches;
        this.bizTransaction = bizTransaction;
        this.auditLogger = auditLogger;
        this.publisher = publisher;
        this.clock = clock;
    }

    /**
     * 把生效业务日期已经到了的待生效切换标成已生效。
     *
     * @param limit 这一次最多处理多少条
     * @return 处理成了多少条
     */
    public int activateDue(int limit) {
        LocalDate today = AccessTime.now(clock).toLocalDate();
        List<UploadGrainSwitch> due = switches.due(today, limit);
        int activated = 0;
        for (UploadGrainSwitch each : due) {
            try {
                AuditActors.runAs(AuditActor.systemOnBehalfOf(each.enterpriseId(), TASK), () -> activate(each));
                activated++;
            } catch (RuntimeException e) {
                // 不带异常的消息：只说哪一条、什么类型的错
                log.warn("粒度切换到期生效的处理没有做成，下一轮再试。switchId={} 原因={}", each.switchId(),
                        e.getClass().getSimpleName());
            }
        }
        return activated;
    }

    /** 调用方已经指定了系统任务的身份。这条切换在这期间被撤销了、或者还没有到生效业务日期，报 3942、3943，留痕里记成失败。 */
    UploadGrainSwitch activate(UploadGrainSwitch current) {
        UploadGrainSwitchStateMachine.require(current.status(), UploadGrainSwitchAction.ACTIVATE);
        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_SETTING_CHANGE)
                .object(UploadGrainService.OBJECT_SWITCH, current.switchId())
                .targetEnterprise(current.enterpriseId()).summary("上传粒度切换到生效业务日期，已生效").build();
        return auditLogger.call(event, op -> {
            LocalDateTime now = AccessTime.now(clock);
            UploadGrainSwitch after = bizTransaction.execute(tx -> {
                if (!switches.activate(current.switchId(), now.toLocalDate(), now)) {
                    throw new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_CONFLICT);
                }
                if (current.env() == AccessEnv.PROD) {
                    publisher.publish(NotificationRequest.of(NotifyEvent.DN_GRAIN_SWITCH_EFFECTIVE)
                            .enterprise(current.enterpriseId()).dedupKey("grain-switch-" + current.switchId())
                            .occurredOn(current.effectiveDate())
                            .variable("effectiveDate", current.effectiveDate().toString()).build());
                }
                return switches.find(current.switchId())
                        .orElseThrow(() -> new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_NOT_FOUND));
            });
            op.before(UploadGrainService.switchValues(current));
            op.after(UploadGrainService.switchValues(after));
            return after;
        });
    }
}
