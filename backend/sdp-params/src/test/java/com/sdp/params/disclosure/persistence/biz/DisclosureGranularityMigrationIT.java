package com.sdp.params.disclosure.persistence.biz;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.disclosure.DisclosureTestKit.HOT_ROLLED_COIL;
import static com.sdp.params.disclosure.DisclosureTestKit.PIPE;
import static com.sdp.params.disclosure.DisclosureTestKit.STAINLESS_STEEL;
import static com.sdp.params.disclosure.DisclosureTestKit.json;
import static com.sdp.params.disclosure.DisclosureTestKit.value;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.disclosure.CachedDisclosureGranularityReader;
import com.sdp.params.disclosure.DisclosureGranularityChangeType;
import com.sdp.params.disclosure.DisclosureTestKit;
import com.sdp.params.persistence.biz.ParamsItDb;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * T-M4-24、T-M4-25 的三个迁移脚本（V280、V281、V282）在照老结构建的临时表上跑（it_dsc_7l_mig_ 开头）：
 * 先把表摆成这两个任务以前的样子（V180、V181 的结构，V182、V190 的起步值，再加几个生效过变更的大类），
 * 执行脚本，看改得对不对、不该动的动没动、再跑一遍变不变；然后用存取实现、读取入口和参数中心读写这些行，
 * 看程序认不认得迁移以前和迁移以后的数据。脚本原文从 deploy/migration/tidb/biz 读，只把表名换成临时表的。
 */
@SdpIntegrationTest
class DisclosureGranularityMigrationIT {

    private static final String CODE = DisclosureGranularityChangeType.CODE;
    private static final LocalDateTime T1 = LocalDateTime.of(2026, 11, 20, 9, 0, 0, 123_000_000);
    private static final List<String> NINE = List.of("AUX_MATERIAL", "COLD_ROLLED_COATED", "CONSTRUCTION_STEEL",
            "HOT_ROLLED_COIL", "MEDIUM_PLATE", "PIPE", "SECTION_STEEL", "SPECIAL_STEEL", "STAINLESS_STEEL");

    private static DisclosureItDb.Tables tables;
    private static JdbcTemplate admin;
    private static JdbcTemplate app;

    private JdbcDisclosureGranularityStore store;

    @BeforeAll
    static void connect() {
        admin = ParamsItDb.admin();
        app = ParamsItDb.as(SdpApp.BIZ_API);
    }

    @AfterAll
    static void dropTables() {
        if (tables != null) {
            tables.drop();
        }
    }

    /** 每个用例都从老结构、老起步值开始。 */
    @BeforeEach
    void legacy() {
        tables = DisclosureItDb.createLegacy("7l_mig");
        tables.seedLegacy();
        store = tables.store(app);
    }

    private List<Map<String, Object>> currentRows() {
        return admin.queryForList("SELECT * FROM " + tables.current() + " ORDER BY category_code");
    }

    private List<Map<String, Object>> versionRows() {
        return admin.queryForList("SELECT * FROM " + tables.version() + " ORDER BY category_code, version_no");
    }

    private Map<String, Object> currentRow(String categoryCode) {
        return admin.queryForMap("SELECT * FROM " + tables.current() + " WHERE category_code = ?", categoryCode);
    }

    private Map<String, Object> versionRow(String categoryCode, int versionNo) {
        return admin.queryForMap("SELECT * FROM " + tables.version()
                + " WHERE category_code = ? AND version_no = ?", categoryCode, versionNo);
    }

    private Map<String, Object> column(String table, String column) {
        return admin.queryForMap("SELECT IS_NULLABLE, COLUMN_TYPE, COLUMN_COMMENT FROM information_schema.columns"
                + " WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?", table, column);
    }

