package com.sdp.disclosure;

import static com.sdp.disclosure.Fixtures.CONTRIBUTOR_BANDS;
import static com.sdp.disclosure.Fixtures.cell;
import static com.sdp.disclosure.Fixtures.concat;
import static com.sdp.disclosure.Fixtures.inventory;
import static com.sdp.disclosure.Fixtures.prdDefaults;
import static com.sdp.disclosure.Fixtures.repeat;
import static com.sdp.disclosure.Fixtures.sales;
import static com.sdp.disclosure.Fixtures.volume;
import static com.sdp.disclosure.Verdict.DISCLOSABLE;
import static com.sdp.disclosure.Verdict.SUPPRESSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 第 12 步展示处理：数值取整、企业数换成区间、屏蔽的格子什么都不带（PV-06、PV-25、PV-88、UP-51）。
 */
class PresentationTest {

    private final DisclosureParams params = prdDefaults();

    private static DisclosureParams withRounding(String tonnageRounding) {
        return new DisclosureParams(20, 5, 50, 80, tonnageRounding, CONTRIBUTOR_BANDS, 8, 50, 80);
    }

    // ------------------------------------------------------------ 可以披露的格子

    @Test
    void shownCellCarriesRoundedValueAndBandOnly() {
        // 六家：200.4、200.4、200.4、200.4、200.4、232.6，合计 1234.6
        CellDisclosure result = DisclosureKernel.disclose(
                sales("200.4", "200.4", "200.4", "200.4", "200.4", "232.6"), params);
        assertThat(result).isEqualTo(
                new CellDisclosure.Shown(new BigDecimal("1235"), Optional.of(ContributorBand.between(5, 9))));
        // 给上游的结果里只有这两样：取整后的数、企业数的区间
        assertThat(CellDisclosure.Shown.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly("value", "contributorBand");
    }

    @Test
    void valueIsRoundedByTheTonnageRoundingParameter() {
        CellContributions cell = sales("200.4", "200.4", "200.4", "200.4", "200.4", "232.6");
        assertThat(shownValue(DisclosureKernel.disclose(cell, withRounding("1")))).isEqualByComparingTo("1235");
        assertThat(shownValue(DisclosureKernel.disclose(cell, withRounding("10")))).isEqualByComparingTo("1230");
        assertThat(shownValue(DisclosureKernel.disclose(cell, withRounding("100")))).isEqualByComparingTo("1200");
    }

    @Test
    void halfIsRoundedUp() {
        // 合计 1234.5 → 1235；合计 1235 取整到 10 吨 → 1240
        assertThat(shownValue(DisclosureKernel.disclose(
                sales("200", "200", "200", "200", "200", "234.5"), params))).isEqualByComparingTo("1235");
        assertThat(shownValue(DisclosureKernel.disclose(
                sales("200", "200", "200", "200", "200", "235"), withRounding("10")))).isEqualByComparingTo("1240");
    }

    @Test
    void smallTotalMayRoundToZeroButIsStillShown() {
        // 六家各 0.05 吨，合计 0.3 吨，取整后是 0：格子过了门槛，照规则给 0
        CellDisclosure result = DisclosureKernel.disclose(sales(repeat("0.05", 6)), params);
        assertThat(shownValue(result)).isEqualByComparingTo("0");
    }

    @Test
    void contributorCountIsShownAsBand() {
        assertThat(band(DisclosureKernel.disclose(sales(repeat("10", 5)), params)))
                .contains(ContributorBand.between(5, 9));
        assertThat(band(DisclosureKernel.disclose(sales(repeat("10", 9)), params)))
                .contains(ContributorBand.between(5, 9));
        assertThat(band(DisclosureKernel.disclose(sales(repeat("10", 10)), params)))
                .contains(ContributorBand.between(10, 19));
        assertThat(band(DisclosureKernel.disclose(sales(repeat("10", 20)), params)))
                .contains(ContributorBand.between(20, 49));
        assertThat(band(DisclosureKernel.disclose(sales(repeat("10", 50)), params)))
                .contains(ContributorBand.atLeast(50));
    }

    @Test
    void cellsWithDifferentCountsInTheSameBandLookTheSame() {
        // 五家各 12 吨和六家各 10 吨：合计都是 60，结果完全相同，分不出是几家
        assertThat(DisclosureKernel.disclose(sales(repeat("12", 5)), params))
                .isEqualTo(DisclosureKernel.disclose(sales(repeat("10", 6)), params));
    }

    @Test
    void bandIsWithheldWhenItWouldTellTheExactCount() {
        // k = 9 而区间表还是 5–9、10–19……：数值照给，企业数不显示
        DisclosureParams k9 = volume(9, 50, 80);
        CellDisclosure nine = DisclosureKernel.disclose(sales(repeat("10", 9)), k9);
        assertThat(shownValue(nine)).isEqualByComparingTo("90");
        assertThat(band(nine)).isEmpty();
        assertThat(band(DisclosureKernel.disclose(sales(repeat("10", 30)), k9))).isEmpty();
    }

    // ------------------------------------------------------------ 屏蔽的格子

    @Test
    void maskedCellCarriesNothing() {
        assertThat(CellDisclosure.Masked.class.getRecordComponents()).isEmpty();
        assertThat(Verdict.values()).containsExactly(DISCLOSABLE, SUPPRESSED);
    }

    @Test
    void maskedCellsAreIndistinguishableWhateverTheReason() {
        CellDisclosure tooFew = DisclosureKernel.disclose(sales("100", "100", "100"), params);
        CellDisclosure dominated = DisclosureKernel.disclose(sales("700", "60", "60", "60", "60", "60"), params);
        CellDisclosure topTwo = DisclosureKernel.disclose(sales("410", "400", "50", "50", "50", "40"), params);
        CellDisclosure empty = DisclosureKernel.disclose(sales(), params);
        CellDisclosure allZero = DisclosureKernel.disclose(sales(repeat("0", 8)), params);
        CellDisclosure negativeTotal = DisclosureKernel.disclose(sales("-7", "1", "1", "1", "1", "1"), params);
        CellStats fine = DisclosureKernel.aggregate(sales(repeat("100", 6)));
        CellDisclosure maskedByLaterStep = DisclosureKernel.present(fine, SUPPRESSED, params);

        List<CellDisclosure> all = List.of(tooFew, dominated, topTwo, empty, allZero, negativeTotal, maskedByLaterStep);
        for (CellDisclosure masked : all) {
            assertThat(masked).isEqualTo(CellDisclosure.MASKED).isSameAs(CellDisclosure.MASKED);
            assertThat(masked.toString()).isEqualTo("Masked[]");
            assertThat(masked.hashCode()).isEqualTo(CellDisclosure.MASKED.hashCode());
        }
        // 判定结果也只有“屏蔽”一种，分不出原因
        assertThat(DisclosureKernel.judge(DisclosureKernel.aggregate(sales("100", "100", "100")), params))
                .isSameAs(DisclosureKernel.judge(
                        DisclosureKernel.aggregate(sales("700", "60", "60", "60", "60", "60")), params));
    }

    @Test
    void zeroDataCellIsMaskedNotShownAsZero() {
        // 没有数据的格子不显示 0（显示 0 等于说“这里没有销量”），和别的屏蔽一样
        assertThat(DisclosureKernel.disclose(sales(), params)).isEqualTo(CellDisclosure.MASKED);
        assertThat(DisclosureKernel.disclose(CellContributions.empty(Measure.inventoryTonnage()), params))
                .isEqualTo(CellDisclosure.MASKED);
    }

    // ------------------------------------------------------------ 出数之前再判一次

    @Test
    void presentRefusesToShowACellThatFailsTheThresholdsWhateverTheCallerSays() {
        CellStats tooFew = DisclosureKernel.aggregate(sales("100", "100", "100", "100"));
        CellStats dominated = DisclosureKernel.aggregate(sales("700", "60", "60", "60", "60", "60"));
        CellStats inventoryDominated = DisclosureKernel.aggregate(inventory("700", "60", "60", "60", "60", "60"));
        CellStats negative = DisclosureKernel.aggregate(sales("-7", "1", "1", "1", "1", "1"));
        for (CellStats stats : List.of(tooFew, dominated, inventoryDominated, negative)) {
            assertThat(DisclosureKernel.present(stats, DISCLOSABLE, params)).isEqualTo(CellDisclosure.MASKED);
            assertThat(DisclosureKernel.presentContributorBand(stats, DISCLOSABLE, params)).isEmpty();
        }
    }

    @Test
    void laterStepsCanOnlyTurnACellFromShownToMasked() {
        CellStats fine = DisclosureKernel.aggregate(sales(repeat("100", 6)));
        assertThat(DisclosureKernel.present(fine, DISCLOSABLE, params)).isInstanceOf(CellDisclosure.Shown.class);
        assertThat(DisclosureKernel.present(fine, SUPPRESSED, params)).isEqualTo(CellDisclosure.MASKED);
        assertThat(DisclosureKernel.presentContributorBand(fine, SUPPRESSED, params)).isEmpty();
    }

    // ------------------------------------------------------------ 数量的取整精度由调用方给

    @Test
    void quantityCellNeedsItsOwnRoundingRule() {
        CellContributions pieces = cell(Measure.salesQuantity("件"), concat(repeat("10.26", 5), repeat("1.04", 1)));
        // 合计 52.34，品名配置的精度 0.1
        CellDisclosure result = DisclosureKernel.disclose(pieces, params, RoundingRule.ofStep("0.1"));
        assertThat(shownValue(result)).isEqualByComparingTo("52.3");
        assertThat(band(result)).contains(ContributorBand.between(5, 9));
        // 数量的格子不能用吨位修约
        assertThatThrownBy(() -> DisclosureKernel.disclose(pieces, params))
                .isInstanceOf(IllegalArgumentException.class);
        // 吨位的格子不接受另传取整规则（那样能绕过参数里的吨位修约）
        assertThatThrownBy(() -> DisclosureKernel.disclose(sales(repeat("10", 6)), params, RoundingRule.ofStep("0.001")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void quantityCellIsJudgedWithTheSameThresholds() {
        CellContributions dominated = cell(Measure.salesQuantity("件"), "700", "60", "60", "60", "60", "60");
        assertThat(DisclosureKernel.disclose(dominated, params, RoundingRule.ofStep("1")))
                .isEqualTo(CellDisclosure.MASKED);
        CellStats tooFew = DisclosureKernel.aggregate(cell(Measure.inventoryQuantity("箱"), "10", "10"));
        assertThat(DisclosureKernel.present(tooFew, DISCLOSABLE, params, RoundingRule.ofStep("1")))
                .isEqualTo(CellDisclosure.MASKED);
    }

    // ------------------------------------------------------------ 精确值不进日志

    @Test
    void exactValuesAreNotPrinted() {
        CellContributions contributions = sales("987654.321", "123456.789", "5", "5", "5", "5");
        CellStats stats = DisclosureKernel.aggregate(contributions);
        EnterpriseContribution row = new EnterpriseContribution(Fixtures.FIRST_ENTERPRISE_ID, new BigDecimal("987654.321"));
        for (String printed : List.of(contributions.toString(), stats.toString(), row.toString())) {
            assertThat(printed).doesNotContain("987654").doesNotContain("123456").doesNotContain("1111131")
                    .doesNotContain(String.valueOf(Fixtures.FIRST_ENTERPRISE_ID));
        }
        // 贡献企业数也不在里面
        assertThat(stats.toString()).doesNotContain("6");
    }

    private static BigDecimal shownValue(CellDisclosure disclosure) {
        assertThat(disclosure).isInstanceOf(CellDisclosure.Shown.class);
        return ((CellDisclosure.Shown) disclosure).value();
    }

    private static Optional<ContributorBand> band(CellDisclosure disclosure) {
        assertThat(disclosure).isInstanceOf(CellDisclosure.Shown.class);
        return ((CellDisclosure.Shown) disclosure).contributorBand();
    }
}
