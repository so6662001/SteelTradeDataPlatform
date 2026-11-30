package com.sdp.datagen;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.datagen.core.DomainGenerator;
import com.sdp.datagen.core.PlannedDomain;
import com.sdp.datagen.core.TablePlan;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.datagen.scale.ScaleTier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * “只算不写”：每一档每个域要造多少行。这里把三档现在能造的行数钉住，哪个数变了测试会说。
 */
class PlanReportTest {

    @Test
    void S档现在能造的每张表的行数() {
        assertThat(rowsNow(ScaleTier.S)).containsExactly(
                Map.entry("sdp_biz.enterprise", 205L),
                Map.entry("sdp_biz.enterprise_downstream_status", 200L),
                Map.entry("sdp_biz.enterprise_status_event", 427L),
                Map.entry("sdp_biz.buyer", 6L),
                Map.entry("sdp_biz.buyer_member", 7L),
                Map.entry("sdp_biz.md_warehouse", 30L),
                Map.entry("sdp_biz.md_warehouse_alias", 60L));
        assertThat(PlanReport.of(ScaleTier.S).rowsNow()).isEqualTo(935L);
    }

    @Test
    void M档和L档现在能造的每张表的行数() {
        assertThat(rowsNow(ScaleTier.M)).containsExactly(
                Map.entry("sdp_biz.enterprise", 2_049L),
                Map.entry("sdp_biz.enterprise_downstream_status", 2_000L),
                Map.entry("sdp_biz.enterprise_status_event", 4_270L),
                Map.entry("sdp_biz.buyer", 51L),
                Map.entry("sdp_biz.buyer_member", 31L),
                Map.entry("sdp_biz.md_warehouse", 300L),
                Map.entry("sdp_biz.md_warehouse_alias", 600L));
        assertThat(rowsNow(ScaleTier.L)).containsExactly(
                Map.entry("sdp_biz.enterprise", 20_490L),
                Map.entry("sdp_biz.enterprise_downstream_status", 20_000L),
                Map.entry("sdp_biz.enterprise_status_event", 42_700L),
                Map.entry("sdp_biz.buyer", 510L),
                Map.entry("sdp_biz.buyer_member", 304L),
                Map.entry("sdp_biz.md_warehouse", 3_000L),
                Map.entry("sdp_biz.md_warehouse_alias", 6_000L));
    }

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 还造不了的域_销售加库存就是第4节的明细行数(ScaleTier tier) {
        ScaleProfile profile = ScaleProfile.of(tier);
        Map<String, List<TablePlan>> planned = new LinkedHashMap<>();
        for (PlannedDomain domain : Domains.planned()) {
            assertThat(domain.waitingFor()).as("%s 在等哪个任务", domain.name()).matches("T-M\\d-\\d\\d.*");
            planned.put(domain.name(), domain.plan(profile));
        }
        assertThat(planned.keySet()).containsExactly("masterdata", "app-key", "material-mapping", "sales",
                "inventory", "upload", "pool", "fact");
        long detail = planned.get("sales").get(0).rows() + planned.get("inventory").get(0).rows();
        assertThat(detail).isEqualTo(profile.detailRows());
        assertThat(planned.get("pool").get(0).rows()).isEqualTo(tier.pools());

        // 第 1 节没有给假设的，不编一个数出来
        assertThat(planned.get("masterdata")).allMatch(plan -> !plan.known());
        assertThat(planned.get("app-key")).allMatch(plan -> !plan.known());
        assertThat(planned.get("pool").get(1).known()).as("数据池成员").isFalse();
        // 上传报文按批算，不算进行数里
        assertThat(planned.get("upload")).allMatch(plan -> plan.unit().equals(TablePlan.BATCHES));
        PlanReport report = PlanReport.of(tier);
        assertThat(report.rowsLater()).isEqualTo(detail + profile.materialMappings() + profile.pools()
                + profile.quotaLedgerRows() + profile.factRows());
    }

    @Test
    void 打印出来的文字里有和第4节的对比_有每个域_有在等的任务() {
        List<String> lines = PlanReport.of(ScaleTier.S).lines();
        String text = String.join("\n", lines);
        assertThat(lines.get(0)).contains("规模档 S", "下游企业 200 家", "小型 140、中型 50、大型 10", "数据池 5 个", "历史 30 天");
        assertThat(text).contains("明细（销售加库存）5,781,000 行", "第 4 节写的是约 6,000,000 行，差 -3.7%");
        assertThat(text).contains("sdp_biz.enterprise", "sdp_biz.md_warehouse_alias", "合计 935 行");
        assertThat(text).contains("销售明细（sales），等 T-M2-06、T-M2-07", "没有算", "6,300 批", "9,000 批");
        assertThat(PlanReport.of(ScaleTier.M).detailDeviationPercent()).isBetween(2.0, 2.1);
        assertThat(PlanReport.of(ScaleTier.L).detailDeviationPercent()).isBetween(1.4, 1.5);
    }

    @Test
    void 清单里的域名字不重复_每个生成器的计划和它的表一一对应() {
        List<DomainGenerator> generators = Domains.generators();
        assertThat(generators).extracting(DomainGenerator::name).containsExactly("enterprise", "buyer", "warehouse");
        ScaleProfile profile = ScaleProfile.of(ScaleTier.S);
        for (DomainGenerator generator : generators) {
            assertThat(generator.plan(profile)).extracting(TablePlan::target)
                    .containsExactlyElementsOf(generator.tables().stream().map(t -> t.qualifiedName()).toList());
        }
        assertThat(Domains.planned()).extracting(PlannedDomain::name).doesNotHaveDuplicates()
                .doesNotContain("enterprise", "buyer", "warehouse");
    }

    private static Map<String, Long> rowsNow(ScaleTier tier) {
        ScaleProfile profile = ScaleProfile.of(tier);
        Map<String, Long> rows = new LinkedHashMap<>();
        for (DomainGenerator generator : Domains.generators()) {
            generator.plan(profile).forEach(plan -> rows.put(plan.target(), plan.rows()));
        }
        return rows;
    }
}
