package com.sdp.enterprise.status;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditSide;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.IdentityType;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.ports.certification.EnterpriseCertification;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 改变下游企业的板块状态（SM-04）。状态只能从这里改。
 *
 * <p>每次改变都是：按 {@link SectorStateMachine} 判断能不能走；在一个业务库事务里带条件更新状态
 * （库里的状态和版本号还是刚读到的才改，并发时只有一个成功，别的报 3663）并写一个待发出的状态变更事件；
 * 事务提交以后把事件交给订阅方。整个过程留痕，填被操作企业。
 *
 * <p>三类入口：
 * <ul>
 *   <li>企业管理员的：企业取登录的人所属的企业，不接受传入；要有“暂停与退出”的操作权限；</li>
 *   <li>运营的：要有“企业管理、名录管理”的操作权限，要写依据；</li>
 *   <li>内部的（准入通过、首次有效报送、冷静期结束）：给别的流程和调度任务调用，权限由调用的流程负责，
 *       这里只按当前的操作主体（平台人员或系统任务）核对 SM-04 允许谁触发。</li>
 * </ul>
 */
public class SectorStatusService {

    static final String OBJECT_SECTOR_STATUS = "ENTERPRISE_SECTOR_STATUS";
    static final String TASK_COMPLETE_EXIT = "enterprise-exit-completion";

    private static final Logger log = LoggerFactory.getLogger(SectorStatusService.class);

    private final JdbcSectorStatusStore statuses;
    private final SectorStatusEventStore events;
    private final SectorStatusEventDispatcher dispatcher;
    private final EnterpriseProfileService profiles;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;
    private final Duration coolingOff;

    public SectorStatusService(JdbcSectorStatusStore statuses, SectorStatusEventStore events,
            SectorStatusEventDispatcher dispatcher, EnterpriseProfileService profiles, IdGenerator ids,
            AuditLogger auditLogger, TransactionOperations bizTransaction, Clock clock, Duration coolingOff) {
        this.statuses = statuses;
        this.events = events;
        this.dispatcher = dispatcher;
        this.profiles = profiles;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
        this.coolingOff = coolingOff;
    }

    /** 企业管理员暂停自己企业的上传。impactAcknowledged 是“已阅读影响提示”，没有读过报 3664。 */
    public DownstreamStatus pauseByEnterpriseAdmin(boolean impactAcknowledged) {
        CurrentUser admin = requireEnterpriseAdmin();
        return change(admin.enterpriseId(), SectorCommand.enterprisePause(impactAcknowledged), admin.userId());
    }

    /** 企业管理员恢复上传。运营暂停的不能由企业恢复，报 3666。 */
    public DownstreamStatus resumeByEnterpriseAdmin() {
        CurrentUser admin = requireEnterpriseAdmin();
        return change(admin.enterpriseId(), SectorCommand.of(SectorTransition.RESUME, StatusActorType.ENTERPRISE),
                admin.userId());
    }

    /** 企业管理员申请退出板块，进入冷静期。 */
    public DownstreamStatus requestExitByEnterpriseAdmin() {
        CurrentUser admin = requireEnterpriseAdmin();
        return change(admin.enterpriseId(),
                SectorCommand.of(SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE), admin.userId());
    }

    /** 企业管理员在冷静期内撤回退出，回到“已暂停”，要再手动恢复。冷静期已经结束报 3668。 */
    public DownstreamStatus withdrawExitByEnterpriseAdmin() {
        CurrentUser admin = requireEnterpriseAdmin();
        return change(admin.enterpriseId(),
                SectorCommand.of(SectorTransition.WITHDRAW_EXIT, StatusActorType.ENTERPRISE), admin.userId());
    }

    /** 运营暂停一家企业的板块服务。必须写依据，没写报 3665。效果和企业自己暂停一样。 */
    public DownstreamStatus pauseByOperator(long enterpriseId, String reason) {
        CurrentUser operator = Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        return change(enterpriseId,
                SectorCommand.withReason(SectorTransition.PAUSE, StatusActorType.OPERATOR, reason),
                operator.userId());
    }

