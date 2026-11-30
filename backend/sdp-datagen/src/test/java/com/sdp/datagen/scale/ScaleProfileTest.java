package com.sdp.datagen.scale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 规模模型和 docs/dev/performance.md 对得上：第 4 节的三档、第 1 节的基线总量。
 * 文档里的数是取整以后的“约”多少，所以比的是差多少个百分点，容差写在每条断言里。
 */
class ScaleProfileTest {

    @Test
    void 三档的企业数_数据池数_天数_照第4节的表() {
        assertThat(ScaleProfile.of(ScaleTier.S)).extracting(ScaleProfile::downstreamEnterprises, ScaleProfile::pools,
                ScaleProfile::historyDays).containsExactly(200, 5, 30);
        assertThat(ScaleProfile.of(ScaleTier.M)).extracting(ScaleProfile::downstreamEnterprises, ScaleProfile::pools,
                ScaleProfile::historyDays).containsExactly(2_000, 50, 90);
        assertThat(ScaleProfile.of(ScaleTier.L)).extracting(ScaleProfile::downstreamEnterprises, ScaleProfile::pools,
                ScaleProfile::historyDays).containsExactly(20_000, 500, 400);
    }

    @Test
    void 三档的明细行数_按第1节的单家日均算出来是这些数() {
        // 单家日均：销售 0.7×30 + 0.25×250 + 0.05×1300 = 148.5 行，库存 0.7×200 + 0.25×1500 + 0.05×6000 = 815 行
        assertThat(ScaleProfile.of(ScaleTier.S).detailRows()).isEqualTo(5_781_000L);
        assertThat(ScaleProfile.of(ScaleTier.M).detailRows()).isEqualTo(173_430_000L);
        assertThat(ScaleProfile.of(ScaleTier.L).detailRows()).isEqualTo(7_708_000_000L);
    }

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 三档的明细行数_和第4节表里写的数差不到百分之五(ScaleTier tier) {
        // 第 4 节的数是按“每家每天约 950 行”（1,900 万除以 2 万家）算了再取整的，模型按分档的日均算是 963.5 行：
        // S 档 578 万对文档的约 600 万（少 3.7%），M 档 1.73 亿对约 1.7 亿（多 2.0%），L 档 77.1 亿对约 76 亿（多 1.4%）
        ScaleProfile profile = ScaleProfile.of(tier);
        assertThat((double) profile.detailRows()).isCloseTo(tier.documentedDetailRows(),
                within(tier.documentedDetailRows() * 0.05));
        assertThat(profile.salesRows() + profile.inventoryRows()).isEqualTo(profile.detailRows());
    }

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 规模档的家数加起来等于下游企业数_占比是七成_两成半_半成(ScaleTier tier) {
        ScaleProfile profile = ScaleProfile.of(tier);
        int total = profile.downstreamEnterprises();
        assertThat(profile.enterprises(SizeClass.SMALL) + profile.enterprises(SizeClass.MEDIUM)
                + profile.enterprises(SizeClass.LARGE)).isEqualTo(total);
        assertThat(profile.enterprises(SizeClass.SMALL)).isEqualTo(total * 70 / 100);
        assertThat(profile.enterprises(SizeClass.MEDIUM)).isEqualTo(total * 25 / 100);
        assertThat(profile.enterprises(SizeClass.LARGE)).isEqualTo(total * 5 / 100);
    }

