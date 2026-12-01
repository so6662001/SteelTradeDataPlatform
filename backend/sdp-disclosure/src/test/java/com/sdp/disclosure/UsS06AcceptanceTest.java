package com.sdp.disclosure;

import static com.sdp.disclosure.Fixtures.cell;
import static com.sdp.disclosure.Fixtures.concat;
import static com.sdp.disclosure.Fixtures.inventory;
import static com.sdp.disclosure.Fixtures.prdDefaults;
import static com.sdp.disclosure.Fixtures.pricedSales;
import static com.sdp.disclosure.Fixtures.repeat;
import static com.sdp.disclosure.Fixtures.sales;
import static com.sdp.disclosure.Verdict.DISCLOSABLE;
import static com.sdp.disclosure.Verdict.SUPPRESSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * US-S06 的验收标准和需求文档附录 C 的反推用例里，落在判定内核这一层的部分。门槛用 PRD 的建议值
 * （N_min 20、k 5、优势度 50%、80%、k_价 8）。
 *
 * <p>US-S06 第 6、7、10 条（追加合并、日粒度并入更长周期、上下级地区追加屏蔽和整周期）是引擎和查询形态校验的事
 * （T-M4-05、T-M4-06），第 9 条的附录 C 用例大部分要等引擎、出口都有了才能整条验（T-M4-13）；
 * 这里只验每一条里由内核负责的那一下判定。
 */
class UsS06AcceptanceTest {

    private final DisclosureParams params = prdDefaults();

    private Verdict judge(CellContributions contributions) {
        return DisclosureKernel.judge(DisclosureKernel.aggregate(contributions), params);
    }

    @Test
    @DisplayName("US-S06 第 1 条：数据池有效企业数小于 N_min 时不提供任何聚合数据（内核给出够不够）")
    void usS06Criterion1PoolBelowNMin() {
        assertThat(DisclosureKernel.judgePool(19, params).sufficient()).isFalse();
        assertThat(DisclosureKernel.judgePool(19, params).shortfall()).isEqualTo(1);
        assertThat(DisclosureKernel.judgePool(20, params).sufficient()).isTrue();
    }

    @Test
    @DisplayName("US-S06 第 2 条：贡献企业数小于 k 时屏蔽")
    void usS06Criterion2FewerThanK() {
        assertThat(judge(sales(repeat("100", 4)))).isEqualTo(SUPPRESSED);
        assertThat(judge(sales(repeat("100", 5)))).isEqualTo(DISCLOSABLE);
        assertThat(DisclosureKernel.disclose(sales(repeat("100", 4)), params)).isEqualTo(CellDisclosure.MASKED);
    }

    @Test
    @DisplayName("US-S06 第 3 条：最大一家占比超过优势度 1，或前两家合计超过优势度 2 时屏蔽")
    void usS06Criterion3Dominance() {
        // 最大一家 50.001%
        assertThat(judge(sales("50.001", "12.499", "12.5", "12.5", "12.5"))).isEqualTo(SUPPRESSED);
        // 最大一家正好 50%：没有超过
        assertThat(judge(sales("50", "12.5", "12.5", "12.5", "12.5"))).isEqualTo(DISCLOSABLE);
        // 前两家 80.001%（最大一家 40.001%，没有超过优势度 1）
        assertThat(judge(sales("40.001", "40", "6.666", "6.666", "6.667"))).isEqualTo(SUPPRESSED);
        // 前两家正好 80%：没有超过
        assertThat(judge(sales("40", "40", "6.666", "6.667", "6.667"))).isEqualTo(DISCLOSABLE);
    }

    @Test
    @DisplayName("US-S06 第 4 条：比率类指标的分子、分母任一被屏蔽则屏蔽")
    void usS06Criterion4Ratio() {
        assertThat(DisclosureKernel.judgeDerived(List.of(SUPPRESSED, DISCLOSABLE))).isEqualTo(SUPPRESSED);
        assertThat(DisclosureKernel.judgeDerived(List.of(DISCLOSABLE, SUPPRESSED))).isEqualTo(SUPPRESSED);
        assertThat(DisclosureKernel.judgeDerived(List.of(DISCLOSABLE, DISCLOSABLE))).isEqualTo(DISCLOSABLE);
    }

