package com.sdp.enterprise.ops;

import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.enterprise.status.StatusActorType;
import java.time.LocalDateTime;

/**
 * 板块状态的一次变化，连同是谁操作的、运营写的依据。取自状态变更事件表（T-M1-07）。
 *
 * @param enterpriseId  企业标识
 * @param statusVersion 变化以后的状态版本号
 * @param transition    发生的转换
 * @param fromStatus    变化前的状态；第一次进入板块时为 null
 * @param toStatus      变化后的状态
 * @param actorType     状态机里这次转换的触发方
 * @param actorUserId   动手的那个人；系统任务自动做的为 null
 * @param reason        依据；运营的操作才有
 * @param occurredAt    变化的时间
 */
public record StatusChange(long enterpriseId, long statusVersion, SectorTransition transition, SectorStatus fromStatus,
        SectorStatus toStatus, StatusActorType actorType, Long actorUserId, String reason,
        LocalDateTime occurredAt) {

    /**
     * 这次变化是谁操作的，给人看的。和 {@link #actorType} 只有一处不一样：运营办理退出走的是“冷静期结束”这条转换，
     * 状态机里它的触发方是系统；有人动手办的（记了操作人）就是运营办的，调度任务到时间自动办的才是系统。
     */
    public StatusActorType operatedBy() {
        if (actorType == StatusActorType.SYSTEM && transition == SectorTransition.COMPLETE_EXIT
                && actorUserId != null) {
            return StatusActorType.OPERATOR;
        }
        return actorType;
    }

    /** 依据是人写的文字，不进日志。 */
    @Override
    public String toString() {
        return "StatusChange[enterpriseId=" + enterpriseId + ", statusVersion=" + statusVersion + ", transition="
                + transition + ", actorType=" + actorType + "]";
    }
}
