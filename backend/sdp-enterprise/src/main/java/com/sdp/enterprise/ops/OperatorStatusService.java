package com.sdp.enterprise.ops;

import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.error.BizException;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusService;
import com.sdp.enterprise.status.StatusActorType;
import java.time.Clock;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 运营的状态管理：暂停板块服务、恢复为正常、办理退出（OP-01，SM-04 的说明，PRD 09 第 6.4 节第 1 条）。
 *
 * <p>状态怎么变、能不能变、留痕、发事件，全在 {@link SectorStatusService} 和它后面的状态机里，这里不另写一套：
 * 运营暂停发出的事件和企业自己暂停的是同一种，订阅方（名额冻结、带动厂家看到的状态）不用区分。这里只多管两件事：
 * <ul>
 *   <li>“运营暂停”有开关（{@link EnterpriseOpsProperties#isOperatorPauseEnabled()}），没启用时报 3681；</li>
 *   <li>告诉页面现在能做哪些操作（{@link #availableActions}），页面按它决定按钮能不能点。</li>
 * </ul>
 *
 * <p>三个操作都要有“企业管理、名录管理”的操作权限，都必须写依据（3665），PRD 没有要求复核，不加复核。
 * 谁暂停的谁恢复（3666）：运营暂停的企业管理员恢复不了，企业自己暂停的运营恢复不了。
 */
public class OperatorStatusService {

    private final SectorStatusService statuses;
    private final BooleanSupplier operatorPauseEnabled;
    private final Clock clock;

    public OperatorStatusService(SectorStatusService statuses, BooleanSupplier operatorPauseEnabled, Clock clock) {
        this.statuses = statuses;
        this.operatorPauseEnabled = operatorPauseEnabled;
        this.clock = clock;
    }

    public boolean operatorPauseEnabled() {
        return operatorPauseEnabled.getAsBoolean();
    }

    /** 暂停板块服务。先看权限再看开关：没有权限的人不该知道开关开没开。 */
    public DownstreamStatus pause(long enterpriseId, String reason) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        if (!operatorPauseEnabled()) {
            throw new BizException(EnterpriseErrorCode.OPERATOR_PAUSE_DISABLED);
        }
        return statuses.pauseByOperator(enterpriseId, reason);
    }

    /** 恢复为正常。不受开关影响。 */
    public DownstreamStatus resume(long enterpriseId, String reason) {
        return statuses.resumeByOperator(enterpriseId, reason);
    }

    /** 办理退出：给已经申请退出、冷静期已满的企业办结。不受开关影响。 */
    public DownstreamStatus completeExit(long enterpriseId, String reason) {
        return statuses.completeExitByOperator(enterpriseId, reason);
    }

    /**
     * 运营现在能对这家企业做哪些操作。只是给页面看的；提交时状态机还会再判断一遍，以那里为准。
     */
    public List<OperatorStatusAction> availableActions(DownstreamStatus status) {
        if (status.status() == SectorStatus.NORMAL) {
            return operatorPauseEnabled() ? List.of(OperatorStatusAction.PAUSE) : List.of();
        }
        if (status.status() == SectorStatus.PAUSED) {
            return status.pausedBy() == StatusActorType.OPERATOR ? List.of(OperatorStatusAction.RESUME) : List.of();
        }
        if (status.status() == SectorStatus.EXITING && status.coolingOffEndsAt() != null
                && !EnterpriseTime.now(clock).isBefore(status.coolingOffEndsAt())) {
            return List.of(OperatorStatusAction.COMPLETE_EXIT);
        }
        return List.of();
    }
}
