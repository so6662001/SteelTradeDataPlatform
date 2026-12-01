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

import org.junit.jupiter.api.Test;

/**
 * 负数贡献（退货冲红后一家企业的净额为负）。PRD 只写了销量等于出库减退货，没有写负数怎么算占比，
 * 这里取的是严的一边〔自行决定：从严〕：
 * 贡献企业数照附录 A 数“有非零数据的企业”，负数也算一家；合计不是正数的屏蔽；
 * 最大一家、前两家按绝对值取，占比的分母是合计。
 */
class NegativeContributionTest {

    @Test
    void statsWithNegativeContributions() {
        CellStats stats = DisclosureKernel.aggregate(sales("30", "-40", "20", "10", "5"));
        assertThat(stats.contributorCount()).isEqualTo(5);
        assertThat(stats.total()).isEqualByComparingTo("25");
        // 最大值按绝对值取：退货 40 的那一家
        assertThat(stats.top1()).isEqualByComparingTo("40");
        assertThat(stats.top2Sum()).isEqualByComparingTo("70");
    }

    @Test
    void negativeNetEnterpriseCountsAsContributor() {
        // 四家正数加一家负数：贡献企业数是 5（附录 A：有非零数据的企业）。负数很小，优势度不受影响，过
        assertThat(judgeSales(prdDefaults(), "25", "25", "25", "25.1", "-0.1")).isEqualTo(DISCLOSABLE);
        // 少了那一家就只有 4 家，屏蔽
        assertThat(judgeSales(prdDefaults(), "25", "25", "25", "25")).isEqualTo(SUPPRESSED);
    }

    @Test
    void totalOfZeroIsSuppressed() {
        // 六家有数，正负相抵，合计为零：占比没有定义，屏蔽
        assertThat(judgeSales(prdDefaults(), "10", "10", "10", "-10", "-10", "-10")).isEqualTo(SUPPRESSED);
    }

    @Test
    void negativeTotalIsSuppressed() {
        // 六家都是净退货，每家一样多：合计为负，屏蔽
        assertThat(judgeSales(prdDefaults(), repeat("-10", 6))).isEqualTo(SUPPRESSED);
        assertThat(judgeSales(prdDefaults(), "10", "10", "10", "10", "10", "-51")).isEqualTo(SUPPRESSED);
    }

    @Test
    void largeReturnThatShrinksTheTotalIsSuppressed() {
        // 五家各 100，一家退货 400：合计 100。按绝对值，退货的那一家是合计的 4 倍，屏蔽。
        // 如果分子分母都按绝对值算（400 / 900 = 44%，前两家 500 / 900 = 56%）是过的，这里不取那种宽的算法
        assertThat(judgeSales(prdDefaults(), "100", "100", "100", "100", "100", "-400")).isEqualTo(SUPPRESSED);
    }

    @Test
    void positiveContributorDominatingTheNetTotalIsSuppressed() {
        // 60、50、10、10、-10、-20：合计 100，最大一家 60%，屏蔽。
        // 如果分母按绝对值之和（160）算是 37.5%，是过的
        assertThat(judgeSales(prdDefaults(), "60", "50", "10", "10", "-10", "-20")).isEqualTo(SUPPRESSED);
    }

    @Test
    void largeNegativeContributorCountsAsTheLargest() {
        // 优势度 1 收紧到 20% 时：十家各 100、一家退货 500，合计 500。
        // 按带符号的数找最大一家是 100 / 500 = 20%，正好不超；按绝对值最大的是退货的那一家 500 / 500，屏蔽
        String[] amounts = concat(repeat("100", 10), new String[] {"-500"});
        assertThat(judgeSales(volume(5, 20, 80), amounts)).isEqualTo(SUPPRESSED);
    }

    @Test
    void smallReturnsDoNotSuppressAnOtherwiseFineCell() {
        // 二十家各 100，其中一家另有退货使净额为 -5：合计 1895，最大一家 100 / 1895，过
        String[] amounts = concat(repeat("100", 19), new String[] {"-5"});
        assertThat(judgeSales(prdDefaults(), amounts)).isEqualTo(DISCLOSABLE);
    }

    @Test
    void boundaryWithNegativeContribution() {
        // 55、15、15、15、10、-10：合计 100。最大一家 55% 屏蔽
        assertThat(judgeSales(prdDefaults(), "55", "15", "15", "15", "10", "-10")).isEqualTo(SUPPRESSED);
        // 50、20、15、15、10、-10：合计 100。最大一家正好 50%，前两家 70%，过
        assertThat(judgeSales(prdDefaults(), "50", "20", "15", "15", "10", "-10")).isEqualTo(DISCLOSABLE);
        // 40、40、15、10、5、-10：合计 100。前两家正好 80%，过；再多 0.001 屏蔽
        assertThat(judgeSales(prdDefaults(), "40", "40", "15", "10", "5", "-10")).isEqualTo(DISCLOSABLE);
        assertThat(judgeSales(prdDefaults(), "40", "40.001", "15", "10", "4.999", "-10")).isEqualTo(SUPPRESSED);
    }
}
