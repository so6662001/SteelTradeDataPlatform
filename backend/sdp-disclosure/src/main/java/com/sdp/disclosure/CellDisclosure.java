package com.sdp.disclosure;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * 一个格子给上游看的样子。只有两种：给数，或者不给。
 *
 * <p>不给的那一种什么都不带：没有数值、没有企业数（区间也没有）、没有原因。样本不足、占比过高、
 * 被后面的步骤（补充屏蔽、上下级地区的追加屏蔽、时间序列取最粗的层级）改成不单独显示，
 * 出来的都是同一个 {@link Masked}，分不出来（PV-06、PV-88、PV-132）。
 */
public sealed interface CellDisclosure permits CellDisclosure.Shown, CellDisclosure.Masked {

    /** 屏蔽的格子。页面显示“—”，提示“样本不足，不予披露”。 */
    CellDisclosure MASKED = new Masked();

    /**
     * 可以披露的格子。
     *
     * @param value           取整以后的数值
     * @param contributorBand 贡献企业数所在的区间；没有区间可给时为空，这时页面不显示企业数
     */
    record Shown(BigDecimal value, Optional<ContributorBand> contributorBand) implements CellDisclosure {

        public Shown {
            Objects.requireNonNull(value, "数值不能为空");
            Objects.requireNonNull(contributorBand, "企业数区间不能为 null，没有用 Optional.empty()");
        }
    }

    /** 屏蔽的格子，没有任何内容。 */
    record Masked() implements CellDisclosure {
    }
}
