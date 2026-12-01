package com.sdp.disclosure;

import static com.sdp.disclosure.Fixtures.concat;
import static com.sdp.disclosure.Fixtures.judgeSales;
import static com.sdp.disclosure.Fixtures.prdDefaults;
import static com.sdp.disclosure.Fixtures.repeat;
import static com.sdp.disclosure.Fixtures.sales;
import static com.sdp.disclosure.Fixtures.volume;
import static com.sdp.disclosure.Verdict.DISCLOSABLE;
import static com.sdp.disclosure.Verdict.SUPPRESSED;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 第 7 步门槛判定的边界值（PV-02、PV-03）：每个门槛的两侧，等于门槛算过还是不过照 PRD 的原文。
 */
class ThresholdBoundaryTest {

    // ------------------------------------------------------------ 贡献企业数：不少于 k 才过（PV-02：小于 k 时屏蔽）

    @ParameterizedTest(name = "k = {0}：{1} 家屏蔽，{0} 家和 {2} 家可以披露")
    @CsvSource({"5,4,6", "3,2,4", "8,7,9", "2,1,3", "50,49,51"})
    void contributorCountAroundK(int k, int below, int above) {
        // 每家一样多，前两家的上限放到 100%（两家各占一半时前两家合计就是 100%），优势度不会不过，只看企业数
        DisclosureParams params = volume(k, 50, 100);
        assertThat(judgeSales(params, repeat("10", below))).isEqualTo(SUPPRESSED);
        assertThat(judgeSales(params, repeat("10", k))).isEqualTo(DISCLOSABLE);
        assertThat(judgeSales(params, repeat("10", above))).isEqualTo(DISCLOSABLE);
    }

    @Test
    void noEnterpriseAtAllIsSuppressed() {
        CellStats stats = DisclosureKernel.aggregate(sales());
        assertThat(stats.contributorCount()).isZero();
        assertThat(stats.hasNoData()).isTrue();
        assertThat(DisclosureKernel.judge(stats, prdDefaults())).isEqualTo(SUPPRESSED);
    }

    @Test
    void singleEnterpriseIsSuppressed() {
        assertThat(judgeSales(prdDefaults(), "1000")).isEqualTo(SUPPRESSED);
        // 门槛放到讲得通的最低（k = 2、优势度 100%）也一样：一家企业的格子无论如何出不去
        assertThat(judgeSales(volume(2, 100, 100), "1000")).isEqualTo(SUPPRESSED);
    }

    @Test
    void allZeroContributionsCountAsNoContributor() {
        // 贡献企业数只数有非零数据的企业（附录 A）：十家都是零，等于没有贡献企业
        CellStats stats = DisclosureKernel.aggregate(sales(repeat("0", 10)));
        assertThat(stats.contributorCount()).isZero();
        assertThat(stats.total()).isEqualByComparingTo("0");
        assertThat(DisclosureKernel.judge(stats, prdDefaults())).isEqualTo(SUPPRESSED);
        // 写成 0.000 也是零
        assertThat(DisclosureKernel.aggregate(sales(repeat("0.000", 10))).contributorCount()).isZero();
    }

    @Test
    void zeroContributionsDoNotHelpReachK() {
        // 四家有数、六家是零：贡献企业数是 4，不是 10
        String[] amounts = concat(repeat("10", 4), repeat("0", 6));
        assertThat(DisclosureKernel.aggregate(sales(amounts)).contributorCount()).isEqualTo(4);
        assertThat(judgeSales(prdDefaults(), amounts)).isEqualTo(SUPPRESSED);
        // 五家有数、五家是零：过
        assertThat(judgeSales(prdDefaults(), concat(repeat("10", 5), repeat("0", 5)))).isEqualTo(DISCLOSABLE);
    }