    @Test
    void 基线规模一天的行数_和第1节写的总量对得上() {
        // L 档就是基线规模：2 万家、500 个数据池
        ScaleProfile baseline = ScaleProfile.of(ScaleTier.L);
        assertThat(baseline.downstreamEnterprises()).isEqualTo(ScaleAssumptions.BASELINE_DOWNSTREAM);
        assertThat(baseline.pools()).isEqualTo(ScaleAssumptions.BASELINE_POOLS);

        // 文档：销售 300 万行每天、库存 1,600 万行每天，是取整的数；按分档日均算是 297 万、1,630 万
        assertThat(baseline.salesRowsPerDay()).isEqualTo(2_970_000L);
        assertThat(baseline.inventoryRowsPerDay()).isEqualTo(16_300_000L);
        assertThat((double) baseline.salesRowsPerDay()).isCloseTo(ScaleAssumptions.BASELINE_SALES_ROWS_PER_DAY,
                within(ScaleAssumptions.BASELINE_SALES_ROWS_PER_DAY * 0.02));
        assertThat((double) baseline.inventoryRowsPerDay()).isCloseTo(
                ScaleAssumptions.BASELINE_INVENTORY_ROWS_PER_DAY,
                within(ScaleAssumptions.BASELINE_INVENTORY_ROWS_PER_DAY * 0.02));
        // 文档：明细合计约 69 亿行每年
        long perYear = (baseline.salesRowsPerDay() + baseline.inventoryRowsPerDay()) * 365;
        assertThat((double) perYear).isCloseTo(ScaleAssumptions.BASELINE_DETAIL_ROWS_PER_YEAR,
                within(ScaleAssumptions.BASELINE_DETAIL_ROWS_PER_YEAR * 0.03));
    }

    @Test
    void 只有基线总量的几项_在基线规模下正好是文档的数_别的档按比例折算() {
        ScaleProfile baseline = ScaleProfile.of(ScaleTier.L);
        assertThat(baseline.factRows()).isEqualTo(ScaleAssumptions.BASELINE_FACT_ROWS_PER_DAY * 400);
        assertThat(baseline.quotaLedgerRows()).isEqualTo(ScaleAssumptions.BASELINE_QUOTA_LEDGER_ROWS_PER_DAY * 400);
        assertThat(baseline.materialMappings()).isEqualTo(ScaleAssumptions.BASELINE_MATERIAL_MAPPINGS);

        // S 档是基线的百分之一：每家每天 475 行事实、每个数据池每天 200 行台账、每家 2,000 条映射
        ScaleProfile small = ScaleProfile.of(ScaleTier.S);
        assertThat(small.factRows()).isEqualTo(200L * 475 * 30);
        assertThat(small.quotaLedgerRows()).isEqualTo(5L * 200 * 30);
        assertThat(small.materialMappings()).isEqualTo(200L * 2_000);
    }

    @Test
    void 上传报文至少要多少批_超过一千行的拆开() {
        // S 档一天：小型 140 家销售 1 批、库存 1 批；中型 50 家销售 1 批、库存 2 批；大型 10 家销售 2 批、库存 6 批
        ScaleProfile small = ScaleProfile.of(ScaleTier.S);
        assertThat(small.salesUploadBatches()).isEqualTo((140 + 50 + 10 * 2) * 30L);
        assertThat(small.inventoryUploadBatches()).isEqualTo((140 + 50 * 2 + 10 * 6) * 30L);
    }

    @Test
    void 按比例分成整数_加起来正好等于总数() {
        assertThat(Apportion.split(200, 700, 250, 50)).containsExactly(140, 50, 10);
        // 7 家分不匀：4.9、1.75、0.35。先各取整数部分 4、1、0，剩下的 2 家按小数部分从大到小补给前两份
        long[] parts = Apportion.split(7, 700, 250, 50);
        assertThat(parts[0] + parts[1] + parts[2]).isEqualTo(7);
        assertThat(parts).containsExactly(5, 2, 0);
        assertThat(Apportion.split(0, 1, 1)).containsExactly(0, 0);
        // 余数一样大时排在前面的先得，结果是确定的
        assertThat(Apportion.split(1, 1, 1)).containsExactly(1, 0);
        assertThatThrownBy(() -> Apportion.split(10, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Apportion.split(-1, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 自定的小规模_只给测试用() {
        ScaleProfile tiny = ScaleProfile.custom("T", 40, 2, 3);
        assertThat(tiny.tier()).isNull();
        assertThat(tiny.name()).isEqualTo("T");
        assertThat(tiny.enterprises(SizeClass.SMALL) + tiny.enterprises(SizeClass.MEDIUM)
                + tiny.enterprises(SizeClass.LARGE)).isEqualTo(40);
        assertThatThrownBy(() -> ScaleProfile.custom("X", 0, 1, 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
