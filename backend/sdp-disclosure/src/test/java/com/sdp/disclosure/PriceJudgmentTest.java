package com.sdp.disclosure;

import static com.sdp.disclosure.Fixtures.concat;
import static com.sdp.disclosure.Fixtures.prdDefaults;
import static com.sdp.disclosure.Fixtures.price;
import static com.sdp.disclosure.Fixtures.pricedSales;
import static com.sdp.disclosure.Fixtures.repeat;
import static com.sdp.disclosure.Fixtures.sales;
import static com.sdp.disclosure.Verdict.DISCLOSABLE;
import static com.sdp.disclosure.Verdict.SUPPRESSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * PRD 08 第 1.2 节“量与价格”：价格单独判定，门槛是 k_价和价格优势度（按有价销量算）；
 * 量被屏蔽的格子，价格一并屏蔽；价格被屏蔽不影响量（PV-50、PV-51、PV-53）。
 */
class PriceJudgmentTest {

    private final DisclosureParams params = prdDefaults();

    private Verdict judgePrice(DisclosureParams p, Verdict volume, String... pricedAmounts) {
        return DisclosureKernel.judgePrice(DisclosureKernel.aggregate(pricedSales(pricedAmounts)), volume, p);
    }

    // ------------------------------------------------------------ k_价和 k 的区别

    @ParameterizedTest(name = "{0} 家有价企业：量按 k = 5 是 {1}，价格按 k_价 = 8 是 {2}")
    @CsvSource({
            "4,SUPPRESSED,SUPPRESSED",
            "5,DISCLOSABLE,SUPPRESSED",
            "6,DISCLOSABLE,SUPPRESSED",
            "7,DISCLOSABLE,SUPPRESSED",
            "8,DISCLOSABLE,DISCLOSABLE",
            "9,DISCLOSABLE,DISCLOSABLE"})
    void kPriceIsNotK(int enterprises, Verdict byK, Verdict byKPrice) {
        String[] amounts = repeat("100", enterprises);
        // 同样的企业数、同样的数：当成销量按 k 判，当成有价销量按 k_价判
        assertThat(DisclosureKernel.judge(DisclosureKernel.aggregate(sales(amounts)), params)).isEqualTo(byK);
        assertThat(judgePrice(params, DISCLOSABLE, amounts)).isEqualTo(byKPrice);
    }

    @ParameterizedTest(name = "k_价 = {0}：{1} 家屏蔽，{0} 家和 {2} 家可以披露")
    @CsvSource({"8,7,9", "5,4,6", "12,11,13"})
    void pricedEnterpriseCountAroundKPrice(int kPrice, int below, int above) {
        DisclosureParams p = price(kPrice, 50, 80);
        assertThat(judgePrice(p, DISCLOSABLE, repeat("100", below))).isEqualTo(SUPPRESSED);
        assertThat(judgePrice(p, DISCLOSABLE, repeat("100", kPrice))).isEqualTo(DISCLOSABLE);
        assertThat(judgePrice(p, DISCLOSABLE, repeat("100", above))).isEqualTo(DISCLOSABLE);
    }

    @Test
    void salesDisclosedButPriceSuppressedWhenFewEnterprisesHavePrices() {
        // 附录 C“价格小样本”：某单元格 20 家有销量，其中只有 6 家上传了价格：销量披露，价格屏蔽
        Verdict volume = DisclosureKernel.judge(DisclosureKernel.aggregate(sales(repeat("100", 20))), params);
        assertThat(volume).isEqualTo(DISCLOSABLE);
        assertThat(judgePrice(params, volume, repeat("100", 6))).isEqualTo(SUPPRESSED);
    }

    // ------------------------------------------------------------ 价格优势度按有价销量算

    @Test
    void priceDominanceIsComputedOnPricedSales() {
        // 附录 C“价格优势度”：某单元格 10 家有价，其中 1 家占有价销量的 70%：价格屏蔽
        String[] amounts = concat(new String[] {"630"}, repeat("30", 9));
        assertThat(judgePrice(params, DISCLOSABLE, amounts)).isEqualTo(SUPPRESSED);
    }

    @Test
    void priceDominanceBoundaries() {
        // 八家有价，合计 100：最大一家正好 50% 过，多 0.001 屏蔽
        assertThat(judgePrice(params, DISCLOSABLE, "50", "8", "7", "7", "7", "7", "7", "7")).isEqualTo(DISCLOSABLE);
        assertThat(judgePrice(params, DISCLOSABLE, "50.001", "7.999", "7", "7", "7", "7", "7", "7"))
                .isEqualTo(SUPPRESSED);
        // 前两家正好 80% 过，多 0.001 屏蔽
        assertThat(judgePrice(params, DISCLOSABLE, "40", "40", "4", "4", "3", "3", "3", "3")).isEqualTo(DISCLOSABLE);
        assertThat(judgePrice(params, DISCLOSABLE, "40", "40.001", "3.999", "4", "3", "3", "3", "3"))
                .isEqualTo(SUPPRESSED);
    }

