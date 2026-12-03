package com.sdp.params.disclosure.persistence.biz;

import static com.sdp.params.disclosure.DisclosureTestKit.value;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.disclosure.DisclosureGranularityCodec;
import com.sdp.params.persistence.biz.ParamsItDb;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 披露粒度两张表的存取，连真的 TiDB、用业务后台自己的账号，表是照迁移脚本建的临时表（it_dsc_store_ 开头）。
 * 起步值照迁移脚本填进临时表来核对；正式的两张表只读不写。
 */
@SdpIntegrationTest
class JdbcDisclosureGranularityStoreIT {

    private static final LocalDateTime T1 = LocalDateTime.of(2026, 11, 30, 9, 0, 0, 123_000_000);
    private static final List<String> REPORT = new ArrayList<>();

    private static DisclosureItDb.Tables tables;
    private static JdbcTemplate admin;
    private static JdbcTemplate app;
    private static JdbcDisclosureGranularityStore store;

    @BeforeAll
    static void createTables() {
        tables = DisclosureItDb.create("store");
        admin = ParamsItDb.admin();
        app = ParamsItDb.as(SdpApp.BIZ_API);
        store = tables.store(app);
    }

    @AfterAll
    static void dropTablesAndWriteReport() throws IOException {
        tables.drop();
        Path report = Path.of("target", "disclosure-granularity-plan-report.txt");
        Files.createDirectories(report.getParent());
        Files.write(report, REPORT, StandardCharsets.UTF_8);
    }

    @BeforeEach
    void seed() {
        tables.truncate();
        tables.seed();
    }

    private static Map<String, CategoryDisclosureGranularity> byCode(List<CategoryDisclosureGranularity> rows) {
        Map<String, CategoryDisclosureGranularity> map = new LinkedHashMap<>();
        rows.forEach(row -> map.put(row.categoryCode(), row));
        return map;
    }

    // ---------------------------------------------------------------- 起步值