    @Test
    @DisplayName("US-S06 第 5 条：销量与库存分别判定；吨位与数量分别判定")
    void usS06Criterion5SeparateJudgments() {
        // 同一个格子：销量六家均匀，库存只有四家
        assertThat(judge(sales(repeat("100", 6)))).isEqualTo(DISCLOSABLE);
        assertThat(judge(inventory(repeat("100", 4)))).isEqualTo(SUPPRESSED);
        // 同一批企业：吨位六家均匀，数量有一家占 70%
        assertThat(judge(cell(Measure.salesQuantity("件"), "700", "60", "60", "60", "60", "60"))).isEqualTo(SUPPRESSED);
        // 吨位和数量不相加
        assertThatThrownBy(() -> CellContributions.combine(
                List.of(sales("1"), cell(Measure.salesQuantity("件"), "1")))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("US-S06 第 8 条：上卷后的格子重新做两级聚合和判定，不用子格子的结果推算（内核给出按企业合并的贡献）")
    void usS06Criterion8RollUpIsAggregatedAgain() {
        // 三个城市各三家，其中两家在三个城市都有数据：上卷到省是五家，不是九家
        CellContributions cityA = CellContributions.of(Measure.salesTonnage(), List.of(
                row(1, "100"), row(2, "100"), row(3, "100")));
        CellContributions cityB = CellContributions.of(Measure.salesTonnage(), List.of(
                row(1, "100"), row(2, "100"), row(4, "100")));
        CellContributions cityC = CellContributions.of(Measure.salesTonnage(), List.of(
                row(1, "100"), row(2, "100"), row(5, "100")));
        CellStats province = DisclosureKernel.aggregate(CellContributions.combine(List.of(cityA, cityB, cityC)));
        assertThat(province.contributorCount()).isEqualTo(5);
        assertThat(province.top1()).isEqualByComparingTo("300");
        assertThat(province.top2Sum()).isEqualByComparingTo("600");
        assertThat(province.total()).isEqualByComparingTo("900");
        // 五家，最大一家 300 ÷ 900、前两家 600 ÷ 900，都没有超限：可以披露。按子格子推（每个城市三家）得不出这个结论
        assertThat(DisclosureKernel.judge(province, params)).isEqualTo(DISCLOSABLE);
        // 聚合结果没有“两份合成一份”的做法：只能从贡献重新聚合
        assertThat(CellStats.class.getDeclaredMethods())
                .filteredOn(method -> Modifier.isPublic(method.getModifiers()))
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("measure", "total", "contributorCount", "top1", "top2Sum", "hasNoData",
                        "toString", "hashCode", "equals");
    }

    private static EnterpriseContribution row(int enterprise, String amount) {
        return new EnterpriseContribution(Fixtures.FIRST_ENTERPRISE_ID + enterprise, new BigDecimal(amount));
    }

    // ------------------------------------------------------------ US-S06 第 9 条：附录 C 里落在内核的用例

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“小池”：数据池只有 19 家，不提供任何聚合数据")
    void usS06AppendixCSmallPool() {
        assertThat(DisclosureKernel.judgePool(19, params)).isEqualTo(new PoolVerdict(false, 1));
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“带动：小池”：数据池只有 12 家协议户，不提供任何聚合数据")
    void usS06AppendixCSmallPoolOfTwelve() {
        assertThat(DisclosureKernel.judgePool(12, params)).isEqualTo(new PoolVerdict(false, 8));
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“单维穷举”：只有 3 家企业有数据的城市，该单元格屏蔽")
    void usS06AppendixCThreeEnterprises() {
        assertThat(DisclosureKernel.disclose(sales("120", "80", "100"), params)).isEqualTo(CellDisclosure.MASKED);
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“优势度”：6 家贡献，其中 1 家占 70%，屏蔽")
    void usS06AppendixCDominance() {
        assertThat(DisclosureKernel.disclose(sales("700", "60", "60", "60", "60", "60"), params))
                .isEqualTo(CellDisclosure.MASKED);
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“数量优势度”：非钢材单元格 6 家贡献，其中 1 家占数量的 70%，屏蔽")
    void usS06AppendixCQuantityDominance() {
        assertThat(DisclosureKernel.disclose(cell(Measure.salesQuantity("件"), "700", "60", "60", "60", "60", "60"),
                params, RoundingRule.ofStep("1"))).isEqualTo(CellDisclosure.MASKED);
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“比率屏蔽”：库存可披露但销量被屏蔽的单元格，可销天数屏蔽")
    void usS06AppendixCRatio() {
        Verdict inventoryVerdict = judge(inventory(repeat("500", 6)));
        Verdict salesVerdict = judge(sales("100", "100", "100"));
        assertThat(inventoryVerdict).isEqualTo(DISCLOSABLE);
        assertThat(salesVerdict).isEqualTo(SUPPRESSED);
        assertThat(DisclosureKernel.judgeDerived(List.of(inventoryVerdict, salesVerdict))).isEqualTo(SUPPRESSED);
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“价格小样本”：20 家有销量，其中只有 6 家上传了价格，销量披露，价格屏蔽")
    void usS06AppendixCPriceSmallSample() {
        CellStats volume = DisclosureKernel.aggregate(sales(repeat("100", 20)));
        Verdict volumeVerdict = DisclosureKernel.judge(volume, params);
        assertThat(DisclosureKernel.present(volume, volumeVerdict, params)).isInstanceOf(CellDisclosure.Shown.class);
        CellStats priced = DisclosureKernel.aggregate(pricedSales(repeat("100", 6)));
        assertThat(DisclosureKernel.judgePrice(priced, volumeVerdict, params)).isEqualTo(SUPPRESSED);
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“价格优势度”：10 家有价，其中 1 家占有价销量的 70%，价格屏蔽")
    void usS06AppendixCPriceDominance() {
        CellStats priced = DisclosureKernel.aggregate(pricedSales(concat(new String[] {"630"}, repeat("30", 9))));
        assertThat(DisclosureKernel.judgePrice(priced, DISCLOSABLE, params)).isEqualTo(SUPPRESSED);
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“有价销量反推”：有价样本的精确销量合计从内核拿不到")
    void usS06AppendixCPricedSalesTotal() {
        CellStats priced = DisclosureKernel.aggregate(pricedSales(repeat("100", 10)));
        assertThatThrownBy(() -> DisclosureKernel.present(priced, DISCLOSABLE, params))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“上卷：第二维度不足”“未分段”：只有 2 家、1 家企业的格子不单独披露")
    void usS06AppendixCTwoOrOneEnterprise() {
        assertThat(DisclosureKernel.disclose(sales("300", "200"), params)).isEqualTo(CellDisclosure.MASKED);
        assertThat(DisclosureKernel.disclose(sales("300"), params)).isEqualTo(CellDisclosure.MASKED);
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“地区方向，不可见的不止一个省”：两省各 1 家，合计仍不满足披露条件")
    void usS06AppendixCTwoHiddenProvinces() {
        CellContributions provinceA = CellContributions.of(Measure.salesTonnage(), List.of(row(1, "300")));
        CellContributions provinceB = CellContributions.of(Measure.salesTonnage(), List.of(row(2, "200")));
        assertThat(judge(CellContributions.combine(List.of(provinceA, provinceB)))).isEqualTo(SUPPRESSED);
    }

    @Test
    @DisplayName("US-S06 第 9 条，附录 C“回补正好达到 k”：涉及 5 家并满足优势度的格子回补，涉及 4 家的不回补（内核给出判定）")
    void usS06AppendixCBackfillBatch() {
        // 最小回补批量 5（等于 k），和两个优势度一起当门槛；回补前后同一个格子的差按企业给进来
        CellThresholds backfill = new CellThresholds(5, params.dominance1Percent(), params.dominance2Percent());
        CellStats five = DisclosureKernel.aggregate(sales(repeat("20", 5)));
        CellStats four = DisclosureKernel.aggregate(sales(repeat("20", 4)));
        CellStats fiveDominated = DisclosureKernel.aggregate(sales("70", "10", "10", "5", "5"));
        assertThat(DisclosureKernel.judgeAgainst(five, backfill)).isEqualTo(DISCLOSABLE);
        assertThat(DisclosureKernel.judgeAgainst(four, backfill)).isEqualTo(SUPPRESSED);
        assertThat(DisclosureKernel.judgeAgainst(fiveDominated, backfill)).isEqualTo(SUPPRESSED);
    }
}