    /** 运营把自己暂停的企业恢复为正常。必须写依据；企业自己暂停的不能由运营恢复，报 3666。 */
    public DownstreamStatus resumeByOperator(long enterpriseId, String reason) {
        CurrentUser operator = Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        return change(enterpriseId,
                SectorCommand.withReason(SectorTransition.RESUME, StatusActorType.OPERATOR, reason),
                operator.userId());
    }

    /**
     * 运营办理退出（T-M1-12）：给已经申请退出、冷静期已满的企业办结，变成“已退出”。必须写依据，没写报 3665。
     *
     * <p>走的还是 SM-04 的“冷静期结束”这一条转换，条件不变：企业不在退出冷静期报 3662，冷静期没结束报 3667。
     * 这条转换在状态机里的触发方是系统（冷静期结束这件事是时间到了，不是谁决定的），这里不改：运营只是在时间到了以后
     * 动手办结，发出的事件和调度任务办结的一模一样。是运营办的、依据是什么，记在审计（操作人是登录的运营）
     * 和状态变更事件的 actor_user_id、reason 两列里。运营不能替没有申请退出的企业发起退出。
     */
    public DownstreamStatus completeExitByOperator(long enterpriseId, String reason) {
        CurrentUser operator = Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        if (EnterpriseText.optional(reason) == null) {
            throw new BizException(EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        }
        return change(enterpriseId,
                SectorCommand.withReason(SectorTransition.COMPLETE_EXIT, StatusActorType.SYSTEM, reason),
                operator.userId());
    }

    /**
     * 准入通过：企业进入板块，状态是“入驻中”。已退出的企业重新认证、签约、联调以后再进来也走这里。
     * 同一个事务里给企业建档（或者加上下游身份）。企业必须已经通过货袋子的企业认证，没有通过报 3281。
     *
     * <p>内部入口。操作主体必须是平台人员或系统任务。
     *
     * @param source 入驻来源；不知道传 null
     */
    public DownstreamStatus admit(long enterpriseId, EnterpriseSource source) {
        AuditActor actor = currentActor();
        StatusActorType actorType = platformOrSystem(actor);
        EnterpriseCertification cert = profiles.requireCertified(enterpriseId);
        Optional<DownstreamStatus> current = statuses.find(enterpriseId);
        SectorTransition transition = current.isPresent() ? SectorTransition.READMIT : SectorTransition.ADMIT;
        return change(enterpriseId, current.orElse(null), SectorCommand.of(transition, actorType), actor.userId(),
                now -> profiles.ensureIdentityInTransaction(cert, IdentityType.DOWNSTREAM, source, now));
    }

    /** 这家企业完成了首次有效报送：入驻中变成正常。内部入口，操作主体必须是系统任务。 */
    public DownstreamStatus markFirstValidReport(long enterpriseId) {
        AuditActor actor = currentActor();
        return change(enterpriseId, SectorCommand.of(SectorTransition.FIRST_VALID_REPORT, platformOrSystem(actor)),
                actor.userId());
    }

    /** 冷静期结束，退出完成。内部入口，操作主体必须是系统任务；冷静期还没结束报 3667。 */
    public DownstreamStatus completeExit(long enterpriseId) {
        AuditActor actor = currentActor();
        return change(enterpriseId, SectorCommand.of(SectorTransition.COMPLETE_EXIT, platformOrSystem(actor)),
                actor.userId());
    }

    /**
     * 把冷静期已经到了的企业办结退出，最多 limit 家。给调度任务用，以系统任务的名义留痕。
     * 一家没办成（比如企业刚好撤回了）不影响别家。
     *
     * @return 办结了几家
     */
    public int completeDueExits(int limit) {
        List<Long> due = statuses.findDueExits(EnterpriseTime.now(clock), limit);
        int completed = 0;
        for (long enterpriseId : due) {
            try {
                AuditActors.runAs(AuditActor.system(TASK_COMPLETE_EXIT), () -> completeExit(enterpriseId));
                completed++;
            } catch (BizException e) {
                log.info("冷静期结束的退出没有办结，下一轮再看。enterpriseId={} code={}", enterpriseId,
                        e.errorCode().code());
            }
        }
        return completed;
    }

    private DownstreamStatus change(long enterpriseId, SectorCommand command, Long actorUserId) {
        DownstreamStatus current = statuses.find(enterpriseId)
                .orElseThrow(() -> new BizException(profiles.find(enterpriseId).isPresent()
                        ? EnterpriseErrorCode.NOT_DOWNSTREAM_ENTERPRISE : EnterpriseErrorCode.ENTERPRISE_NOT_FOUND));
        return change(enterpriseId, current, command, actorUserId, now -> { });
    }

    private DownstreamStatus change(long enterpriseId, DownstreamStatus current, SectorCommand command,
            Long actorUserId, InTransaction before) {
        // 先按规则算一遍，不允许的在留痕“开始”之前就拒绝；留痕里只有真的动了手的操作
        SectorStateMachine.next(enterpriseId, current, command, EnterpriseTime.now(clock), coolingOff);
        String reason = EnterpriseText.optional(command.reason());

        AuditEvent.Builder audit = AuditEvent.of(AuditAction.ENTERPRISE_STATUS_CHANGE)
                .object(OBJECT_SECTOR_STATUS, enterpriseId).targetEnterprise(enterpriseId)
                .summary("板块状态变更：" + command.transition().label());
        if (reason != null) {
            audit.reason(reason);
        }
        DownstreamStatus changed = auditLogger.call(audit.build(), op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            DownstreamStatus next = SectorStateMachine.next(enterpriseId, current, command, now, coolingOff);
            before.run(now);
            if (current == null) {
                try {
                    statuses.insert(next, now);
                } catch (DuplicateKeyException e) {
                    throw new BizException(EnterpriseErrorCode.SECTOR_STATUS_CONFLICT);
                }
            } else if (!statuses.transit(current, next, now)) {
                throw new BizException(EnterpriseErrorCode.SECTOR_STATUS_CONFLICT);
            }
            events.append(new SectorStatusChangedEvent(ids.nextId(), enterpriseId, command.transition(),
                    current == null ? null : current.status(), next.status(), next.statusVersion(), now,
                    command.actor(), next.pausedBy(), next.coolingOffEndsAt()), actorUserId, reason);
            op.before(values(current));
            op.after(values(next));
            return next;
        }));
        dispatcher.dispatchAfterCommit(enterpriseId);
        return changed;
    }

    private static CurrentUser requireEnterpriseAdmin() {
        return Permissions.require(Feature.DN_PAUSE_EXIT, AccessLevel.OPERATE);
    }

    private static AuditActor currentActor() {
        return AuditActors.current().orElseThrow(() -> new BizException(CommonErrorCode.UNAUTHENTICATED));
    }

    /** 内部入口的触发方：系统任务是“系统”，平台人员是“运营”；企业端的人不能走内部入口。 */
    private static StatusActorType platformOrSystem(AuditActor actor) {
        if (actor.type() == AuditActorType.SYSTEM) {
            return StatusActorType.SYSTEM;
        }
        if (actor.type() == AuditActorType.USER && actor.side() == AuditSide.PLATFORM) {
            return StatusActorType.OPERATOR;
        }
        throw new BizException(CommonErrorCode.FORBIDDEN);
    }

    private static AuditValues values(DownstreamStatus status) {
        if (status == null) {
            return AuditValues.none();
        }
        AuditValues.Builder values = AuditValues.builder().put("板块状态", status.status())
                .put("状态版本号", status.statusVersion());
        if (status.pausedBy() != null) {
            values.put("谁暂停的", status.pausedBy());
        }
        if (status.coolingOffEndsAt() != null) {
            values.put("冷静期结束时间", status.coolingOffEndsAt());
        }
        return values.build();
    }

    /** 要和状态更新放在同一个事务里做的事。 */
    @FunctionalInterface
    private interface InTransaction {

        void run(LocalDateTime now);
    }
}
