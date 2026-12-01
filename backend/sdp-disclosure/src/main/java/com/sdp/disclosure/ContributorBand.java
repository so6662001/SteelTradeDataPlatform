package com.sdp.disclosure;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * 企业数的一个展示区间（UP-51）：对上游只给区间，不给精确家数。
 *
 * @param lower 下界（含）
 * @param upper 上界（含）；没有上界（“50 以上”这一档）时为空
 */
public record ContributorBand(int lower, OptionalInt upper) {

    public ContributorBand {
        Objects.requireNonNull(upper, "上界不能为 null，没有上界用 OptionalInt.empty()");
        if (lower < 1) {
            throw new IllegalArgumentException("区间的下界要大于零");
        }
        if (upper.isPresent() && upper.getAsInt() < lower) {
            throw new IllegalArgumentException("区间的上界不能小于下界");
        }
    }

    public static ContributorBand between(int lower, int upper) {
        return new ContributorBand(lower, OptionalInt.of(upper));
    }

    public static ContributorBand atLeast(int lower) {
        return new ContributorBand(lower, OptionalInt.empty());
    }
}
