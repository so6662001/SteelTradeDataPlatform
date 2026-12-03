package com.sdp.access.price;

import com.sdp.common.error.BizException;
import java.util.List;
import java.util.Optional;

/**
 * 价格上传的状态机（PRD 04 的 SM-11）。图上七条边，加上图下面那句“开启状态下也可以清除”的两条，一条不多一条不少：
 *
 * <pre>
 * 关闭              --企业管理员确认价格数据授权条款后开启--&gt;  开启·参与披露
 * 关闭              --开启并选择仅自查与对标--&gt;                开启·仅自查与对标
 * 开启·参与披露      --变更披露用途--&gt;                          开启·仅自查与对标
 * 开启·仅自查与对标  --变更披露用途--&gt;                          开启·参与披露
 * 开启·参与披露      --关闭--&gt;                                  关闭
 * 开启·仅自查与对标  --关闭--&gt;                                  关闭
 * 关闭              --清除已上传的价格与金额--&gt;                关闭
 * 开启·参与披露      --清除已上传的价格与金额--&gt;                开启·参与披露（“开启状态下也可以清除”）
 * 开启·仅自查与对标  --清除已上传的价格与金额--&gt;                开启·仅自查与对标（同上）
 * </pre>
 *
 * 已经开启的再开启、已经关闭的再关闭、用途没有变的“变更用途”都不在表里。改范围、改口径默认值不是状态转换。
 * 任何变更都不回溯已披露的历史价格聚合（PV-58）。
 */
public final class PriceUploadStateMachine {

    /** 没有设置过的企业的状态：关闭（默认关闭）。 */
    public static final PriceUploadStatus INITIAL = PriceUploadStatus.OFF;

    /** 一条转换。 */
    public record Transition(PriceUploadStatus from, PriceUploadAction action, PriceUploadStatus to) {
    }

    private static final List<Transition> TRANSITIONS = List.of(
            new Transition(PriceUploadStatus.OFF, PriceUploadAction.OPEN_SHARE, PriceUploadStatus.ON_SHARE),
            new Transition(PriceUploadStatus.OFF, PriceUploadAction.OPEN_SELF, PriceUploadStatus.ON_SELF),
            new Transition(PriceUploadStatus.ON_SHARE, PriceUploadAction.USAGE_TO_SELF, PriceUploadStatus.ON_SELF),
            new Transition(PriceUploadStatus.ON_SELF, PriceUploadAction.USAGE_TO_SHARE, PriceUploadStatus.ON_SHARE),
            new Transition(PriceUploadStatus.ON_SHARE, PriceUploadAction.CLOSE, PriceUploadStatus.OFF),
            new Transition(PriceUploadStatus.ON_SELF, PriceUploadAction.CLOSE, PriceUploadStatus.OFF),
            new Transition(PriceUploadStatus.OFF, PriceUploadAction.PURGE, PriceUploadStatus.OFF),
            new Transition(PriceUploadStatus.ON_SHARE, PriceUploadAction.PURGE, PriceUploadStatus.ON_SHARE),
            new Transition(PriceUploadStatus.ON_SELF, PriceUploadAction.PURGE, PriceUploadStatus.ON_SELF));

    private PriceUploadStateMachine() {
    }

    public static List<Transition> transitions() {
        return TRANSITIONS;
    }

    /** 从这个状态做这个动作会到哪个状态；没有这条转换时为空。 */
    public static Optional<PriceUploadStatus> next(PriceUploadStatus from, PriceUploadAction action) {
        return TRANSITIONS.stream().filter(t -> t.from() == from && t.action() == action).map(Transition::to)
                .findFirst();
    }

    /** 同上，没有这条转换时报 3970。 */
    public static PriceUploadStatus require(PriceUploadStatus from, PriceUploadAction action) {
        return next(from, action)
                .orElseThrow(() -> new BizException(PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED));
    }

    public static boolean allowed(PriceUploadStatus from, PriceUploadAction action) {
        return next(from, action).isPresent();
    }

    /** 开启成这个用途要做的动作。 */
    public static PriceUploadAction openAs(PriceUploadStatus usage) {
        return usage == PriceUploadStatus.ON_SELF ? PriceUploadAction.OPEN_SELF : PriceUploadAction.OPEN_SHARE;
    }

    /** 把用途改成这一种要做的动作。 */
    public static PriceUploadAction usageTo(PriceUploadStatus usage) {
        return usage == PriceUploadStatus.ON_SELF ? PriceUploadAction.USAGE_TO_SELF : PriceUploadAction.USAGE_TO_SHARE;
    }
}