    @Test
    void priceDominanceUsesThePriceThresholdsNotTheVolumeOnes() {
        // 价格优势度单独收紧到 30%、60%：量的优势度（50%、80%）下能过的分布，价格过不了
        DisclosureParams tightened = price(8, 30, 60);
        String[] amounts = {"40", "10", "10", "10", "10", "10", "5", "5"};
        assertThat(DisclosureKernel.judge(DisclosureKernel.aggregate(sales(amounts)), tightened)).isEqualTo(DISCLOSABLE);
        assertThat(judgePrice(tightened, DISCLOSABLE, amounts)).isEqualTo(SUPPRESSED);
        // 正好 30%、60%：过
        assertThat(judgePrice(tightened, DISCLOSABLE, "30", "30", "10", "10", "5", "5", "5", "5"))
                .isEqualTo(DISCLOSABLE);
    }

    // ------------------------------------------------------------ 量与价格的联动

    @Test
    void priceIsSuppressedWhenVolumeIsSuppressed() {
        // 有价销量本身过得了 k_价和价格优势度，但量被屏蔽：价格一并屏蔽
        String[] priced = repeat("100", 10);
        assertThat(judgePrice(params, DISCLOSABLE, priced)).isEqualTo(DISCLOSABLE);
        assertThat(judgePrice(params, SUPPRESSED, priced)).isEqualTo(SUPPRESSED);
    }

    @Test
    void suppressedPriceDoesNotAffectVolume() {
        // 价格屏蔽不改变量的结果：量照常给数
        CellStats volume = DisclosureKernel.aggregate(sales(repeat("100", 20)));
        Verdict volumeVerdict = DisclosureKernel.judge(volume, params);
        Verdict priceVerdict = judgePrice(params, volumeVerdict, repeat("100", 6));
        assertThat(priceVerdict).isEqualTo(SUPPRESSED);
        assertThat(volumeVerdict).isEqualTo(DISCLOSABLE);
        assertThat(DisclosureKernel.present(volume, volumeVerdict, params)).isInstanceOf(CellDisclosure.Shown.class);
    }

    @Test
    void priceMustBeJudgedThroughJudgePrice() {
        CellStats priced = DisclosureKernel.aggregate(pricedSales(repeat("100", 10)));
        // 有价销量不能走量指标的判定（那样用的是 k，而且绕过了“量被屏蔽则价格屏蔽”）
        assertThatThrownBy(() -> DisclosureKernel.judge(priced, params)).isInstanceOf(IllegalArgumentException.class);
        // 销量也不能当成有价销量去判
        CellStats volume = DisclosureKernel.aggregate(sales(repeat("100", 10)));
        assertThatThrownBy(() -> DisclosureKernel.judgePrice(volume, DISCLOSABLE, params))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------ 有价样本的销量合计不披露（PV-52）

    @Test
    void pricedSalesTotalIsNeverPresented() {
        CellStats priced = DisclosureKernel.aggregate(pricedSales(repeat("100", 10)));
        assertThatThrownBy(() -> DisclosureKernel.present(priced, DISCLOSABLE, params))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DisclosureKernel.disclose(pricedSales(repeat("100", 10)), params))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pricedEnterpriseCountIsPresentedAsBandOnly() {
        // 有价企业数只给区间
        CellStats ten = DisclosureKernel.aggregate(pricedSales(repeat("100", 10)));
        assertThat(DisclosureKernel.presentContributorBand(ten, DISCLOSABLE, params))
                .contains(ContributorBand.between(10, 19));
        CellStats eight = DisclosureKernel.aggregate(pricedSales(repeat("100", 8)));
        assertThat(DisclosureKernel.presentContributorBand(eight, DISCLOSABLE, params))
                .contains(ContributorBand.between(5, 9));
        // 屏蔽的不给
        assertThat(DisclosureKernel.presentContributorBand(ten, SUPPRESSED, params)).isEqualTo(Optional.empty());
        // 调用方说可以披露、但有价企业数不到 k_价：照样不给
        CellStats seven = DisclosureKernel.aggregate(pricedSales(repeat("100", 7)));
        assertThat(DisclosureKernel.presentContributorBand(seven, DISCLOSABLE, params)).isEqualTo(Optional.empty());
    }
}
