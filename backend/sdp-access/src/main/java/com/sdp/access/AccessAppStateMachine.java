package com.sdp.access;

import com.sdp.common.error.BizException;
import java.util.List;
import java.util.Optional;

/**
 * 应用与密钥的状态机（PRD 04 的 SM-06）。创建以后是启用，此外只有五条转换，一条不多一条不少：
 *
 * <pre>
 * 启用   --发起轮换--&gt;   轮换中
 * 轮换中 --并行期结束--&gt; 启用
 * 启用   --停用--&gt;       已停用
 * 轮换中 --停用--&gt;       已停用
 * 已停用 --重新启用--&gt;   启用
 * </pre>
 *
 * 企业暂停或退出板块时应用的状态不变（SM-06 的说明），所以这里没有和板块状态有关的转换。
 */
public final class AccessAppStateMachine {

    /** 一条转换。 */
    public record Transition(AccessAppStatus from, AccessAppAction action, AccessAppStatus to) {
    }

    /** 创建以后的状态。 */
    public static final AccessAppStatus INITIAL = AccessAppStatus.ENABLED;

    private static final List<Transition> TRANSITIONS = List.of(
            new Transition(AccessAppStatus.ENABLED, AccessAppAction.ROTATE, AccessAppStatus.ROTATING),
            new Transition(AccessAppStatus.ROTATING, AccessAppAction.FINISH_ROTATION, AccessAppStatus.ENABLED),
            new Transition(AccessAppStatus.ENABLED, AccessAppAction.DISABLE, AccessAppStatus.DISABLED),
            new Transition(AccessAppStatus.ROTATING, AccessAppAction.DISABLE, AccessAppStatus.DISABLED),
            new Transition(AccessAppStatus.DISABLED, AccessAppAction.ENABLE, AccessAppStatus.ENABLED));

    private AccessAppStateMachine() {
    }

    public static List<Transition> transitions() {
        return TRANSITIONS;
    }

    /** 从这个状态做这个动作会到哪个状态；没有这条转换时为空。 */
    public static Optional<AccessAppStatus> next(AccessAppStatus from, AccessAppAction action) {
        return TRANSITIONS.stream().filter(t -> t.from() == from && t.action() == action).map(Transition::to)
                .findFirst();
    }

    /** 同上，没有这条转换时报 3841。 */
    public static AccessAppStatus require(AccessAppStatus from, AccessAppAction action) {
        return next(from, action)
                .orElseThrow(() -> new BizException(AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED));
    }

    public static boolean allowed(AccessAppStatus from, AccessAppAction action) {
        return next(from, action).isPresent();
    }
}
