package com.sdp.disclosure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 企业数只给区间（UP-51）：区间表是参数 {@code disclosure.contributorBands}，默认 5–9、10–19、20–49、50 以上。
 */
class ContributorBandsTest {

    private final ContributorBands defaults = ContributorBands.of(List.of(5, 10, 20, 50));

    // ------------------------------------------------------------ 默认的区间表，k = 5

    @ParameterizedTest(name = "{0} 家 → {1}–{2}")
    @CsvSource({
            "5,5,9", "6,5,9", "9,5,9",
            "10,10,19", "11,10,19", "19,10,19",
            "20,20,49", "21,20,49", "49,20,49"})
    void defaultBandsWithUpperBound(int count, int lower, int upper) {
        assertThat(defaults.bandFor(count, 5)).contains(ContributorBand.between(lower, upper));
    }

    @ParameterizedTest(name = "{0} 家 → 50 以上")
    @CsvSource({"50", "51", "1000", "2147483647"})
    void defaultTopBandHasNoUpperBound(int count) {
        assertThat(defaults.bandFor(count, 5)).contains(ContributorBand.atLeast(50));
    }

    @ParameterizedTest(name = "{0} 家不到 k，没有区间")
    @CsvSource({"0", "1", "4"})
    void noBandBelowTheMinimum(int count) {
        assertThat(defaults.bandFor(count, 5)).isEmpty();
    }

    @Test
    void bandNeverTellsTheExactCountUnderDefaults() {
        // 默认的表和 k = 5、k_价 = 8：每一档里能露出来的家数都不止一种
        assertThat(defaults.exposesExactCount(5)).isFalse();
        assertThat(defaults.exposesExactCount(8)).isFalse();
    }

    // ------------------------------------------------------------ 区间和门槛凑在一起会露出精确家数时，整张表都不给

    @Test
    void bandTableIsWithheldWhenABandWouldHoldASingleCount() {
        // k 调到 9：落在 5–9 这一档的可披露格子只可能是 9 家
        assertThat(defaults.exposesExactCount(9)).isTrue();
        // 不光 9 家的格子不给，别的格子也不给：只对一档不给，“没有区间”本身就说明了是 9 家
        for (int count : new int[] {9, 10, 19, 20, 49, 50, 500}) {
            assertThat(defaults.bandFor(count, 9)).as("%s 家", count).isEmpty();
        }
    }

    @Test
    void bandTableIsWithheldWhenAMiddleBandHoldsASingleCount() {
        // 表里有相邻的两个下界 10、11：10 家的格子落在只有一个数的一档
        ContributorBands bands = ContributorBands.of(List.of(5, 10, 11, 20));
        assertThat(bands.exposesExactCount(5)).isTrue();
        assertThat(bands.bandFor(7, 5)).isEmpty();
        assertThat(bands.bandFor(30, 5)).isEmpty();
        // 门槛高过那一档以后，那一档不会再有格子落进去，表可以用
        assertThat(bands.exposesExactCount(11)).isFalse();
        assertThat(bands.bandFor(15, 11)).contains(ContributorBand.between(11, 19));
    }

    @Test
    void minimumEqualToABandLowerBoundIsFine() {
        // k = 10：可披露的格子从 10 家起，10–19 这一档有十种可能
        assertThat(defaults.exposesExactCount(10)).isFalse();
        assertThat(defaults.bandFor(10, 10)).contains(ContributorBand.between(10, 19));
        // k = 19：落在 10–19 的只可能是 19 家
        assertThat(defaults.exposesExactCount(19)).isTrue();
        // k = 18：18、19 两种可能
        assertThat(defaults.exposesExactCount(18)).isFalse();
        assertThat(defaults.bandFor(18, 18)).contains(ContributorBand.between(10, 19));
    }

    @Test
    void countBelowTheFirstBandHasNoBand() {
        // 表从 10 起、k = 5：5 到 9 家的格子可以披露，但表里没有它们的档，不显示企业数
        ContributorBands bands = ContributorBands.of(List.of(10, 20));
        assertThat(bands.exposesExactCount(5)).isFalse();
        assertThat(bands.bandFor(7, 5)).isEmpty();
        assertThat(bands.bandFor(12, 5)).contains(ContributorBand.between(10, 19));
        // 表从 6 起、k = 5：没有区间的格子只可能是 5 家，等于露出了精确家数，整张表不给
        ContributorBands exposing = ContributorBands.of(List.of(6, 20));
        assertThat(exposing.exposesExactCount(5)).isTrue();
        assertThat(exposing.bandFor(12, 5)).isEmpty();
    }