    /** 老写法的一版直接写进两张表（那时候的程序就是这样写的）：现行表换掉，版本表加一行。 */
    private void legacyVersion(String categoryCode, int versionNo, String finestRegion, String finestTime,
            String specLevel, String subProductRegion, String wholePeriod, LocalDateTime effectiveFrom) {
        admin.update("INSERT INTO " + tables.version() + " (category_code, version_no, finest_region, finest_time,"
                + " spec_level, sub_product_region, whole_period, effective_from, change_id, created_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", categoryCode, versionNo, finestRegion, finestTime,
                specLevel, subProductRegion, wholePeriod, effectiveFrom, 9_695_100_000_000L + versionNo,
                effectiveFrom);
        admin.update("UPDATE " + tables.current() + " SET finest_region = ?, finest_time = ?, spec_level = ?,"
                + " sub_product_region = ?, whole_period = ?, version_no = ?, effective_from = ?, change_id = ?,"
                + " updated_at = ? WHERE category_code = ?", finestRegion, finestTime, specLevel, subProductRegion,
                wholePeriod, versionNo, effectiveFrom, 9_695_100_000_000L + versionNo, effectiveFrom, categoryCode);
    }

    private void migrate() {
        tables.applyColumnChanges();
        tables.applyNationalAndFollowDefault();
    }

    private static Map<String, DisclosureGranularity> effective(JdbcDisclosureGranularityStore store) {
        DisclosureGranularitySnapshot snapshot = new DisclosureGranularitySnapshot(store.findAll(),
                DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY, T1);
        Map<String, DisclosureGranularity> map = new LinkedHashMap<>();
        snapshot.all().forEach(row -> map.put(row.categoryCode(), snapshot.effective(row.categoryCode())));
        return map;
    }

    // ---------------------------------------------------------------- 迁移以前

    @Test
    void 迁移以前的样子_九个大类品名以下是省或地级市_整周期都是旬_整周期一列不可空() {
        assertThat(admin.queryForList("SELECT category_code FROM " + tables.current() + " ORDER BY category_code",
                String.class)).containsExactlyElementsOf(NINE);
        assertThat(admin.queryForList("SELECT DISTINCT sub_product_region FROM " + tables.current()
                + " ORDER BY sub_product_region", String.class)).containsExactly("CITY", "PROVINCE");
        assertThat(admin.queryForList("SELECT DISTINCT whole_period FROM " + tables.current(), String.class))
                .containsExactly("TEN_DAY");
        assertThat(column(tables.current(), "whole_period").get("IS_NULLABLE")).isEqualTo("NO");
        assertThat(column(tables.version(), "whole_period").get("IS_NULLABLE")).isEqualTo("NO");
    }

    @Test
    void 迁移以前的数据_现在的程序读得出来_实际执行的已经是全国和旬() {
        List<CategoryDisclosureGranularity> rows = store.findAll();

        assertThat(rows).hasSize(9);
        assertThat(rows).extracting(row -> row.granularity().subProductRegion())
                .containsOnly(DisclosureSubProductRegion.PROVINCE, DisclosureSubProductRegion.CITY);
        effective(store).forEach((code, granularity) -> {
            assertThat(granularity.subProductRegion()).as(code).isEqualTo(DisclosureSubProductRegion.NATIONAL);
            assertThat(granularity.wholePeriod()).as(code).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        });
    }