    @Test
    void sameEnterpriseInSeveralRowsCountsOnce() {
        // 同一家企业出现五行不能算成五家
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            rows.add(new EnterpriseContribution(Fixtures.FIRST_ENTERPRISE_ID, new BigDecimal("10")));
        }
        CellStats stats = DisclosureKernel.aggregate(CellContributions.of(Measure.salesTonnage(), rows));
        assertThat(stats.contributorCount()).isEqualTo(1);
        assertThat(stats.total()).isEqualByComparingTo("50");
        assertThat(stats.top1()).isEqualByComparingTo("50");
        assertThat(DisclosureKernel.judge(stats, prdDefaults())).isEqualTo(SUPPRESSED);
    }

    @Test
    void rowsOfOneEnterpriseThatCancelOutCountAsNoContribution() {
        // 一家企业出库 10、退货 10，净额为零，不算贡献企业
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            rows.add(new EnterpriseContribution(Fixtures.FIRST_ENTERPRISE_ID + i, new BigDecimal("10")));
        }
        rows.add(new EnterpriseContribution(Fixtures.FIRST_ENTERPRISE_ID + 4, new BigDecimal("10")));
        rows.add(new EnterpriseContribution(Fixtures.FIRST_ENTERPRISE_ID + 4, new BigDecimal("-10")));
        CellStats stats = DisclosureKernel.aggregate(CellContributions.of(Measure.salesTonnage(), rows));
        assertThat(stats.contributorCount()).isEqualTo(4);
        assertThat(DisclosureKernel.judge(stats, prdDefaults())).isEqualTo(SUPPRESSED);
    }

    // ------------------------------------------------------------ 优势度 1：最大一家占比不超过才过（PV-03：大于时屏蔽）

    @Test
    void largestShareExactlyAtDominance1Passes() {
        // 50 / 100 = 50%，正好等于优势度 1：过。前两家 62.5 / 100，不碍事
        assertThat(judgeSales(prdDefaults(), "50", "12.5", "12.5", "12.5", "12.5")).isEqualTo(DISCLOSABLE);
    }

    @Test
    void largestShareOneUnitAboveDominance1IsSuppressed() {
        // 合计仍是 100，最大一家多 0.001：50.001%，屏蔽
        assertThat(judgeSales(prdDefaults(), "50.001", "12.499", "12.5", "12.5", "12.5")).isEqualTo(SUPPRESSED);
    }

    @Test
    void largestShareOneUnitBelowDominance1Passes() {
        assertThat(judgeSales(prdDefaults(), "49.999", "12.501", "12.5", "12.5", "12.5")).isEqualTo(DISCLOSABLE);
    }

    @ParameterizedTest(name = "优势度 1 = {0}%")
    @ValueSource(ints = {20, 34, 50, 67, 90})
    void dominance1BoundaryForOtherThresholdValues(int dominance1) {
        // 合计 100000，最大一家正好是 dominance1%；其余平分给很多家，前两家不会超过优势度 2（设成 100% 排除它）
        DisclosureParams params = volume(5, dominance1, 100);
        int rest = 100 - dominance1;
        String[] others = repeat(String.valueOf(rest), 1000);
        assertThat(judgeSales(params, concat(new String[] {dominance1 + "000"}, others))).isEqualTo(DISCLOSABLE);
        // 最大一家加 1、另一家减 1，合计不变：超过，屏蔽
        String[] othersMinusOne = others.clone();
        othersMinusOne[0] = String.valueOf(rest - 1);
        assertThat(judgeSales(params, concat(new String[] {dominance1 + "001"}, othersMinusOne))).isEqualTo(SUPPRESSED);
        // 最大一家减 1、另一家加 1：过
        String[] othersPlusOne = others.clone();
        othersPlusOne[0] = String.valueOf(rest + 1);
        int justBelow = dominance1 * 1000 - 1;
        assertThat(judgeSales(params, concat(new String[] {String.valueOf(justBelow)}, othersPlusOne)))
                .isEqualTo(DISCLOSABLE);
    }

    // ------------------------------------------------------------ 优势度 2：前两家合计占比不超过才过

    @Test
    void topTwoShareExactlyAtDominance2Passes() {
        // 40 + 40 = 80 / 100 = 80%，正好等于优势度 2：过。最大一家 40%，不碍事
        assertThat(judgeSales(prdDefaults(), "40", "40", "7", "7", "6")).isEqualTo(DISCLOSABLE);
    }

    @Test
    void topTwoShareOneUnitAboveDominance2IsSuppressed() {
        assertThat(judgeSales(prdDefaults(), "40", "40.001", "7", "7", "5.999")).isEqualTo(SUPPRESSED);
    }

    @Test
    void topTwoShareOneUnitBelowDominance2Passes() {
        assertThat(judgeSales(prdDefaults(), "40", "39.999", "7", "7", "6.001")).isEqualTo(DISCLOSABLE);
    }

    @Test
    void dominance1AndDominance2AreNotInterchangeable() {
        // 最大一家 60%：超过优势度 1（50%），虽然没超过优势度 2 的数（80%），仍然屏蔽
        assertThat(judgeSales(prdDefaults(), "60", "10", "10", "10", "10")).isEqualTo(SUPPRESSED);
        // 前两家 45% + 40% = 85%：最大一家没超过优势度 1，前两家超过优势度 2，屏蔽
        assertThat(judgeSales(prdDefaults(), "45", "40", "5", "5", "5")).isEqualTo(SUPPRESSED);
        // 前两家 45% + 30% = 75%：两个都不超，过
        assertThat(judgeSales(prdDefaults(), "45", "30", "10", "10", "5")).isEqualTo(DISCLOSABLE);
    }

    @Test
    void eachDominanceRuleIsCheckedOnItsOwn() {
        // 只有优势度 1 不过：把优势度 2 放到 100% 仍然屏蔽
        assertThat(judgeSales(volume(5, 50, 100), "60", "10", "10", "10", "10")).isEqualTo(SUPPRESSED);
        // 只有优势度 2 不过：最大一家 45% 没超过 50%
        assertThat(judgeSales(volume(5, 50, 80), "45", "40", "5", "5", "5")).isEqualTo(SUPPRESSED);
        // 同样的数，优势度 2 放到 85% 就过
        assertThat(judgeSales(volume(5, 50, 85), "45", "40", "5", "5", "5")).isEqualTo(DISCLOSABLE);
    }

    // ------------------------------------------------------------ 并列

    @Test
    void tiedLargestContributors() {
        // 最大的两家并列，各 40：最大值 40，前两大之和 80
        CellStats stats = DisclosureKernel.aggregate(sales("40", "40", "7", "7", "6"));
        assertThat(stats.top1()).isEqualByComparingTo("40");
        assertThat(stats.top2Sum()).isEqualByComparingTo("80");
        // 三家并列最大：前两大之和取其中两家
        CellStats three = DisclosureKernel.aggregate(sales("30", "30", "30", "5", "5"));
        assertThat(three.top1()).isEqualByComparingTo("30");
        assertThat(three.top2Sum()).isEqualByComparingTo("60");
        assertThat(DisclosureKernel.judge(three, prdDefaults())).isEqualTo(DISCLOSABLE);
        // 第二、第三并列
        CellStats secondTied = DisclosureKernel.aggregate(sales("40", "20", "20", "10", "10"));
        assertThat(secondTied.top2Sum()).isEqualByComparingTo("60");
    }

    @Test
    void allEqualContributors() {
        // 五家一样多：最大一家 20%，前两家 40%
        assertThat(judgeSales(prdDefaults(), repeat("7.25", 5))).isEqualTo(DISCLOSABLE);
        // 优势度 1 收到 20% 时正好等于，过；收到 19% 屏蔽
        assertThat(judgeSales(volume(5, 20, 80), repeat("7.25", 5))).isEqualTo(DISCLOSABLE);
        assertThat(judgeSales(volume(5, 19, 80), repeat("7.25", 5))).isEqualTo(SUPPRESSED);
        // 优势度 2 收到 40% 时正好等于，过；收到 39% 屏蔽
        assertThat(judgeSales(volume(5, 20, 40), repeat("7.25", 5))).isEqualTo(DISCLOSABLE);
        assertThat(judgeSales(volume(5, 20, 39), repeat("7.25", 5))).isEqualTo(SUPPRESSED);
    }

    @Test
    void orderOfRowsDoesNotMatter() {
        assertThat(judgeSales(prdDefaults(), "50.001", "12.499", "12.5", "12.5", "12.5")).isEqualTo(SUPPRESSED);
        assertThat(judgeSales(prdDefaults(), "12.5", "12.5", "50.001", "12.5", "12.499")).isEqualTo(SUPPRESSED);
        assertThat(judgeSales(prdDefaults(), "12.5", "12.499", "12.5", "12.5", "50.001")).isEqualTo(SUPPRESSED);
    }

    // ------------------------------------------------------------ 精确的十进制：不是浮点

    @Test
    void comparisonIsExactForNumbersBeyondFloatingPointPrecision() {
        // 合计 1 后面 30 个零，最大一家比一半多 0.000001：双精度浮点分不出来，这里必须屏蔽
        String half = "500000000000000000000000000000";
        String quarter = "125000000000000000000000000000";
        assertThat(judgeSales(prdDefaults(), half, quarter, quarter, quarter, quarter)).isEqualTo(DISCLOSABLE);
        assertThat(judgeSales(prdDefaults(), half + ".000001", "124999999999999999999999999999.999999",
                quarter, quarter, quarter)).isEqualTo(SUPPRESSED);
        // 很小的数同理：合计 0.000000000010，最大一家正好一半
        assertThat(judgeSales(prdDefaults(), "0.000000000005", "0.00000000000125", "0.00000000000125",
                "0.00000000000125", "0.00000000000125")).isEqualTo(DISCLOSABLE);
        assertThat(judgeSales(prdDefaults(), "0.0000000000050001", "0.0000000000012499", "0.00000000000125",
                "0.00000000000125", "0.00000000000125")).isEqualTo(SUPPRESSED);
    }

    @Test
    void scaleOfTheNumbersDoesNotMatter() {
        assertThat(judgeSales(prdDefaults(), "50", "12.5", "12.50", "12.500", "1.25E+1")).isEqualTo(DISCLOSABLE);
    }

    @Test
    void judgingUsesUnroundedValues() {
        // 取整到 1 吨以后是 1、0、0、0、0（最大一家占 100%），可是判定用没取整的数：0.5 / 2.3 不到 50%，过
        DisclosureParams params = prdDefaults();
        CellStats stats = DisclosureKernel.aggregate(sales("0.5", "0.45", "0.45", "0.45", "0.45"));
        assertThat(DisclosureKernel.judge(stats, params)).isEqualTo(DISCLOSABLE);
        // 反过来：取整以后五家都是 1（各占 20%），没取整时最大一家 1.49 / 3.49 超过 40%，优势度 1 为 40% 时屏蔽
        assertThat(judgeSales(volume(5, 40, 80), "1.49", "0.5", "0.5", "0.5", "0.5")).isEqualTo(SUPPRESSED);
        // 取整到 100 吨时，正好压在优势度 1 上的格子不因为取整而变：50 / 100
        DisclosureParams coarse = new DisclosureParams(20, 5, 50, 80, "100", List.of(5, 10, 20, 50), 8, 50, 80);
        assertThat(judgeSales(coarse, "50", "12.5", "12.5", "12.5", "12.5")).isEqualTo(DISCLOSABLE);
        assertThat(judgeSales(coarse, "50.001", "12.499", "12.5", "12.5", "12.5")).isEqualTo(SUPPRESSED);
    }
}