    @Test
    void singleOpenBand() {
        ContributorBands bands = ContributorBands.of(List.of(5));
        assertThat(bands.exposesExactCount(5)).isFalse();
        assertThat(bands.bandFor(5, 5)).contains(ContributorBand.atLeast(5));
        assertThat(bands.bandFor(99, 5)).contains(ContributorBand.atLeast(5));
        assertThat(bands.bandFor(4, 5)).isEmpty();
    }

    // ------------------------------------------------------------ 穷举：和最直白的参考做法逐个比

    @Test
    void agreesWithBruteForceOnEverySmallTable() {
        // 下界取自 1 到 12 的全部非空子集（4,095 张表），最少家数 2 到 13，企业数 0 到 16。
        // 参考做法：把 minVisible 到 40 的每一个家数都按表分到档里，数每一档落进了几种家数；
        // 没有档的家数算作同一档（“不显示企业数”也是一种可以看见的结果）。有哪一档只落进一种家数，整张表不给。
        long checked = 0;
        long withheldTables = 0;
        long usableTables = 0;
        for (int subset = 1; subset < (1 << 12); subset++) {
            List<Integer> bounds = new ArrayList<>();
            for (int bit = 0; bit < 12; bit++) {
                if ((subset & (1 << bit)) != 0) {
                    bounds.add(bit + 1);
                }
            }
            ContributorBands bands = ContributorBands.of(bounds);
            for (int minVisible = 2; minVisible <= 13; minVisible++) {
                boolean exposes = bruteForceExposes(bounds, minVisible);
                if (bands.exposesExactCount(minVisible) != exposes) {
                    fail("会不会露出精确家数判断不一致：表 " + bounds + "，最少 " + minVisible + " 家，参考 " + exposes);
                }
                if (exposes) {
                    withheldTables++;
                } else {
                    usableTables++;
                }
                for (int count = 0; count <= 16; count++) {
                    Optional<ContributorBand> expected = count < minVisible || exposes
                            ? Optional.empty() : bruteForceBand(bounds, count);
                    Optional<ContributorBand> actual = bands.bandFor(count, minVisible);
                    if (!actual.equals(expected)) {
                        fail("区间不一致：表 " + bounds + "，最少 " + minVisible + " 家，" + count + " 家，参考 "
                                + expected + "，实际 " + actual);
                    }
                    checked++;
                }
            }
        }
        assertThat(checked).isEqualTo(4_095L * 12 * 17);
        assertThat(withheldTables).isGreaterThan(1_000L);
        assertThat(usableTables).isGreaterThan(1_000L);
    }

    /** 某个家数落在哪一档：从大到小找第一个不大于它的下界。 */
    private static Optional<ContributorBand> bruteForceBand(List<Integer> bounds, int count) {
        for (int i = bounds.size() - 1; i >= 0; i--) {
            if (bounds.get(i) <= count) {
                return Optional.of(i == bounds.size() - 1
                        ? ContributorBand.atLeast(bounds.get(i))
                        : ContributorBand.between(bounds.get(i), bounds.get(i + 1) - 1));
            }
        }
        return Optional.empty();
    }

    private static boolean bruteForceExposes(List<Integer> bounds, int minVisible) {
        // 最大的下界是 12，从它起的那一档没有上界；数到 40 足够让这一档落进不止一种家数
        Map<Optional<ContributorBand>, Integer> countsPerBand = new HashMap<>();
        for (int count = minVisible; count <= 40; count++) {
            countsPerBand.merge(bruteForceBand(bounds, count), 1, Integer::sum);
        }
        return countsPerBand.values().stream().anyMatch(n -> n == 1);
    }

    // ------------------------------------------------------------ 区间表本身的校验

    @Test
    void tableMustBeAscendingPositiveAndNotEmpty() {
        assertThatThrownBy(() -> ContributorBands.of(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContributorBands.of(List.of(0, 5))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContributorBands.of(List.of(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContributorBands.of(List.of(5, 5))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContributorBands.of(List.of(10, 5))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContributorBands.of(Arrays.asList(5, null)))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void bandValueObject() {
        assertThat(ContributorBand.between(5, 9).lower()).isEqualTo(5);
        assertThat(ContributorBand.between(5, 9).upper()).hasValue(9);
        assertThat(ContributorBand.atLeast(50).upper()).isEmpty();
        assertThatThrownBy(() -> ContributorBand.between(0, 9)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContributorBand.between(9, 5)).isInstanceOf(IllegalArgumentException.class);
        assertThat(ContributorBands.of(List.of(5, 10))).isEqualTo(ContributorBands.of(List.of(5, 10)))
                .hasSameHashCodeAs(ContributorBands.of(List.of(5, 10)))
                .isNotEqualTo(ContributorBands.of(List.of(5, 11)));
    }
}