    @Test
    void 起步值_九个大类各一行_版本号0_前三项和原型的示例一致_品名以下只到全国_整周期都不单独设() {
        Map<String, CategoryDisclosureGranularity> rows = byCode(store.findAll());

        Map<String, DisclosureGranularity> expected = new LinkedHashMap<>();
        // 品名以下可组合的地区：需求文档 21.21（业务方 2026-12-01 确认）只出全国；V182 写的省、地级市由 V282 改成全国。
        // 整周期：V190 把所有大类都改成了旬，和全平台默认值的起步值一样，V282 再改成不单独设（跟默认值）
        expected.put("CONSTRUCTION_STEEL", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        expected.put("HOT_ROLLED_COIL", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        expected.put("MEDIUM_PLATE", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        expected.put("COLD_ROLLED_COATED", value("CITY", "DAY", "MATERIAL", "NATIONAL", null));
        expected.put("PIPE", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        expected.put("SECTION_STEEL", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        expected.put("SPECIAL_STEEL", value("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", null));
        expected.put("STAINLESS_STEEL", value("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", null));
        expected.put("AUX_MATERIAL", value("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", null));
        assertThat(rows.keySet()).containsExactlyInAnyOrderElementsOf(expected.keySet());
        expected.forEach((code, granularity) -> {
            CategoryDisclosureGranularity row = rows.get(code);
            assertThat(row.granularity()).as(code).isEqualTo(granularity);
            assertThat(row.versionNo()).as(code).isZero();
            assertThat(row.initial()).as(code).isTrue();
            assertThat(row.effectiveFrom()).as(code).isNull();
            assertThat(row.changeId()).as(code).isNull();
        });
    }

    @Test
    void 起步值_实际执行的整周期所有大类都是旬_已确认N89_现行表和版本表一致() {
        for (CategoryDisclosureGranularity row : store.findAll()) {
            assertThat(row.granularity().wholePeriodSet()).as(row.categoryCode()).isFalse();
            assertThat(row.granularity().executedWholePeriod(DisclosureWholePeriod.TEN_DAY)).as(row.categoryCode())
                    .isEqualTo(DisclosureWholePeriod.TEN_DAY);
            assertThat(row.granularity().subProductRegion()).as(row.categoryCode())
                    .isEqualTo(DisclosureSubProductRegion.NATIONAL);
            assertThat(store.version(row.categoryCode(), 0)).as(row.categoryCode()).contains(row);
        }
    }

    @Test
    void 改起步值的脚本_只动还停在起步值的大类_生效过变更的大类和它的历史版本不动() {
        // 钢管已经生效过一版（整周期季），它在版本表里的 0 版还是 V182 写的月
        // 先把两个大类退回 V182 写的样子（整周期月）
        for (String table : List.of(tables.current(), tables.version())) {
            admin.update("UPDATE " + table + " SET whole_period = 'MONTH'"
                    + " WHERE category_code IN ('PIPE', 'SECTION_STEEL')");
        }
        store.record(new CategoryDisclosureGranularity("PIPE",
                value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"), 1, T1, 9_620_000_000_009L), T1);

        tables.applyWholePeriodTenDay();

        // 型钢还停在起步值：现行表和 0 版都改成旬
        assertThat(byCode(store.findAll()).get("SECTION_STEEL").granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(store.version("SECTION_STEEL", 0).orElseThrow().granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.TEN_DAY);
        // 钢管生效过变更：现行的还是季，0 版还是月
        assertThat(byCode(store.findAll()).get("PIPE").granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(store.version("PIPE", 0).orElseThrow().granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.MONTH);
        // 再执行一遍结果不变
        tables.applyWholePeriodTenDay();
        assertThat(store.version("PIPE", 0).orElseThrow().granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.MONTH);
    }

    @Test
    void 起步值_每一行都过得了提交时的那一套内容检查_版本表里有同样的0版() {
        for (CategoryDisclosureGranularity row : store.findAll()) {
            String canonical = DisclosureGranularityCodec.canonical(row.granularity());
            assertThat(DisclosureGranularityCodec.parse(canonical)).as(row.categoryCode())
                    .isEqualTo(row.granularity());
            assertThat(store.version(row.categoryCode(), 0)).as(row.categoryCode()).contains(row);
            assertThat(store.versions(row.categoryCode())).as(row.categoryCode()).containsExactly(row);
        }
    }

    @Test
    void 起步值_每个大类编码在品类树里都有() {
        List<String> categories = admin.queryForList("SELECT category_code FROM md_category LIMIT 1000",
                String.class);

        assertThat(categories).containsAll(byCode(store.findAll()).keySet());
    }

    // ---------------------------------------------------------------- 读写

    @Test
    void 记下新生效的一版_现行表换成新的_版本表多一行_别的大类不动() {
        CategoryDisclosureGranularity v1 = new CategoryDisclosureGranularity("HOT_ROLLED_COIL",
                value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"), 1, T1, 9_620_000_000_001L);

        store.record(v1, T1);

        Map<String, CategoryDisclosureGranularity> current = byCode(store.findAll());
        assertThat(current).hasSize(9);
        assertThat(current.get("HOT_ROLLED_COIL")).isEqualTo(v1);
        assertThat(current.get("PIPE").versionNo()).isZero();
        assertThat(store.versions("HOT_ROLLED_COIL")).extracting(CategoryDisclosureGranularity::versionNo)
                .containsExactly(1, 0);
        assertThat(store.version("HOT_ROLLED_COIL", 1)).contains(v1);
        assertThat(store.version("HOT_ROLLED_COIL", 2)).isEmpty();
        assertThat(store.versions("PIPE")).hasSize(1);
        // 生效时间精确到毫秒，原样读回来
        assertThat(store.version("HOT_ROLLED_COIL", 1).orElseThrow().effectiveFrom()).isEqualTo(T1);
    }

    @Test
    void 不单独设整周期的一版_写进去是空_读回来还是不单独设() {
        CategoryDisclosureGranularity v1 = new CategoryDisclosureGranularity("PIPE",
                value("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"), 1, T1, 9_695_000_000_001L);
        CategoryDisclosureGranularity v2 = new CategoryDisclosureGranularity("PIPE",
                value("PROVINCE", "DAY", "MATERIAL", "NATIONAL", null), 2, T1.plusDays(1), 9_695_000_000_002L);

        store.record(v1, T1);
        store.record(v2, T1.plusDays(1));

        assertThat(byCode(store.findAll()).get("PIPE")).isEqualTo(v2);
        assertThat(store.versions("PIPE")).extracting(row -> row.granularity().wholePeriod())
                .containsExactly(null, DisclosureWholePeriod.QUARTER, null);
        assertThat(admin.queryForObject("SELECT whole_period FROM " + tables.current()
                + " WHERE category_code = 'PIPE'", String.class)).isNull();
        assertThat(admin.queryForObject("SELECT whole_period FROM " + tables.version()
                + " WHERE category_code = 'PIPE' AND version_no = 2", String.class)).isNull();
    }

    @Test
    void 版本表里以前写下的省和地级市_照样读得出来() {
        admin.update("INSERT INTO " + tables.version() + " (category_code, version_no, finest_region, finest_time,"
                + " spec_level, sub_product_region, whole_period, effective_from, change_id, created_at) VALUES"
                + " ('PIPE', 1, 'CITY', 'DAY', 'SPEC_BAND', 'PROVINCE', 'MONTH', ?, 9695000000003, ?),"
                + " ('PIPE', 2, 'CITY', 'DAY', 'SPEC_BAND', 'CITY', 'TEN_DAY', ?, 9695000000004, ?)",
                T1, T1, T1.plusDays(1), T1.plusDays(1));

        List<CategoryDisclosureGranularity> versions = store.versions("PIPE");

        assertThat(versions).extracting(row -> row.granularity().subProductRegion()).containsExactly(
                DisclosureSubProductRegion.CITY, DisclosureSubProductRegion.PROVINCE,
                DisclosureSubProductRegion.NATIONAL);
        assertThat(versions.get(0).granularity().wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
    }

    @Test
    void 表里没有行的大类_第一版直接写进去() {
        CategoryDisclosureGranularity v1 = new CategoryDisclosureGranularity("T_M4_03_NEW",
                value("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "MONTH"), 1, T1, 9_620_000_000_002L);

        store.record(v1, T1);

        assertThat(byCode(store.findAll())).hasSize(10).containsEntry("T_M4_03_NEW", v1);
        assertThat(store.versions("T_M4_03_NEW")).containsExactly(v1);
        assertThat(store.version("T_M4_03_NEW", 0)).isEmpty();
    }

    @Test
    void 版本表只增不改_同一个版本写第二次撞主键_在事务里现行表也不变() {
        CategoryDisclosureGranularity v1 = new CategoryDisclosureGranularity("PIPE",
                value("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"), 1, T1, 9_620_000_000_003L);
        store.record(v1, T1);
        CategoryDisclosureGranularity again = new CategoryDisclosureGranularity("PIPE",
                value("PROVINCE", "MONTH", "PRODUCT", "NATIONAL", "YEAR"), 1, T1.plusDays(1), 9_620_000_000_004L);

        assertThatThrownBy(() -> ParamsItDb.transaction(app)
                .executeWithoutResult(status -> store.record(again, T1.plusDays(1))))
                .isInstanceOf(DuplicateKeyException.class);

        assertThat(store.version("PIPE", 1)).contains(v1);
        assertThat(byCode(store.findAll()).get("PIPE")).isEqualTo(v1);
    }

    @Test
    void 库里的取值不认识时_读的时候报错_不当成别的值() {
        admin.update("UPDATE " + tables.current() + " SET whole_period = 'DAY' WHERE category_code = 'PIPE'");
        assertThatThrownBy(store::findAll).isInstanceOf(IllegalArgumentException.class);

        admin.update("UPDATE " + tables.current() + " SET whole_period = NULL, sub_product_region = 'SALES_REGION'"
                + " WHERE category_code = 'PIPE'");
        assertThatThrownBy(store::findAll).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 表名只能是普通的表名() {
        assertThatThrownBy(() -> new JdbcDisclosureGranularityStore(app, "disclosure_granularity; DROP TABLE x",
                "disclosure_granularity_version")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JdbcDisclosureGranularityStore(app, "disclosure_granularity", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- 执行计划

    @Test
    void 执行计划_四条查询和两条写入都走主键_没有全表扫描() {
        for (int version = 1; version <= 40; version++) {
            store.record(new CategoryDisclosureGranularity("PIPE",
                    value("PROVINCE", version % 2 == 0 ? "DAY" : "WEEK", "SPEC_BAND", "NATIONAL",
                            version % 3 == 0 ? null : "MONTH"), version,
                    T1.plusDays(version), 9_620_000_001_000L + version), T1.plusDays(version));
        }
        admin.execute("ANALYZE TABLE " + tables.current());
        admin.execute("ANALYZE TABLE " + tables.version());
        ExplainGuard guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));

        check(guard.analyze(store.findAllSql()), "现行表整张读（9 行）", 20);
        check(guard.analyze(store.versionsSql(), "PIPE"), "一个大类的全部版本（41 行）", 50);
        check(guard.analyze(store.versionSql(), "PIPE", 0), "一个大类的一个版本", 1);
        check(guard.explain(store.insertVersionSql(), "PIPE", 99, "CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH",
                T1, 1L, T1), "版本表加一行", 1);
        check(guard.explain(store.putCurrentSql(), "PIPE", "CITY", "DAY", "SPEC_BAND", "NATIONAL", null, 99, T1,
                1L, T1), "现行表换成新的一版", 1);
    }

    private static void check(ExplainGuard.Plan plan, String name, long budget) {
        String line = String.format("%s：扫描 %d 行（预算 %d），算子 %s", name, plan.scannedRows(), budget,
                plan.operators().stream().map(ExplainGuard.Operator::name).toList());
        REPORT.add(line);
        System.out.println("[披露粒度执行计划自检] " + line);
        plan.assertOk(budget);
        assertThat(plan.hasFullScan()).as(name).isFalse();
    }

    // ---------------------------------------------------------------- 正式的表和各应用的账号

    /**
     * 正式的表在共用测试环境里可能还没有执行 V280 至 V282（那要和带这两个任务代码的程序一起上，由线负责人定时点），
     * 所以这里不认定它是哪一种：两种都要读得出来，而且实际执行的都是“全国”，整周期在默认值旬下都是旬到年里的一档。
     */
    @Test
    void 正式的两张表_业务后台的账号读得到_每一行都认得而且合规_九个大类都在_迁移前后都读得出来() {
        JdbcDisclosureGranularityStore real = new JdbcDisclosureGranularityStore(app);

        Map<String, CategoryDisclosureGranularity> rows = byCode(real.findAll());

        assertThat(rows.keySet()).contains("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "MEDIUM_PLATE",
                "COLD_ROLLED_COATED", "PIPE", "SECTION_STEEL", "SPECIAL_STEEL", "STAINLESS_STEEL", "AUX_MATERIAL");
        for (CategoryDisclosureGranularity row : rows.values()) {
            assertThat(row.granularity().wholePeriodTooFine()).as(row.categoryCode()).isFalse();
            assertThat(real.version(row.categoryCode(), row.versionNo())).as(row.categoryCode()).isPresent();
            DisclosureGranularity executed = row.granularity().cappedBy(row.granularity().finestRegion(),
                    row.granularity().finestTime(), DisclosureWholePeriod.TEN_DAY);
            assertThat(executed.subProductRegion()).as(row.categoryCode())
                    .isEqualTo(DisclosureSubProductRegion.NATIONAL);
            assertThat(executed.wholePeriod()).as(row.categoryCode()).isNotNull();
        }
    }

    /**
     * 这一批没有给别的应用的账号加表级授权：业务后台（整库读写）读写得到，聚合服务（整库只读）读得到，
     * 开放网关、数据处理、上游、下游四个只有表级授权的账号读不到。以后哪个应用要读，由那个任务加授权并改这里。
     * 写的语句带 WHERE 1 = 0 并且在事务里回滚；读的语句点到列（不点到列的查询这个版本的 TiDB 不检查权限）。
     */
    @Test
    void 各应用的账号_业务后台能读能写_聚合只读_四个表级授权的账号读不到() {
        for (SdpApp app : SdpApp.values()) {
            boolean read = app == SdpApp.BIZ_API || app == SdpApp.AGGREGATOR;
            boolean write = app == SdpApp.BIZ_API;
            for (String table : List.of(JdbcDisclosureGranularityStore.DEFAULT_CURRENT,
                    JdbcDisclosureGranularityStore.DEFAULT_VERSION)) {
                expect(app, "读 " + table, "SELECT category_code, version_no FROM " + table + " LIMIT 1", read);
                expect(app, "改 " + table, "UPDATE " + table + " SET version_no = version_no WHERE 1 = 0", write);
                expect(app, "删 " + table, "DELETE FROM " + table + " WHERE 1 = 0", write);
            }
        }
    }

    private static void expect(SdpApp app, String what, String sql, boolean allowed) {
        JdbcTemplate jdbc = ParamsItDb.as(app);
        try {
            ParamsItDb.transaction(jdbc).executeWithoutResult(status -> {
                status.setRollbackOnly();
                jdbc.execute(sql);
            });
        } catch (DataAccessException e) {
            if (allowed) {
                fail(app.transactionalAccount() + " 应当能" + what + "，却被拒绝了：" + e.getMessage());
            }
            Throwable root = e.getMostSpecificCause();
            assertThat(root).as("%s %s", app.transactionalAccount(), what).isInstanceOf(SQLException.class);
            // 1142：这个账号对这张表没有这种操作的权限；1143：对语句里点到的列没有
            assertThat(((SQLException) root).getErrorCode()).as("%s %s：%s", app.transactionalAccount(), what,
                    root.getMessage()).isIn(1142, 1143);
            return;
        }
        assertThat(allowed).as("%s 不应当能%s", app.transactionalAccount(), what).isTrue();
    }
}
