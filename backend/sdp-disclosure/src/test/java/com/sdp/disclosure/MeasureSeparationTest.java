package com.sdp.disclosure;

import static com.sdp.disclosure.Fixtures.cell;
import static com.sdp.disclosure.Fixtures.inventory;
import static com.sdp.disclosure.Fixtures.prdDefaults;
import static com.sdp.disclosure.Fixtures.repeat;
import static com.sdp.disclosure.Fixtures.sales;
import static com.sdp.disclosure.Verdict.DISCLOSABLE;
import static com.sdp.disclosure.Verdict.SUPPRESSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * PRD 08 第 1.2 节：销量与库存分别判定（PV-05），吨位与数量各自判定、不相加（PV-89）；
 * 第 1.1 节第 10 步：比率类指标的分子、分母任一被屏蔽则屏蔽（PV-04）。
 */
class MeasureSeparationTest {

    private final DisclosureParams params = prdDefaults();

    private Verdict judge(CellContributions contributions) {
        return DisclosureKernel.judge(DisclosureKernel.aggregate(contributions), params);
    }

    // ------------------------------------------------------------ 销量与库存

    @Test
    void salesPassesWhileInventoryFails() {
        // 同一个格子、同样六家企业：销量很平均，库存有一家占了 70%
        CellContributions salesCell = sales(repeat("100", 6));
        CellContributions inventoryCell = inventory("700", "60", "60", "60", "60", "60");
        assertThat(judge(salesCell)).isEqualTo(DISCLOSABLE);
        assertThat(judge(inventoryCell)).isEqualTo(SUPPRESSED);
    }

    @Test
    void inventoryPassesWhileSalesFails() {
        // 六家都有库存，只有三家有销量
        CellContributions salesCell = sales("100", "100", "100", "0", "0", "0");
        CellContributions inventoryCell = inventory(repeat("500", 6));
        assertThat(judge(salesCell)).isEqualTo(SUPPRESSED);
        assertThat(judge(inventoryCell)).isEqualTo(DISCLOSABLE);
    }

    @Test
    void inventoryDominanceIsComputedOnInventoryNotOnSales() {
        // 库存按库存量算优势度：销量里占 70% 的那一家，库存和别人一样多，库存照样可以披露
        CellContributions salesCell = sales("700", "60", "60", "60", "60", "60");
        CellContributions inventoryCell = inventory(repeat("500", 6));
        assertThat(judge(salesCell)).isEqualTo(SUPPRESSED);
        assertThat(judge(inventoryCell)).isEqualTo(DISCLOSABLE);
        // 库存的展示结果不受销量的影响
        assertThat(DisclosureKernel.disclose(inventoryCell, params))
                .isEqualTo(new CellDisclosure.Shown(new BigDecimal("3000"),
                        Optional.of(ContributorBand.between(5, 9))));
        assertThat(DisclosureKernel.disclose(salesCell, params)).isEqualTo(CellDisclosure.MASKED);
    }

