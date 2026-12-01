package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 一组同父成员判定以后的样子。
 *
 * <p>不带原因：一个成员进了“其他（合并披露）”，是因为它自己样本不足、占比过高、没有数据、被拉进来作伴，
 * 还是因为别的地区或别的时间点的缘故被追加隐藏，从这里分不出来（PV-88、PV-132）。
 *
 * @param kind       全部单独显示、有合并项、还是整组上卷
 * @param standalone 可以单独显示的成员，按成员的固定顺序
 * @param merged     并进“其他（合并披露）”的成员，按成员的固定顺序；整组上卷时为空
 * @param other      “其他（合并披露）”这一项的贡献，已经重新合并过，判定过门槛；没有合并项时为空。
 *                   这一项只显示合计，不按下一级展开
 */
public record GroupOutcome(Kind kind, List<String> standalone, List<String> merged,
                           Optional<CellContributions> other) {

    /** 一组成员的三种结果（PV-82）。 */
    public enum Kind {
        /** 全部满足门槛，逐个披露。 */
        ALL_STANDALONE,
        /** 有成员并进了“其他（合并披露）”，其余的单独显示。 */
        MERGED,
        /** 整组上卷：只显示父节点一行，带“已上卷”标识，这一组的成员一个都不单独显示。 */
        ROLLED_UP
    }

    public GroupOutcome {
        Objects.requireNonNull(kind, "结果不能为空");
        Objects.requireNonNull(other, "合并项不能为 null，没有用 Optional.empty()");
        standalone = List.copyOf(standalone);
        merged = List.copyOf(merged);
    }
}
