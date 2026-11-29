package com.sdp.enterprise.status;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * SM-04 的规则：一次请求能不能走、走完以后状态是什么样。纯函数，不读写数据库，所有规则都在这一处。
 */
public final class SectorStateMachine {

    private SectorStateMachine() {
    }

    /**
     * 只看转换表：这一方能不能从现在的状态走这条转换。
     *
     * @param current 现在的状态；还没有板块状态时为 null
     * @return 目标状态
     * @throws BizException 这一方不能触发这条转换报 1102；从现在的状态出发没有这条转换报 3662
     */
    public static SectorStatus target(SectorStatus current, SectorTransition transition, StatusActorType actor) {
        if (!transition.triggers().contains(actor)) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        boolean allowed = current == null ? transition.from().isEmpty() : transition.from().contains(current);
        if (!allowed) {
            throw new BizException(EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
        }
        return transition.to();
    }

    /**
     * 按 SM-04 算出走完以后的状态；不允许时抛出对应的错误码。
     *
     * @param enterpriseId 企业标识
     * @param current      现在的状态；还没有板块状态时为 null
     * @param command      请求
     * @param now          现在的时间（东八区）
     * @param coolingOff   退出冷静期多长
     */
    public static DownstreamStatus next(long enterpriseId, DownstreamStatus current, SectorCommand command,
            LocalDateTime now, Duration coolingOff) {
        SectorTransition transition = command.transition();
        StatusActorType actor = command.actor();
        SectorStatus to = target(current == null ? null : current.status(), transition, actor);
        long version = current == null ? 1 : current.statusVersion() + 1;

        return switch (transition) {
            case ADMIT, READMIT, FIRST_VALID_REPORT -> new DownstreamStatus(enterpriseId, to, version, now, null,
                    null, null);
            case PAUSE -> {
                if (actor == StatusActorType.ENTERPRISE && !command.impactAcknowledged()) {
                    throw new BizException(EnterpriseErrorCode.PAUSE_IMPACT_NOT_ACKNOWLEDGED);
                }
                requireReasonFromOperator(command);
                yield new DownstreamStatus(enterpriseId, to, version, now, actor, null, null);
            }
            case RESUME -> {
                requireReasonFromOperator(command);
                if (pausedBy(current) != actor) {
                    throw new BizException(EnterpriseErrorCode.RESUME_BY_OTHER_PARTY);
                }
                yield new DownstreamStatus(enterpriseId, to, version, now, null, null, null);
            }
            case REQUEST_EXIT -> new DownstreamStatus(enterpriseId, to, version, now,
                    // 从“已暂停”申请退出的，记着原来是谁暂停的，撤回以后还回到那个人的暂停上
                    current.status() == SectorStatus.PAUSED ? pausedBy(current) : null, now, now.plus(coolingOff));
            case WITHDRAW_EXIT -> {
                if (!now.isBefore(current.coolingOffEndsAt())) {
                    throw new BizException(EnterpriseErrorCode.COOLING_OFF_ENDED);
                }
                yield new DownstreamStatus(enterpriseId, to, version, now, pausedBy(current), null, null);
            }
            case COMPLETE_EXIT -> {
                if (now.isBefore(current.coolingOffEndsAt())) {
                    throw new BizException(EnterpriseErrorCode.COOLING_OFF_NOT_ENDED);
                }
                yield new DownstreamStatus(enterpriseId, to, version, now, null, current.exitRequestedAt(),
                        current.coolingOffEndsAt());
            }
        };
    }

    private static void requireReasonFromOperator(SectorCommand command) {
        if (command.actor() == StatusActorType.OPERATOR && (command.reason() == null || command.reason().isBlank())) {
            throw new BizException(EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        }
    }

    /** 没有记是谁暂停的，就是企业自己：撤回退出回到的“已暂停”，SM-04 写的是“须手动恢复上传”，由企业管理员恢复。 */
    private static StatusActorType pausedBy(DownstreamStatus current) {
        return current.pausedBy() == null ? StatusActorType.ENTERPRISE : current.pausedBy();
    }
}
