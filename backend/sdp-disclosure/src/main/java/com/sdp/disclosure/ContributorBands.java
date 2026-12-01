package com.sdp.disclosure;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 企业数的展示区间表。写法和参数中心的 {@code disclosure.contributorBands} 一样：各区间的下界，从小到大。
 * 5、10、20、50 就是 5–9、10–19、20–49、50 以上。
 *
 * <p>区间是为了不给精确家数。可是区间和门槛凑在一起可能把精确家数露出来：比如最少企业数调到 9 而区间还是
 * 5–9，能露出来的格子落在这一档的只可能是 9 家。所以给区间之前先按“能露出来的格子最少几家”看一遍
 * （{@link #exposesExactCount}），有哪一档只剩一个数，就整张表都不给区间：只对那一档不给的话，
 * “没有区间”本身就等于告诉了家数〔自行决定：从严〕。
 */
public final class ContributorBands {

    private final int[] lowerBounds;

    private ContributorBands(int[] lowerBounds) {
        this.lowerBounds = lowerBounds;
    }

    /**
     * @param lowerBounds 各区间的下界，至少一个，都大于零，严格从小到大
     */
    public static ContributorBands of(List<Integer> lowerBounds) {
        Objects.requireNonNull(lowerBounds, "企业数展示区间不能为空");
        if (lowerBounds.isEmpty()) {
            throw new IllegalArgumentException("企业数展示区间至少要有一档");
        }
        int[] bounds = new int[lowerBounds.size()];
        for (int i = 0; i < bounds.length; i++) {
            Integer bound = Objects.requireNonNull(lowerBounds.get(i), "企业数展示区间里不能有空的下界");
            if (bound < 1) {
                throw new IllegalArgumentException("企业数展示区间的下界要大于零");
            }
            if (i > 0 && bound <= bounds[i - 1]) {
                throw new IllegalArgumentException("企业数展示区间的下界要从小到大，不能重复");
            }
            bounds[i] = bound;
        }
        return new ContributorBands(bounds);
    }

    /**
     * 按这张表给区间会不会露出精确家数。能露出来的格子的企业数从 minVisibleCount 起，被表里比它大的下界
     * 切成几段；有哪一段只含一个数，落在这一段的格子家数就是确定的。
     *
     * @param minVisibleCount 能露出来的格子最少有几家：量指标是 k，价格是 k_价
     */
    public boolean exposesExactCount(int minVisibleCount) {
        int segmentStart = minVisibleCount;
        for (int bound : lowerBounds) {
            if (bound <= minVisibleCount) {
                continue;
            }
            if (bound - segmentStart < 2) {
                return true;
            }
            segmentStart = bound;
        }
        return false;
    }

    /**
     * 一个可以披露的格子的企业数落在哪个区间。
     *
     * @param count           贡献企业数
     * @param minVisibleCount 能露出来的格子最少有几家
     * @return 空：企业数没到门槛；或者这张表会露出精确家数；或者企业数比第一档的下界还小（表里没有它的档）
     */
    public Optional<ContributorBand> bandFor(int count, int minVisibleCount) {
        if (count < minVisibleCount || count < lowerBounds[0] || exposesExactCount(minVisibleCount)) {
            return Optional.empty();
        }
        int index = 0;
        while (index + 1 < lowerBounds.length && lowerBounds[index + 1] <= count) {
            index++;
        }
        if (index + 1 == lowerBounds.length) {
            return Optional.of(ContributorBand.atLeast(lowerBounds[index]));
        }
        return Optional.of(ContributorBand.between(lowerBounds[index], lowerBounds[index + 1] - 1));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ContributorBands that && Arrays.equals(lowerBounds, that.lowerBounds);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(lowerBounds);
    }

    @Override
    public String toString() {
        return "ContributorBands" + Arrays.toString(lowerBounds);
    }
}
