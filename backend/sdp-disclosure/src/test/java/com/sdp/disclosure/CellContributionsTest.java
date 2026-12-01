package com.sdp.disclosure;

import static com.sdp.disclosure.Fixtures.FIRST_ENTERPRISE_ID;
import static com.sdp.disclosure.Fixtures.prdDefaults;
import static com.sdp.disclosure.Fixtures.repeat;
import static com.sdp.disclosure.Fixtures.sales;
import static com.sdp.disclosure.Verdict.DISCLOSABLE;
import static com.sdp.disclosure.Verdict.SUPPRESSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 给后面的步骤（合并、上卷、补充屏蔽、上下级地区的差值检查、回补，归 T-M4-05、T-M4-10）留的两个操作：
 * 把几个格子的贡献合起来、一个格子减去另一个格子。合出来、减出来的贡献照样回到第 6、7 步重新聚合和判定。
 */
class CellContributionsTest {

    private final DisclosureParams params = prdDefaults();

    /** 指定企业的贡献：成对给出“企业序号、数值”。 */
    private static CellContributions salesOf(Object... enterpriseAndAmount) {
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int i = 0; i < enterpriseAndAmount.length; i += 2) {
            rows.add(new EnterpriseContribution(FIRST_ENTERPRISE_ID + (Integer) enterpriseAndAmount[i],
                    new BigDecimal((String) enterpriseAndAmount[i + 1])));
        }
        return CellContributions.of(Measure.salesTonnage(), rows);
    }

    private Verdict judge(CellContributions contributions) {
        return DisclosureKernel.judge(DisclosureKernel.aggregate(contributions), params);
    }

    // ------------------------------------------------------------ 合并以后重新聚合

    @Test
    void mergedCellIsAggregatedAgainFromEnterpriseContributions() {
        // 两个城市是同样的三家企业：合起来还是三家，不是六家
        CellContributions cityA = salesOf(1, "100", 2, "100", 3, "100");
        CellContributions cityB = salesOf(1, "50", 2, "50", 3, "50");
        CellStats merged = DisclosureKernel.aggregate(CellContributions.combine(List.of(cityA, cityB)));
        assertThat(merged.contributorCount()).isEqualTo(3);
        assertThat(merged.total()).isEqualByComparingTo("450");
        assertThat(merged.top1()).isEqualByComparingTo("150");
        assertThat(merged.top2Sum()).isEqualByComparingTo("300");
        assertThat(DisclosureKernel.judge(merged, params)).isEqualTo(SUPPRESSED);
    }

    @Test
    void mergingCellsOfDifferentEnterprisesCanReachK() {
        // 两个各三家的城市，企业不同：合成省以后六家，可以披露
        CellContributions cityA = salesOf(1, "100", 2, "100", 3, "100");
        CellContributions cityB = salesOf(4, "100", 5, "100", 6, "100");
        assertThat(judge(cityA)).isEqualTo(SUPPRESSED);
        assertThat(judge(cityB)).isEqualTo(SUPPRESSED);
        assertThat(judge(CellContributions.combine(List.of(cityA, cityB)))).isEqualTo(DISCLOSABLE);
    }

    @Test
    void mergedLargestContributorIsTheEnterpriseTotalNotTheLargestCellValue() {
        // 企业 1 在两个格子里各 300，别的企业各格 100：单看每个格子最大一家是 300，合起来企业 1 是 600
        CellContributions cellA = salesOf(1, "300", 2, "100", 3, "100", 4, "100", 5, "100");
        CellContributions cellB = salesOf(1, "300", 6, "100", 7, "100", 8, "100", 9, "100");
        CellStats merged = DisclosureKernel.aggregate(CellContributions.combine(List.of(cellA, cellB)));
        assertThat(merged.contributorCount()).isEqualTo(9);
        assertThat(merged.top1()).isEqualByComparingTo("600");
        assertThat(merged.top2Sum()).isEqualByComparingTo("700");
        assertThat(merged.total()).isEqualByComparingTo("1400");
    }

    @Test
    void mergedCellIsJudgedOnTheMergedShares() {
        // 格子甲能过（企业 1 占 40%），格子乙过不了（企业 1 占 70%）
        CellContributions cellA = salesOf(1, "400", 2, "150", 3, "150", 4, "150", 5, "150");
        CellContributions cellB = salesOf(1, "700", 6, "60", 7, "60", 8, "60", 9, "60", 10, "60");
        assertThat(judge(cellA)).isEqualTo(DISCLOSABLE);
        assertThat(judge(cellB)).isEqualTo(SUPPRESSED);
        // 合起来企业 1 是 1100 ÷ 2000 = 55%：还是过不了，合并没有解决问题，引擎得接着往上合
        assertThat(judge(CellContributions.combine(List.of(cellA, cellB)))).isEqualTo(SUPPRESSED);
        // 乙和一个大得多的格子丙合：企业 1 是 700 ÷ 4000，可以披露
        CellContributions cellC = salesOf(11, "300", 12, "300", 13, "300", 14, "300", 15, "300",
                16, "300", 17, "300", 18, "300", 19, "300", 20, "300");
        assertThat(judge(CellContributions.combine(List.of(cellB, cellC)))).isEqualTo(DISCLOSABLE);
    }

    @Test
    void mergedShareAtTheBoundary() {
        // 合起来企业 1 正好 50%：过；多 0.001：屏蔽
        CellContributions cellA = salesOf(1, "300", 2, "100", 3, "100", 4, "100");
        CellContributions cellB = salesOf(1, "200", 5, "100", 6, "100");
        assertThat(judge(CellContributions.combine(List.of(cellA, cellB)))).isEqualTo(DISCLOSABLE);
        CellContributions cellB2 = salesOf(1, "200.001", 5, "100", 6, "99.999");
        assertThat(judge(CellContributions.combine(List.of(cellA, cellB2)))).isEqualTo(SUPPRESSED);
    }

    @Test
    void combineOfOneCellIsThatCell() {
        CellContributions cell = sales(repeat("10", 6));
        assertThat(CellContributions.combine(List.of(cell))).isEqualTo(cell);
    }

    @Test
    void combineNeedsAtLeastOneCell() {
        assertThatThrownBy(() -> CellContributions.combine(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void combineIsIndependentOfOrder() {
        CellContributions a = salesOf(1, "1.5", 2, "2.5");
        CellContributions b = salesOf(2, "3", 3, "4");
        CellContributions c = salesOf(1, "-1.5", 4, "9");
        assertThat(CellContributions.combine(List.of(a, b, c)))
                .isEqualTo(CellContributions.combine(List.of(c, b, a)))
                .isEqualTo(salesOf(2, "5.5", 3, "4", 4, "9"));
    }

    @Test
    void enterpriseWhoseContributionsCancelAcrossCellsIsNotAContributor() {
        // 企业 1 在一个格子里 +80、另一个格子里 −80：合起来净额为零，不算贡献企业
        CellContributions a = salesOf(1, "80", 2, "10", 3, "10");
        CellContributions b = salesOf(1, "-80", 4, "10", 5, "10");
        CellStats merged = DisclosureKernel.aggregate(CellContributions.combine(List.of(a, b)));
        assertThat(merged.contributorCount()).isEqualTo(4);
        assertThat(merged.total()).isEqualByComparingTo("40");
    }

    // ------------------------------------------------------------ 相减：差值检查用

    @Test
    void differenceBetweenParentAndVisibleChildrenIsJudgedLikeAnyCell() {
        // 省里九家；可见的城市合计占了其中六家；省减去这些城市，剩下三家：这个差值过不了门槛，
        // 引擎就得追加屏蔽（PV-132，归 T-M4-05）。内核给的是“差值的贡献”和对它的判定
        CellContributions province = salesOf(1, "100", 2, "100", 3, "100", 4, "100", 5, "100", 6, "100",
                7, "100", 8, "100", 9, "100");
        CellContributions visibleCities = salesOf(1, "100", 2, "100", 3, "100", 4, "100", 5, "100", 6, "100");
        CellContributions rest = province.minus(visibleCities);
        CellStats restStats = DisclosureKernel.aggregate(rest);
        assertThat(restStats.contributorCount()).isEqualTo(3);
        assertThat(restStats.total()).isEqualByComparingTo("300");
        assertThat(DisclosureKernel.judge(restStats, params)).isEqualTo(SUPPRESSED);
    }

    @Test
    void differenceWithEnoughEnterprisesPasses() {
        CellContributions province = sales(repeat("100", 12));
        CellContributions visibleCities = sales(repeat("100", 6));
        assertThat(judge(province.minus(visibleCities))).isEqualTo(DISCLOSABLE);
    }

    @Test
    void differenceOfACellWithItselfHasNoData() {
        CellContributions cell = sales(repeat("100", 6));
        CellContributions nothing = cell.minus(cell);
        assertThat(nothing.hasNoData()).isTrue();
        assertThat(nothing).isEqualTo(CellContributions.empty(Measure.salesTonnage()));
        assertThat(judge(nothing)).isEqualTo(SUPPRESSED);
    }

    @Test
    void differenceCanBeNegativeAndIsThenSuppressed() {
        // 回补前后的差（PV-134，归 T-M4-10）可能是负的：合计不是正数，按从严的口径屏蔽
        CellContributions before = sales(repeat("100", 6));
        CellContributions after = sales(repeat("90", 6));
        CellContributions delta = after.minus(before);
        assertThat(DisclosureKernel.aggregate(delta).total()).isEqualByComparingTo("-60");
        assertThat(judge(delta)).isEqualTo(SUPPRESSED);
        // 反过来减是正的，六家各 10：可以披露
        assertThat(judge(before.minus(after))).isEqualTo(DISCLOSABLE);
    }

    @Test
    void minusAndCombineAreInverse() {
        CellContributions a = salesOf(1, "12.5", 2, "7", 3, "0.5");
        CellContributions b = salesOf(2, "3", 4, "8");
        assertThat(CellContributions.combine(List.of(a, b)).minus(b)).isEqualTo(a);
        assertThat(CellContributions.combine(List.of(a, b)).minus(a)).isEqualTo(b);
    }

    // ------------------------------------------------------------ 建的时候的两件事、相等

    @Test
    void zeroRowsAreDroppedAndRowsOfOneEnterpriseAreSummed() {
        CellContributions cell = salesOf(1, "5", 1, "7", 2, "0", 3, "0.000", 4, "3", 4, "-3");
        assertThat(cell).isEqualTo(salesOf(1, "12"));
        assertThat(DisclosureKernel.aggregate(cell).contributorCount()).isEqualTo(1);
    }

    @Test
    void equalityIgnoresScale() {
        assertThat(salesOf(1, "10", 2, "2.50")).isEqualTo(salesOf(2, "2.5", 1, "10.000"))
                .hasSameHashCodeAs(salesOf(2, "2.5", 1, "10.000"));
        assertThat(salesOf(1, "10")).isNotEqualTo(salesOf(1, "11")).isNotEqualTo(salesOf(2, "10"));
        assertThat(salesOf(1, "10"))
                .isNotEqualTo(CellContributions.of(Measure.inventoryTonnage(),
                        List.of(new EnterpriseContribution(FIRST_ENTERPRISE_ID + 1, new BigDecimal("10")))));
    }

    @Test
    void nullsAreRejected() {
        assertThatThrownBy(() -> CellContributions.of(null, List.of())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> CellContributions.of(Measure.salesTonnage(), null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new EnterpriseContribution(1L, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> DisclosureKernel.aggregate(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> DisclosureKernel.judge(null, params)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> DisclosureKernel.judge(DisclosureKernel.aggregate(sales("1")), null))
                .isInstanceOf(NullPointerException.class);
    }
}
