package com.sdp.access.setting;

import com.sdp.common.error.BizException;
import java.util.List;
import java.util.Optional;

/**
 * 上传粒度切换的状态机（PRD 04 的 SM-10）。三条转换，一条不多一条不少：
 *
 * <pre>
 * （没有）  --企业管理员提交，指定生效业务日期--&gt; 待生效
 * 待生效    --到生效业务日期（系统）--&gt;           已生效
 * 待生效    --生效前取消（企业管理员）--&gt;         已取消
 * </pre>
 *
 * 已生效、已取消都是终点，从它们出发没有任何转换：要改回去只能再提交一次新的切换。
 */
public final class UploadGrainSwitchStateMachine {

    /**
     * 一条转换。
     *
     * @param from 从哪个状态出发；提交时还没有这次切换，为 null
     */
    public record Transition(UploadGrainSwitchStatus from, UploadGrainSwitchAction action,
                             UploadGrainSwitchStatus to) {
    }

    /** 提交以后的状态。 */
    public static final UploadGrainSwitchStatus INITIAL = UploadGrainSwitchStatus.PENDING;

    private static final List<Transition> TRANSITIONS = List.of(
            new Transition(null, UploadGrainSwitchAction.SUBMIT, INITIAL),
            new Transition(UploadGrainSwitchStatus.PENDING, UploadGrainSwitchAction.ACTIVATE,
                    UploadGrainSwitchStatus.ACTIVE),
            new Transition(UploadGrainSwitchStatus.PENDING, UploadGrainSwitchAction.CANCEL,
                    UploadGrainSwitchStatus.CANCELLED));

    private UploadGrainSwitchStateMachine() {
    }

    public static List<Transition> transitions() {
        return TRANSITIONS;
    }

    /** 从这个状态做这个动作会到哪个状态；没有这条转换时为空。from 为 null 表示还没有这次切换。 */
    public static Optional<UploadGrainSwitchStatus> next(UploadGrainSwitchStatus from,
            UploadGrainSwitchAction action) {
        return TRANSITIONS.stream().filter(t -> t.from() == from && t.action() == action).map(Transition::to)
                .findFirst();
    }

    /** 同上，没有这条转换时报 3942。 */
    public static UploadGrainSwitchStatus require(UploadGrainSwitchStatus from, UploadGrainSwitchAction action) {
        return next(from, action)
                .orElseThrow(() -> new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_TRANSITION_NOT_ALLOWED));
    }

    public static boolean allowed(UploadGrainSwitchStatus from, UploadGrainSwitchAction action) {
        return next(from, action).isPresent();
    }
}