    @Test
    void salesAndInventoryCannotBeCombinedIntoOneCell() {
        assertThatThrownBy(() -> CellContributions.combine(List.of(sales("1", "2"), inventory("3", "4"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sales("1", "2").minus(inventory("3", "4")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------ 吨位与数量

    @Test
    void tonnageAndQuantityAreJudgedSeparately() {
        // 同一批企业：吨位的格子六家，数量的格子只有两家
        CellContributions tonnage = sales(repeat("100", 6));
        CellContributions quantity = cell(Measure.salesQuantity("件"), "30", "20");
        assertThat(judge(tonnage)).isEqualTo(DISCLOSABLE);
        assertThat(judge(quantity)).isEqualTo(SUPPRESSED);
    }

    @Test
    void quantityDominanceIsComputedOnQuantity() {
        // 附录 C“数量优势度”：某非钢材单元格 6 家贡献，其中 1 家占数量的 70%：屏蔽
        assertThat(judge(cell(Measure.salesQuantity("件"), "700", "60", "60", "60", "60", "60"))).isEqualTo(SUPPRESSED);
        assertThat(judge(cell(Measure.salesQuantity("件"), repeat("100", 6)))).isEqualTo(DISCLOSABLE);
    }

    @Test
    void tonnageAndQuantityCannotBeAdded() {
        CellContributions tonnage = sales(repeat("100", 6));
        CellContributions pieces = cell(Measure.salesQuantity("件"), repeat("100", 6));
        assertThatThrownBy(() -> CellContributions.combine(List.of(tonnage, pieces)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("吨位和数量不相加");
        assertThatThrownBy(() -> tonnage.minus(pieces)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void differentQuantityUnitsCannotBeAdded() {
        CellContributions pieces = cell(Measure.salesQuantity("件"), repeat("100", 6));
        CellContributions boxes = cell(Measure.salesQuantity("箱"), repeat("100", 6));
        assertThatThrownBy(() -> CellContributions.combine(List.of(pieces, boxes)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不同的数量单位不相加");
        // 单位相同的可以合
        CellContributions merged = CellContributions.combine(List.of(pieces, cell(Measure.salesQuantity("件"), "1", "2")));
        assertThat(DisclosureKernel.aggregate(merged).total()).isEqualByComparingTo("603");
    }

    @Test
    void meteringRequiresAUnitExactlyForQuantity() {
        assertThatThrownBy(() -> Metering.quantity(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Metering.quantity(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Metering(Metering.Type.TONNAGE, "件")).isInstanceOf(IllegalArgumentException.class);
        assertThat(Metering.tonnage()).isEqualTo(new Metering(Metering.Type.TONNAGE, null));
    }

    // ------------------------------------------------------------ 比率类指标

    @Test
    void ratioIsSuppressedWhenNumeratorIsSuppressed() {
        assertThat(DisclosureKernel.judgeDerived(List.of(SUPPRESSED, DISCLOSABLE))).isEqualTo(SUPPRESSED);
    }

    @Test
    void ratioIsSuppressedWhenDenominatorIsSuppressed() {
        assertThat(DisclosureKernel.judgeDerived(List.of(DISCLOSABLE, SUPPRESSED))).isEqualTo(SUPPRESSED);
    }

    @Test
    void ratioIsSuppressedWhenBothAreSuppressed() {
        assertThat(DisclosureKernel.judgeDerived(List.of(SUPPRESSED, SUPPRESSED))).isEqualTo(SUPPRESSED);
    }

    @Test
    void ratioIsDisclosableOnlyWhenEveryOperandIs() {
        assertThat(DisclosureKernel.judgeDerived(List.of(DISCLOSABLE, DISCLOSABLE))).isEqualTo(DISCLOSABLE);
        assertThat(DisclosureKernel.judgeDerived(List.of(DISCLOSABLE))).isEqualTo(DISCLOSABLE);
    }

    @Test
    void derivedMetricWithAnyNumberOfOperandsExhaustively() {
        // 1 到 6 个操作数的全部组合：只有全部可以披露时才可以披露
        for (int n = 1; n <= 6; n++) {
            for (int mask = 0; mask < (1 << n); mask++) {
                Verdict[] operands = new Verdict[n];
                boolean allDisclosable = true;
                for (int i = 0; i < n; i++) {
                    boolean disclosable = (mask & (1 << i)) != 0;
                    operands[i] = disclosable ? DISCLOSABLE : SUPPRESSED;
                    allDisclosable &= disclosable;
                }
                assertThat(DisclosureKernel.judgeDerived(List.of(operands)))
                        .as("操作数 %s", List.of(operands))
                        .isEqualTo(allDisclosable ? DISCLOSABLE : SUPPRESSED);
            }
        }
    }

    @Test
    void ratioWithoutOperandsIsRejected() {
        assertThatThrownBy(() -> DisclosureKernel.judgeDerived(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sellableDaysFollowsSalesAndInventory() {
        // 可销天数 = 期末库存量 ÷ 日均销量：库存可披露而销量被屏蔽，可销天数屏蔽；反过来也屏蔽
        Verdict salesFails = judge(sales("100", "100", "100"));
        Verdict inventoryPasses = judge(inventory(repeat("500", 6)));
        assertThat(DisclosureKernel.judgeDerived(List.of(inventoryPasses, salesFails))).isEqualTo(SUPPRESSED);

        Verdict salesPasses = judge(sales(repeat("100", 6)));
        Verdict inventoryFails = judge(inventory("700", "60", "60", "60", "60", "60"));
        assertThat(DisclosureKernel.judgeDerived(List.of(inventoryFails, salesPasses))).isEqualTo(SUPPRESSED);

        assertThat(DisclosureKernel.judgeDerived(List.of(inventoryPasses, salesPasses))).isEqualTo(DISCLOSABLE);
    }
}