    @Test
    void 迁移以前的表_写不进不单独设的一版_所以脚本要先于新程序的写入执行() {
        assertThatThrownBy(() -> store.record(new CategoryDisclosureGranularity("PIPE",
                value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null), 1, T1, 9_695_100_000_099L), T1))
                .isInstanceOf(DataAccessException.class);
        assertThat(currentRow("PIPE").get("version_no")).isEqualTo(0);
    }

    // ---------------------------------------------------------------- V280、V281：列的定义

    @Test
    void 改列的定义_整周期可空_地区仍然不可空_注释跟上_数据一行不变() {
        List<Map<String, Object>> currentBefore = currentRows();
        List<Map<String, Object>> versionBefore = versionRows();

        tables.applyColumnChanges();

        for (String table : List.of(tables.current(), tables.version())) {
            assertThat(column(table, "whole_period").get("IS_NULLABLE")).as(table).isEqualTo("YES");
            assertThat(column(table, "whole_period").get("COLUMN_TYPE")).as(table).isEqualTo("varchar(16)");
            assertThat((String) column(table, "whole_period").get("COLUMN_COMMENT")).as(table).contains("不单独设")
                    .contains("全平台默认值");
            assertThat(column(table, "sub_product_region").get("IS_NULLABLE")).as(table).isEqualTo("NO");
            assertThat(column(table, "sub_product_region").get("COLUMN_TYPE")).as(table).isEqualTo("varchar(16)");
            assertThat((String) column(table, "sub_product_region").get("COLUMN_COMMENT")).as(table)
                    .contains("NATIONAL 全国");
        }
        assertThat(currentRows()).isEqualTo(currentBefore);
        assertThat(versionRows()).isEqualTo(versionBefore);
        // 主键没有变
        assertThat(admin.queryForList("SELECT column_name FROM information_schema.statistics WHERE table_schema ="
                + " DATABASE() AND table_name = ? AND index_name = 'PRIMARY' ORDER BY seq_in_index", String.class,
                tables.version())).containsExactly("category_code", "version_no");
    }

    // ---------------------------------------------------------------- V282：数据

    @Test
    void 还停在起步值的大类_现行表和0版一起改成全国和不单独设_别的列不动() {
        Map<String, Object> hotBefore = currentRow("HOT_ROLLED_COIL");
        Map<String, Object> hotV0Before = versionRow("HOT_ROLLED_COIL", 0);

        migrate();

        for (String code : NINE) {
            Map<String, Object> current = currentRow(code);
            Map<String, Object> v0 = versionRow(code, 0);
            assertThat(current.get("sub_product_region")).as(code).isEqualTo("NATIONAL");
            assertThat(current.get("whole_period")).as(code).isNull();
            assertThat(v0.get("sub_product_region")).as(code).isEqualTo("NATIONAL");
            assertThat(v0.get("whole_period")).as(code).isNull();
            assertThat(current.get("version_no")).as(code).isEqualTo(0);
            assertThat(current.get("effective_from")).as(code).isNull();
            assertThat(current.get("change_id")).as(code).isNull();
        }
        Map<String, Object> hot = currentRow("HOT_ROLLED_COIL");
        for (String column : List.of("finest_region", "finest_time", "spec_level", "version_no")) {
            assertThat(hot.get(column)).as(column).isEqualTo(hotBefore.get(column));
        }
        Map<String, Object> hotV0 = versionRow("HOT_ROLLED_COIL", 0);
        for (String column : List.of("finest_region", "finest_time", "spec_level", "created_at")) {
            assertThat(hotV0.get(column)).as(column).isEqualTo(hotV0Before.get(column));
        }
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.current(), Integer.class)).isEqualTo(9);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.version(), Integer.class)).isEqualTo(9);
    }

    @Test
    void 生效过变更的大类_现行表改成全国_整周期等于旬的改成不单独设_不是旬的保持单独设_历史版本一行不动() {
        // 管材：1 版把整周期改成了季（品名以下到省）；热轧板卷：1 版、2 版，现行是地级市、旬；
        // 不锈钢：1 版整周期月，品名以下到省
        legacyVersion("PIPE", 1, "CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER", T1);
        legacyVersion("HOT_ROLLED_COIL", 1, "CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH", T1);
        legacyVersion("HOT_ROLLED_COIL", 2, "CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY", T1.plusDays(3));
        legacyVersion("STAINLESS_STEEL", 1, "PROVINCE", "TEN_DAY", "PRODUCT", "PROVINCE", "MONTH", T1);
        List<Map<String, Object>> historyBefore = admin.queryForList("SELECT * FROM " + tables.version()
                + " WHERE category_code IN ('PIPE', 'HOT_ROLLED_COIL', 'STAINLESS_STEEL')"
                + " ORDER BY category_code, version_no");
        assertThat(historyBefore).hasSize(7);

        migrate();

        assertThat(currentRow("PIPE")).containsEntry("sub_product_region", "NATIONAL")
                .containsEntry("whole_period", "QUARTER").containsEntry("version_no", 1);
        assertThat(currentRow("HOT_ROLLED_COIL")).containsEntry("sub_product_region", "NATIONAL")
                .containsEntry("whole_period", null).containsEntry("version_no", 2);
        assertThat(currentRow("STAINLESS_STEEL")).containsEntry("sub_product_region", "NATIONAL")
                .containsEntry("whole_period", "MONTH").containsEntry("version_no", 1);
        // 生效时间、变更标识不动
        assertThat(currentRow("PIPE").get("change_id")).isEqualTo(9_695_100_000_001L);
        assertThat(currentRow("HOT_ROLLED_COIL").get("change_id")).isEqualTo(9_695_100_000_002L);
        // 这三个大类在版本表里的各个版本（包括 0 版）原样留着：省、地级市、旬都还在
        assertThat(admin.queryForList("SELECT * FROM " + tables.version()
                + " WHERE category_code IN ('PIPE', 'HOT_ROLLED_COIL', 'STAINLESS_STEEL')"
                + " ORDER BY category_code, version_no")).isEqualTo(historyBefore);
        assertThat(versionRow("PIPE", 0)).containsEntry("sub_product_region", "PROVINCE")
                .containsEntry("whole_period", "TEN_DAY");
        assertThat(versionRow("HOT_ROLLED_COIL", 2)).containsEntry("sub_product_region", "CITY")
                .containsEntry("whole_period", "TEN_DAY");
        // 没有生效过变更的大类照常改
        assertThat(versionRow("SECTION_STEEL", 0)).containsEntry("sub_product_region", "NATIONAL")
                .containsEntry("whole_period", null);
    }

    @Test
    void 再执行一遍_一行都不变_连更新时间也不变() {
        legacyVersion("PIPE", 1, "CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER", T1);
        migrate();
        List<Map<String, Object>> currentAfter = currentRows();
        List<Map<String, Object>> versionAfter = versionRows();

        tables.applyNationalAndFollowDefault();
        tables.applyNationalAndFollowDefault();

        assertThat(currentRows()).isEqualTo(currentAfter);
        assertThat(versionRows()).isEqualTo(versionAfter);
    }

    @Test
    void 运营已经改成全国和月的大类_脚本不碰它() {
        tables.applyColumnChanges();
        legacyVersion("PIPE", 1, "CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH", T1);
        Map<String, Object> before = currentRow("PIPE");

        tables.applyNationalAndFollowDefault();

        assertThat(currentRow("PIPE")).isEqualTo(before);
    }

    @Test
    void 迁移不改变实际执行的结果_迁移前后每个大类实际执行的五项都一样() {
        legacyVersion("PIPE", 1, "CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER", T1);
        legacyVersion("HOT_ROLLED_COIL", 1, "PROVINCE", "WEEK", "MATERIAL", "PROVINCE", "TEN_DAY", T1);
        Map<String, DisclosureGranularity> before = effective(store);

        migrate();

        assertThat(effective(store)).isEqualTo(before);
        // 默认值不是旬的时候也一样：单独设成旬和不单独设，实际执行的都等于默认值
        for (DisclosureWholePeriod defaultValue : DisclosureWholePeriod.values()) {
            DisclosureGranularity legacy = value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "TEN_DAY");
            DisclosureGranularity migrated = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);
            assertThat(migrated.cappedBy(DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY, defaultValue))
                    .as(defaultValue.name())
                    .isEqualTo(legacy.cappedBy(DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY, defaultValue));
        }
    }

    // ---------------------------------------------------------------- 迁移以后程序认不认得

    @Test
    void 迁移以后_存取实现读得出来_历史里的省和地级市也读得出来_读取入口给的都是全国() {
        legacyVersion("HOT_ROLLED_COIL", 1, "CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH", T1);
        legacyVersion("HOT_ROLLED_COIL", 2, "CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY", T1.plusDays(3));
        migrate();

        Map<String, CategoryDisclosureGranularity> rows = new LinkedHashMap<>();
        store.findAll().forEach(row -> rows.put(row.categoryCode(), row));

        assertThat(rows).hasSize(9);
        assertThat(rows.get("PIPE").granularity()).isEqualTo(value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        assertThat(rows.get("STAINLESS_STEEL").granularity())
                .isEqualTo(value("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", null));
        assertThat(rows.get("HOT_ROLLED_COIL").granularity())
                .isEqualTo(value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        assertThat(rows.get("HOT_ROLLED_COIL").versionNo()).isEqualTo(2);
        assertThat(store.versions("HOT_ROLLED_COIL")).extracting(row -> row.granularity().subProductRegion())
                .containsExactly(DisclosureSubProductRegion.CITY, DisclosureSubProductRegion.PROVINCE,
                        DisclosureSubProductRegion.CITY);
        assertThat(store.version("PIPE", 0)).contains(rows.get("PIPE"));
        effective(store).forEach((code, granularity) -> assertThat(granularity.subProductRegion()).as(code)
                .isEqualTo(DisclosureSubProductRegion.NATIONAL));
    }

    @Test
    void 迁移以后_参数中心照常走_起步值是不单独设_生效过老写法的大类也能接着改() {
        // 管材在老程序下生效过一版（品名以下到省、季），参数中心里现行的内容是老写法
        legacyVersion("PIPE", 1, "CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER", T1);
        migrate();
        DisclosureTestKit d = new DisclosureTestKit(tables.params().changeStore(app),
                tables.params().effectiveStores(app), store, ParamsItDb.transaction(app), 9_695_200_000_000L);
        tables.params().truncate();
        String legacyContent = json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER");
        admin.update("INSERT INTO " + tables.params().rule() + " (param_type, object_key, version_no, param_value,"
                + " effective_from, change_id, updated_at) VALUES (?, 'PIPE', 1, ?, ?, 9695100000001, ?)", CODE,
                legacyContent, T1, T1);

        // 还停在起步值的大类：变更前的内容是迁移以后的 0 版
        assertThat(d.type.defaultValue(HOT_ROLLED_COIL)).contains(json("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        ChangeView hot = d.kit.as(AUDITOR, () -> d.kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"))));
        assertThat(hot.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(d.kit.as(SUPER, () -> d.kit.service.approve(hot.change().changeId(), "同意")).change().status())
                .isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(currentRow("HOT_ROLLED_COIL")).containsEntry("whole_period", "MONTH")
                .containsEntry("sub_product_region", "NATIONAL").containsEntry("version_no", 1);

        // 管材：变更前的内容是老写法，读得懂；改成全国、季的写法是一条新的收紧类变更，生效以后三处对齐
        ChangeView pipe = d.kit.as(AUDITOR, () -> d.kit.service.submit(
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"))));
        assertThat(pipe.change().beforeValue()).isEqualTo(legacyContent);
        assertThat(pipe.change().beforeLabel()).contains("品名以下：省、整季");
        assertThat(pipe.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        d.kit.as(SUPER, () -> d.kit.service.approve(pipe.change().changeId(), "同意"));
        assertThat(currentRow("PIPE")).containsEntry("whole_period", "QUARTER")
                .containsEntry("sub_product_region", "NATIONAL").containsEntry("version_no", 2);
        assertThat(versionRow("PIPE", 2)).containsEntry("sub_product_region", "NATIONAL");
        assertThat(versionRow("PIPE", 1)).containsEntry("sub_product_region", "PROVINCE");

        // 读取入口
        DisclosureGranularitySnapshot snapshot = new CachedDisclosureGranularityReader(store, d.paramReader,
                d.kit.paramClock, Duration.ZERO).snapshot();
        assertThat(snapshot.effective(PIPE)).isEqualTo(value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"));
        assertThat(snapshot.effective(HOT_ROLLED_COIL))
                .isEqualTo(value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        assertThat(snapshot.effective(STAINLESS_STEEL))
                .isEqualTo(value("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", "TEN_DAY"));
    }
}
