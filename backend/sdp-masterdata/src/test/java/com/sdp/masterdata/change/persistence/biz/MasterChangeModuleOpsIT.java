package com.sdp.masterdata.change.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.masterdata.change.ChangeActor;
import com.sdp.masterdata.change.ChangeOp;
import com.sdp.masterdata.change.ChangeOpKind;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.change.DictVersion;
import com.sdp.masterdata.change.MasterChange;
import com.sdp.masterdata.change.MasterChangeActivator;
import com.sdp.masterdata.change.MasterChangeImpact;
import com.sdp.masterdata.change.MasterChangeService;
import com.sdp.masterdata.change.MasterChangeService.DraftCommand;
import com.sdp.masterdata.change.MasterChangeService.SubmitCommand;
import com.sdp.masterdata.change.MasterChangeStatus;
import com.sdp.masterdata.dimension.DimensionChange;
import com.sdp.masterdata.dimension.DimensionChangeContext;
import com.sdp.masterdata.dimension.DnEntry;
import com.sdp.masterdata.material.MaterialChangeContext;
import com.sdp.masterdata.mill.MillChange;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 变更单的二十八种操作，每一种都在真的数据库上落到它所属的模块上一遍：品类树、统计维度、材质、生产厂家与品牌的表
 * 照迁移脚本建成 it_mdc_ops_ 开头的临时表（初始数据和正式环境一样），四个模块用的是真的改动入口、真的 SQL，
 * 执行器是正式的 {@code ModuleChangeOpExecutor}。
 *
 * <p>每一种操作都走完整的一条路：建草稿，影响评估（试做），提交，另一人复核，到期生效。看四件事：
 * 试做（评估、提交、复核各一遍）以后二十六张表一行都没有变；生效以后变了的正好是这种操作该动的那几张表；
 * 模块的变更日志记着变更单号；字典版本号正好是这种操作涉及的那几种各加一版，留痕、待回补项跟着对。
 */
class MasterChangeModuleOpsIT {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 20);
    private static final ChangeActor DRAFTER = MasterChangeItDb.DRAFTER;
    private static final ChangeActor REVIEWER = MasterChangeItDb.REVIEWER;
    private static final String REASON = "集成测试T线：每一种操作都真的生效一遍";

    private static final long REBAR = 700101;
    private static final long WIRE_ROD = 700103;
    private static final long HOT_COIL = 700201;
    private static final long WELDED_PIPE = 700501;
    private static final long SQUARE_TUBE = 700504;
    private static final long I_BEAM = 700602;
    private static final long CARBON_STEEL = 700701;
    private static final long THICKNESS = 71021;
    private static final long PIPE_SPEC = 71031;
    private static final long OTHER_SPEC = 71051;
    private static final long Q235B = 720005;
    private static final long KTH330 = 720023;
    private static final long BRAND_DONGYUE = 730001;
    private static final long BRAND_JINJIANG = 730002;
    private static final long BRAND_HAICHUAN = 730004;
    private static final long MILL_DONGYUE = 731001;
    private static final long MILL_HAICHUAN = 731004;
    /** 有建筑钢材资格的一家企业（T 线的标识段）。 */
    private static final long MILL_ENTERPRISE = 9_605_201L;
    private static final String BASIS = "商标注册号 第 9605201 号";

    private static final String CATEGORY_LOG = "md_category_change_log";
    private static final String DIM_LOG = "md_dim_change_log";
    private static final String MATERIAL_LOG = "md_material_change_log";

    private static MasterChangeItDb db;
    private static final Map<ChangeOpKind, OpCase> CASES = new EnumMap<>(ChangeOpKind.class);

    /**
     * 一种操作怎么测。
     *
     * @param prepare 先准备好要被操作的对象（去掉别名先得有别名）；用模块的改动入口直接做，不走变更单
     * @param body    操作的内容；准备好以后才取（要用到刚建出来的标识）
     * @param tables  生效以后正好该变的表（正式的表名）
     * @param verify  生效以后数据对不对
     */
    private record OpCase(Runnable prepare, Supplier<Map<String, Object>> body, Set<String> tables, Runnable verify) {
    }

    @BeforeAll
    static void create() {
        db = new MasterChangeItDb("ops", true);
        db.create();
        registerCategoryCases();
        registerDimensionCases();
        registerMaterialCases();
        registerMillCases();
    }

    @AfterAll
    static void drop() {
        if (db != null) {
            db.close();
        }
    }

    @BeforeEach
    void setUp() {
        db.reset();
        db.today(TODAY);
        MasterChangeItDb.login(DRAFTER);
    }

    @AfterEach
    void logout() {
        MasterChangeItDb.logout();
    }

    // ---------------------------------------------------------------- 二十八种操作各是什么

    private static void register(ChangeOpKind kind, Runnable prepare, Supplier<Map<String, Object>> body,
            Set<String> tables, Runnable verify) {
        assertThat(CASES.put(kind, new OpCase(prepare, body, tables, verify))).as(kind + " 只登记一次").isNull();
    }

    private static void register(ChangeOpKind kind, Map<String, Object> body, Set<String> tables, Runnable verify) {
        register(kind, () -> {
        }, () -> body, tables, verify);
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private static void registerCategoryCases() {
        register(ChangeOpKind.CATEGORY_CREATE,
                body("code", "IT_T05_ROPE", "name", "集成测试T线钢丝绳", "steel", false, "measureType", "QUANTITY",
                        "accepted", true, "targetDepth", 3),
                Set.of("md_category", "md_product", "md_product_config", CATEGORY_LOG), () -> {
                    long categoryId = number("SELECT category_id FROM " + t("md_category")
                            + " WHERE category_code = 'IT_T05_ROPE' AND name = '集成测试T线钢丝绳' AND steel = 0"
                            + " AND measure_type = 'QUANTITY' AND accepted = 1 AND target_depth = 3"
                            + " AND status = 'ENABLED'");
                    assertThat(number("SELECT COUNT(*) FROM " + t("md_product")
                            + " WHERE category_id = ? AND long_tail = 1", categoryId)).as("新大类的“其他品名”归口").isEqualTo(1);
                });
        register(ChangeOpKind.CATEGORY_UPDATE,
                body("categoryId", 7002, "name", "热轧板卷带", "targetDepth", 5, "sortNo", 25),
                Set.of("md_category", CATEGORY_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_category") + " WHERE category_id = 7002"
                        + " AND name = '热轧板卷带' AND target_depth = 5 AND sort_no = 25")).isEqualTo(1));
        register(ChangeOpKind.CATEGORY_ACCEPTANCE,
                body("acceptedByCode", body("AUX_MATERIAL", false, "STAINLESS_STEEL", false, "PIPE", true)),
                Set.of("md_category", CATEGORY_LOG),
                () -> assertThat(texts("SELECT category_code FROM " + t("md_category")
                        + " WHERE accepted = 0 ORDER BY category_code")).containsExactly("AUX_MATERIAL",
                                "STAINLESS_STEEL"));
        register(ChangeOpKind.PRODUCT_CREATE,
                body("categoryCode", "CONSTRUCTION_STEEL", "name", "集成测试T线精轧螺纹钢", "referenceProductId", REBAR),
                Set.of("md_product", "md_product_config", CATEGORY_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_product") + " WHERE name = '集成测试T线精轧螺纹钢'"
                        + " AND category_id = 7001 AND long_tail = 0 AND status = 'ENABLED' AND template_id = "
                        + "(SELECT template_id FROM " + t("md_product") + " WHERE product_id = " + REBAR + ")"))
                                .as("新品名的模板照参照品名的").isEqualTo(1));
        register(ChangeOpKind.PRODUCT_UPDATE, body("productId", REBAR, "name", "集成测试T线螺纹钢筋"),
                Set.of("md_product", CATEGORY_LOG),
                () -> assertThat(text("SELECT name FROM " + t("md_product") + " WHERE product_id = ?", REBAR))
                        .isEqualTo("集成测试T线螺纹钢筋"));
        register(ChangeOpKind.PRODUCT_MOVE, body("productId", WIRE_ROD, "targetCategoryCode", "HOT_ROLLED_COIL"),
                Set.of("md_product", CATEGORY_LOG),
                () -> assertThat(number("SELECT category_id FROM " + t("md_product") + " WHERE product_id = ?",
                        WIRE_ROD)).isEqualTo(7002));
        register(ChangeOpKind.COMPAT_SAVE,
                body("productId", REBAR, "rules", List.of(
                        body("materialCode", "HRB400E", "verdict", "LEGAL", "specRange", "Φ6 至 Φ50", "handling", "NONE"),
                        body("materialCode", "Q235B", "verdict", "ILLEGAL", "handling", "FAIL_ROW"))),
                Set.of("md_product_compat", "md_product", CATEGORY_LOG),
                () -> assertThat(texts("SELECT CONCAT(material_code, ':', verdict, ':', handling) FROM "
                        + t("md_product_compat") + " WHERE product_id = ? ORDER BY material_code", REBAR))
                                .containsExactly("HRB400E:LEGAL:NONE", "Q235B:ILLEGAL:FAIL_ROW"));
    }

    private static void registerDimensionCases() {
        Long[] made = new Long[1];
        register(ChangeOpKind.STD_VALUE_ADD,
                body("productId", SQUARE_TUBE, "dimId", PIPE_SPEC, "value", "120×80", "pendingText", "120x80",
                        "enterpriseCount", 6),
                Set.of("md_dim_std_value", DIM_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_dim_std_value") + " WHERE product_id = ?"
                        + " AND dim_id = ? AND code = '80*120' AND status = 'ENABLED'", SQUARE_TUBE, PIPE_SPEC))
                                .as("方矩管的规格小边在前").isEqualTo(1));
        register(ChangeOpKind.CANDIDATE_DROP,
                () -> made[0] = fixture(new DimensionChange.RegisterCandidate(HOT_COIL, THICKNESS, "8.5")),
                () -> body("valueId", made[0]), Set.of("md_dim_std_value", DIM_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_dim_std_value") + " WHERE value_id = ?",
                        made[0])).as("候选取值从表里去掉了").isZero());
        register(ChangeOpKind.STD_VALUE_STATUS,
                () -> {
                }, () -> body("valueId", valueId(HOT_COIL, THICKNESS, "2.75"), "enabled", false),
                Set.of("md_dim_std_value", DIM_LOG),
                () -> assertThat(text("SELECT status FROM " + t("md_dim_std_value") + " WHERE value_id = ?",
                        valueId(HOT_COIL, THICKNESS, "2.75"))).isEqualTo("DISABLED"));
        register(ChangeOpKind.ALIAS_ADD,
                () -> {
                }, () -> body("valueId", valueId(WELDED_PIPE, PIPE_SPEC, "DN50"), "aliasText", "集成测试T线五十管",
                        "enterpriseId", 9_605_101L, "fromPending", true),
                Set.of("md_dim_std_alias", DIM_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_dim_std_alias") + " WHERE value_id = ?"
                        + " AND alias_text = '集成测试T线五十管' AND enterprise_id = 9605101",
                        valueId(WELDED_PIPE, PIPE_SPEC, "DN50"))).isEqualTo(1));
        register(ChangeOpKind.ALIAS_REMOVE,
                () -> made[0] = fixture(new DimensionChange.AddAlias(valueId(WELDED_PIPE, PIPE_SPEC, "DN50"),
                        "集成测试T线要去掉的别名", 0, false)),
                () -> body("aliasId", made[0]), Set.of("md_dim_std_alias", DIM_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_dim_std_alias"))).isZero());
        register(ChangeOpKind.DN_ENTRY_ADD, body("dnCode", "DN50", "kind", "od", "text", "61", "fromPending", true),
                Set.of("md_dim_dn_map", DIM_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_dim_dn_map")
                        + " WHERE dn_code = 'DN50' AND entry_kind = 'OD' AND num_value = 61")).isEqualTo(1));
        register(ChangeOpKind.DN_ENTRY_REMOVE,
                () -> made[0] = fixture(new DimensionChange.AddDnEntry("DN50", DnEntry.Kind.INCH, "集成测试T线二寸管",
                        false)),
                () -> body("mapId", made[0]), Set.of("md_dim_dn_map", DIM_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_dim_dn_map") + " WHERE map_id = ?", made[0]))
                        .isZero());
        register(ChangeOpKind.MERGE_GROUP_SAVE,
                body("family", "SQUARE_TUBE", "members", List.of("150×100", "100*100")),
                Set.of("md_dim_merge_group", DIM_LOG),
                () -> assertThat(number("SELECT COUNT(DISTINCT group_id) FROM " + t("md_dim_merge_group")
                        + " WHERE spec_norm = 'SQUARE_TUBE' AND spec_code IN ('100*150', '100*100')"))
                                .as("两个规格进了同一个新的合并组").isEqualTo(1));
        register(ChangeOpKind.MERGE_GROUP_DISSOLVE, body("family", "SQUARE_TUBE", "groupId", 7600003),
                Set.of("md_dim_merge_group", DIM_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_dim_merge_group") + " WHERE group_id = 7600003"))
                        .isZero());
        register(ChangeOpKind.BAND_PUBLISH,
                body("productId", CARBON_STEEL, "dimId", OTHER_SPEC, "kind", "CUT", "bands", List.of(
                        body("name", "Φ60 以下"), body("name", "Φ60–150", "lower", "60"),
                        body("name", "Φ150 以上", "lower", "150"))),
                Set.of("md_dim_band_scheme", "md_dim_band", DIM_LOG), () -> {
                    long schemeId = number("SELECT scheme_id FROM " + t("md_dim_band_scheme") + " WHERE product_id = ?"
                            + " AND dim_id = ? AND version_no = 2 AND band_kind = 'CUT' AND status = 'ACTIVE'"
                            + " AND effective_date = ?", CARBON_STEEL, OTHER_SPEC, TODAY.plusDays(1));
                    assertThat(number("SELECT COUNT(*) FROM " + t("md_dim_band") + " WHERE scheme_id = ?", schemeId))
                            .as("新版本的段数；生效日期就是变更单的生效日期").isEqualTo(3);
                });
        register(ChangeOpKind.THEORY_WEIGHT_SAVE,
                body("productId", I_BEAM, "modelCode", "32a", "kgPerMeter", "52.717", "standard", "GB/T 706"),
                Set.of("md_dim_theory_weight", DIM_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_dim_theory_weight") + " WHERE product_id = ?"
                        + " AND model_code = '32a' AND kg_per_meter = 52.717 AND standard = 'GB/T 706'", I_BEAM))
                                .isEqualTo(1));
    }

    private static void registerMaterialCases() {
        register(ChangeOpKind.GRADE_CREATE,
                body("code", "ITT05-Q420B", "steelFamily", "低合金高强度结构钢", "standard", "GB/T 1591", "aliases",
                        List.of("集成测试T线四二零")),
                Set.of("md_material_grade", "md_material_alias", MATERIAL_LOG), () -> {
                    long gradeId = number("SELECT grade_id FROM " + t("md_material_grade")
                            + " WHERE grade_code = 'ITT05-Q420B' AND steel_family = '低合金高强度结构钢'"
                            + " AND status = 'ENABLED'");
                    assertThat(texts("SELECT CONCAT(kind, ':', alias) FROM " + t("md_material_alias")
                            + " WHERE grade_id = ? ORDER BY kind", gradeId)).containsExactly("ALIAS:集成测试T线四二零",
                                    "NAME:ITT05-Q420B");
                });
        register(ChangeOpKind.GRADE_UPDATE,
                body("gradeId", KTH330, "steelFamily", "可锻铸铁", "standard", "GB/T 9440", "gbGrade", "KTH330-08",
                        "jisGrade", "FCMB 31-08", "status", "ENABLED"),
                Set.of("md_material_grade", MATERIAL_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_material_grade") + " WHERE grade_id = ?"
                        + " AND steel_family = '可锻铸铁' AND standard = 'GB/T 9440' AND jis_grade = 'FCMB 31-08'",
                        KTH330)).isEqualTo(1));
        register(ChangeOpKind.GRADE_ALIASES,
                body("gradeId", Q235B, "aliases", List.of("Q235", "普碳", "集成测试T线二三五")),
                Set.of("md_material_alias", "md_material_grade", MATERIAL_LOG),
                () -> assertThat(texts("SELECT alias FROM " + t("md_material_alias")
                        + " WHERE grade_id = ? AND kind = 'ALIAS' ORDER BY alias", Q235B))
                                .containsExactlyInAnyOrder("Q235", "普碳", "集成测试T线二三五"));
    }

    private static void registerMillCases() {
        register(ChangeOpKind.MILL_CREATE, body("name", "集成测试T线北辰钢铁", "groupName", "北辰集团"),
                Set.of("md_mill", MATERIAL_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_mill")
                        + " WHERE name = '集成测试T线北辰钢铁' AND group_name = '北辰集团'")).isEqualTo(1));
        register(ChangeOpKind.MILL_UPDATE,
                body("millId", MILL_DONGYUE, "name", "集成测试T线东岳钢铁股份", "groupName", "东岳集团"),
                Set.of("md_mill", MATERIAL_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_mill") + " WHERE mill_id = ?"
                        + " AND name = '集成测试T线东岳钢铁股份' AND group_name = '东岳集团'", MILL_DONGYUE)).isEqualTo(1));
        register(ChangeOpKind.BRAND_CREATE,
                body("millId", MILL_HAICHUAN, "name", "集成测试T线海川精工", "categoryCodes",
                        List.of("SPECIAL_STEEL", "PIPE"), "aliases", List.of("集成测试T线精工"), "linkNote", "该厂家尚未入驻"),
                Set.of("md_brand", "md_brand_category", "md_brand_alias", MATERIAL_LOG), () -> {
                    long brandId = number("SELECT brand_id FROM " + t("md_brand") + " WHERE mill_id = ?"
                            + " AND name = '集成测试T线海川精工' AND status = 'ENABLED' AND owner_enterprise_id IS NULL",
                            MILL_HAICHUAN);
                    assertThat(texts("SELECT category_code FROM " + t("md_brand_category") + " WHERE brand_id = ?",
                            brandId)).containsExactlyInAnyOrder("SPECIAL_STEEL", "PIPE");
                    assertThat(number("SELECT COUNT(*) FROM " + t("md_brand_alias") + " WHERE brand_id = ?", brandId))
                            .as("两个大类各有标准名和一个别名").isEqualTo(4);
                });
        register(ChangeOpKind.BRAND_MATCHING,
                body("brandId", BRAND_HAICHUAN, "categoryCodes", List.of("SPECIAL_STEEL", "PIPE"), "aliases",
                        List.of("海川特钢", "集成测试T线HC")),
                Set.of("md_brand", "md_brand_category", "md_brand_alias", MATERIAL_LOG), () -> {
                    assertThat(texts("SELECT category_code FROM " + t("md_brand_category") + " WHERE brand_id = ?",
                            BRAND_HAICHUAN)).containsExactlyInAnyOrder("SPECIAL_STEEL", "PIPE");
                    assertThat(number("SELECT COUNT(*) FROM " + t("md_brand_alias") + " WHERE brand_id = ?"
                            + " AND alias = '集成测试T线HC'", BRAND_HAICHUAN)).isEqualTo(2);
                });
        register(ChangeOpKind.BRAND_UPDATE,
                body("brandId", BRAND_JINJIANG, "status", "DISABLED", "linkNote", "集成测试T线：先停用"),
                Set.of("md_brand", MATERIAL_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_brand") + " WHERE brand_id = ?"
                        + " AND status = 'DISABLED' AND link_note = '集成测试T线：先停用'", BRAND_JINJIANG)).isEqualTo(1));
        register(ChangeOpKind.BRAND_LINK,
                () -> db.modules.qualifications.put(MILL_ENTERPRISE, List.of("CONSTRUCTION_STEEL")),
                () -> body("brandId", BRAND_DONGYUE, "ownerEnterpriseId", MILL_ENTERPRISE, "ownerBasis", BASIS),
                Set.of("md_brand", MATERIAL_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_brand") + " WHERE brand_id = ?"
                        + " AND owner_enterprise_id = ? AND owner_basis = ? AND link_note IS NULL", BRAND_DONGYUE,
                        MILL_ENTERPRISE, BASIS)).isEqualTo(1));
        register(ChangeOpKind.BRAND_UNLINK, () -> {
            db.modules.qualifications.put(MILL_ENTERPRISE, List.of("CONSTRUCTION_STEEL"));
            db.modules.fixtures.mill().apply(new MillChange.LinkBrand(BRAND_DONGYUE, MILL_ENTERPRISE, BASIS),
                    new MaterialChangeContext("IT-T-M1-05-FIXTURE", DRAFTER.userId(), DRAFTER.name(), "准备数据", null));
        }, () -> body("brandId", BRAND_DONGYUE, "linkNote", "集成测试T线：解除关联"), Set.of("md_brand", MATERIAL_LOG),
                () -> assertThat(number("SELECT COUNT(*) FROM " + t("md_brand") + " WHERE brand_id = ?"
                        + " AND owner_enterprise_id IS NULL AND owner_basis IS NULL"
                        + " AND link_note = '集成测试T线：解除关联'", BRAND_DONGYUE)).isEqualTo(1));
    }

    // ---------------------------------------------------------------- 辅助

    /** 用统计维度的改动入口直接准备一个对象，返回它的标识。 */
    private static long fixture(DimensionChange change) {
        return db.modules.fixtures.dimension().apply(change, new DimensionChangeContext("IT-T-M1-05-FIXTURE",
                DRAFTER.userId(), DRAFTER.name(), "准备数据", null, null)).objectId();
    }

    private static String t(String table) {
        return db.modules.itName(table);
    }

    private static long number(String sql, Object... args) {
        Long value = db.biz.queryForObject(sql, Long.class, args);
        assertThat(value).as(sql).isNotNull();
        return value;
    }

    private static String text(String sql, Object... args) {
        return db.biz.queryForObject(sql, String.class, args);
    }

    private static List<String> texts(String sql, Object... args) {
        return db.biz.queryForList(sql, String.class, args);
    }

    private static long valueId(long productId, long dimId, String code) {
        return number("SELECT value_id FROM " + t("md_dim_std_value") + " WHERE product_id = ? AND dim_id = ?"
                + " AND code = ?", productId, dimId, code);
    }

    /** 两次的样子比起来，哪几张表变了。 */
    private static Set<String> changed(Map<String, List<String>> before, Map<String, List<String>> after) {
        Set<String> tables = new TreeSet<>();
        for (String table : before.keySet()) {
            if (!before.get(table).equals(after.get(table))) {
                tables.add(table);
            }
        }
        return tables;
    }

    private static String logTableOf(ChangeOpKind kind) {
        return switch (kind.object()) {
            case CATEGORY, PRODUCT, COMPAT -> CATEGORY_LOG;
            case MATERIAL, MILL, BRAND -> MATERIAL_LOG;
            default -> DIM_LOG;
        };
    }

    private static List<InMemoryAuditLogger.Row> masterDataAudits() {
        return db.audit.of(AuditAction.MASTER_DATA_CHANGE).stream()
                .filter(row -> row.outcome() != AuditOutcome.STARTED).toList();
    }

    // ---------------------------------------------------------------- 测试

    @Test
    void 二十八种操作每一种都登记了怎么测() {
        assertThat(ChangeOpKind.values()).hasSize(28);
        assertThat(CASES.keySet()).containsExactlyInAnyOrder(ChangeOpKind.values());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ChangeOpKind.class)
    void 每一种操作_试做不留改动_到期生效真的落到所属模块的表上(ChangeOpKind kind) {
        OpCase opCase = CASES.get(kind);
        opCase.prepare().run();
        Map<String, List<String>> before = db.modules.snapshot();
        db.audit.clear();
        db.events.clear();

        // 建草稿、影响评估：试做
        ChangeOp op = new ChangeOp(kind, opCase.body().get());
        MasterChange draft = db.service.create(
                new DraftCommand(null, "IT_T_M1_05 · " + kind.label(), null, List.of(op)), DRAFTER);
        long id = draft.changeId();
        MasterChange assessed = db.service.assess(id, DRAFTER);
        assertThat(assessed.status()).isEqualTo(MasterChangeStatus.ASSESSING);
        MasterChangeImpact impact = db.service.impactOf(assessed);
        assertThat(impact).isNotNull();
        assertThat(impact.rows()).as("影响评估里有这个操作改了什么").isNotEmpty();
        assertThat(changed(before, db.modules.snapshot())).as("试做以后二十六张表一行都没有变").isEmpty();
        assertThat(db.audit.rows()).as("试做不留痕").isEmpty();
        assertThat(db.events).as("试做不发事件").isEmpty();

        // 提交、另一人复核：各再试做一遍
        boolean permission = assessed.permissionChange();
        LocalDate effective = TODAY.plusDays(permission ? 30 : 1);
        MasterChange submitted = db.service.submit(id, new SubmitCommand(REASON, effective, false, permission),
                DRAFTER);
        assertThat(submitted.status()).isEqualTo(MasterChangeStatus.IN_REVIEW);
        MasterChangeItDb.login(REVIEWER);
        MasterChange approved = db.service.approve(id, "同意", REVIEWER);
        assertThat(approved.status()).isEqualTo(MasterChangeStatus.PENDING_EFFECTIVE);
        MasterChangeItDb.logout();
        assertThat(db.activator.activate(id)).as("没到生效日期不生效").isFalse();
        assertThat(changed(before, db.modules.snapshot())).as("提交、复核、没到期的生效任务都没有留下改动").isEmpty();
        assertThat(db.events).isEmpty();
        Map<DictType, DictVersion> versionsBefore = db.dictVersions.all();

        // 到期生效：定时任务的身份，没有登录的人
        db.today(effective);
        assertThat(db.activator.activate(id)).as("到期生效").isTrue();
        MasterChange effectiveChange = db.service.get(id);
        assertThat(effectiveChange.status()).isEqualTo(MasterChangeStatus.EFFECTIVE);
        assertThat(effectiveChange.applyError()).isNull();
        assertThat(effectiveChange.applyAttempts()).isZero();

        // 变了的正好是这种操作该动的那几张表，数据对
        assertThat(changed(before, db.modules.snapshot())).as("生效以后变了的表").isEqualTo(opCase.tables());
        opCase.verify().run();

        // 模块的变更日志记着变更单号和提交人
        String logTable = logTableOf(kind);
        List<Map<String, Object>> logs = db.biz.queryForList("SELECT * FROM " + t(logTable)
                + " WHERE change_ref = ?", draft.changeNo());
        assertThat(logs).as(logTable + " 里这张变更单的日志").isNotEmpty();
        assertThat(logs).allSatisfy(log -> {
            assertThat(((Number) log.get("operator_id")).longValue()).isEqualTo(DRAFTER.userId());
            assertThat(log.get("operator_name")).isEqualTo(DRAFTER.name());
        });

        // 字典版本号：涉及的那几种各加一版，带变更单号；别的不动
        Map<DictType, DictVersion> versionsAfter = db.dictVersions.all();
        for (DictType type : DictType.values()) {
            DictVersion was = versionsBefore.get(type);
            DictVersion now = versionsAfter.get(type);
            if (kind.dicts().contains(type)) {
                assertThat(now.seq()).as(type + " 的版本序号").isEqualTo(was.seq() + 1);
                assertThat(now.changeRef()).isEqualTo(draft.changeNo());
            } else {
                assertThat(now).as(type + " 没有涉及，版本不变").isEqualTo(was);
            }
        }

        // 留痕：模块自己的一条（定时任务的身份）加“主数据变更生效”一条，都成功
        List<InMemoryAuditLogger.Row> audits = masterDataAudits();
        List<InMemoryAuditLogger.Row> afterApproval = audits.subList(2, audits.size());
        assertThat(audits.subList(0, 2)).extracting(row -> row.event().summary())
                .as("提交、复核各一条").allMatch(summary -> summary.contains("主数据变更"));
        assertThat(afterApproval).as("生效时的留痕").hasSizeGreaterThanOrEqualTo(2)
                .allMatch(row -> row.outcome() == AuditOutcome.SUCCESS)
                .allMatch(row -> row.actor().type() == AuditActorType.SYSTEM);
        assertThat(afterApproval).filteredOn(row -> MasterChangeService.AUDIT_OBJECT.equals(row.event().objectType()))
                .singleElement().satisfies(row -> {
                    assertThat(row.event().summary()).startsWith("主数据变更生效");
                    assertThat(row.event().refNo()).isEqualTo(draft.changeNo());
                    assertThat(row.actor().name()).isEqualTo(MasterChangeActivator.TASK_NAME);
                });
        assertThat(afterApproval).filteredOn(row -> !MasterChangeService.AUDIT_OBJECT.equals(row.event().objectType()))
                .as("所属模块自己的留痕，带变更单号").isNotEmpty()
                .allMatch(row -> draft.changeNo().equals(row.event().refNo()));
        assertThat(db.events).as("生效以后模块的事件发出来了").isNotEmpty();

        // 待回补项：在归一回补范围内的，生效时补上了统计维度变更日志的标识
        List<Map<String, Object>> items = db.biz.queryForList("SELECT dim_log_id FROM "
                + db.itName("norm_backfill_item") + " WHERE change_id = ?", id);
        assertThat(items).as("待回补项的个数和影响评估里的一样").hasSize(impact.backfill().size());
        List<Long> logIds = new ArrayList<>();
        logs.forEach(log -> logIds.add(((Number) log.get("log_id")).longValue()));
        assertThat(items).allSatisfy(item -> assertThat(item.get("dim_log_id")).as("待回补项挂上了变更日志")
                .isNotNull().satisfies(logId -> assertThat(logIds).contains(((Number) logId).longValue())));
        if (!kind.dimension()) {
            assertThat(items).as("不是统计维度的操作没有待回补项").isEmpty();
        }
    }

    // ---------------------------------------------------------------- 字典接口与缓存（T-M1-06 加的，上面的都没有动）

    /** 变更单的操作会动到的七种字典；地区、枚举不在变更单的范围里。 */
    private static final List<DictType> T_M1_06_DICTS = List.of(DictType.CATEGORY, DictType.MATERIAL, DictType.MILL,
            DictType.DIMENSION_TEMPLATES, DictType.BANDS, DictType.UNITS, DictType.DIMENSION_VALUES);

    /** 字典读的表全部指到这个测试类的临时表上；地区的两张不在临时表里，这里也不去读。 */
    private static com.sdp.masterdata.dict.persistence.biz.JdbcDictSourceStore.Names dictNamesOfT_M1_06() {
        return new com.sdp.masterdata.dict.persistence.biz.JdbcDictSourceStore.Names(db.itName("md_dict_version"),
                "md_region_sync", t("md_category"), t("md_product"), t("md_dimension_template"),
                t("md_dimension_template_dim"), t("md_product_unit_conv"), t("md_dim_def"), t("md_dim_band_scheme"),
                t("md_dim_band"), t("md_dim_band_member"), t("md_dim_std_value"), t("md_dim_std_alias"),
                t("md_dim_dn_map"), t("md_dim_merge_group"), t("md_dim_theory_weight"), t("md_material_grade"),
                t("md_material_alias"), t("md_mill"), t("md_brand"), t("md_brand_category"), t("md_brand_alias"),
                "md_region");
    }

    /**
     * 二十八种操作每一种真的生效以后，从给 ERP 的字典这一头看（T-M1-06）：
     * 内容变了的字典，给 ERP 的版本号一定也变了——不然 ERP 带着旧版本号来查，会被告知“没有变化”，一直用着旧字典；
     * 生效的这个进程把模块发的领域事件交给 Spring 以后，缓存里马上就是新的内容和新的版本号，不用等信任期。
     * 缓存的信任期在这里配成一小时：没有失效通知，它是不会去核对版本号的。
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(ChangeOpKind.class)
    void T_M1_06_每一种操作生效以后_内容变了的字典版本号一定变_缓存听到事件就用上新内容(ChangeOpKind kind) {
        OpCase opCase = CASES.get(kind);
        opCase.prepare().run();
        com.sdp.masterdata.dict.DictAssembler assembler = new com.sdp.masterdata.dict.DictAssembler(
                new com.sdp.masterdata.dict.persistence.biz.JdbcDictSourceStore(db.biz, dictNamesOfT_M1_06()),
                db.bizTransaction);
        com.sdp.masterdata.dict.DictCache cache = new com.sdp.masterdata.dict.DictCache(assembler,
                com.sdp.masterdata.dict.DictSharedCache.NONE,
                new com.sdp.masterdata.dict.DictCache.Settings(java.time.Duration.ofHours(1),
                        java.time.Duration.ofSeconds(60), java.time.Duration.ofMinutes(1), 4_000_000,
                        java.time.Duration.ofSeconds(5), "it:dic:ops:"));
        Map<DictType, com.sdp.masterdata.dict.DictContent> before = new EnumMap<>(DictType.class);
        for (DictType type : T_M1_06_DICTS) {
            before.put(type, cache.get(type));
            assertThat(before.get(type).items()).as(type.code()).isNotEmpty();
        }
        db.events.clear();

        // 和上面那条测试一样走完整的一条路：建草稿、评估、提交、另一人复核、到期生效
        MasterChange draft = db.service.create(new DraftCommand(null, "IT_T_M1_06 · " + kind.label(), null,
                List.of(new ChangeOp(kind, opCase.body().get()))), DRAFTER);
        long id = draft.changeId();
        boolean permission = db.service.assess(id, DRAFTER).permissionChange();
        LocalDate effective = TODAY.plusDays(permission ? 30 : 1);
        db.service.submit(id, new SubmitCommand(REASON, effective, false, permission), DRAFTER);
        MasterChangeItDb.login(REVIEWER);
        db.service.approve(id, "同意", REVIEWER);
        MasterChangeItDb.logout();
        for (DictType type : T_M1_06_DICTS) {
            assertThat(assembler.load(type)).as("没有生效以前 " + type.code() + " 的内容和版本号都不变")
                    .isEqualTo(before.get(type));
        }
        db.today(effective);
        assertThat(db.activator.activate(id)).as("到期生效").isTrue();
        assertThat(db.events).as("生效以后模块的事件发出来了").isNotEmpty();

        for (DictType type : T_M1_06_DICTS) {
            assertThat(cache.get(type)).as("事件还没有送到：信任期里用的还是原来的 " + type.code())
                    .isSameAs(before.get(type));
        }
        try (org.springframework.context.annotation.AnnotationConfigApplicationContext context =
                new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.registerBean(com.sdp.masterdata.dict.DictCacheInvalidator.class,
                    () -> new com.sdp.masterdata.dict.DictCacheInvalidator(cache));
            context.refresh();
            db.events.forEach(context::publishEvent);
        }
        assertThat(cache.stats().invalidations()).as("每个事件都让九种字典重新核对")
                .isEqualTo((long) db.events.size() * DictType.values().length);

        Set<String> contentChanged = new TreeSet<>();
        Set<String> versionChanged = new TreeSet<>();
        for (DictType type : T_M1_06_DICTS) {
            com.sdp.masterdata.dict.DictContent was = before.get(type);
            com.sdp.masterdata.dict.DictContent now = cache.get(type);
            assertThat(now).as("缓存里的 " + type.code() + " 就是现在库里的").isEqualTo(assembler.load(type));
            if (!now.items().equals(was.items())) {
                contentChanged.add(type.code());
                assertThat(now.version()).as(kind + " 生效以后 " + type.code() + " 的内容变了，给 ERP 的版本号也要变")
                        .isNotEqualTo(was.version());
            }
            if (!now.version().equals(was.version())) {
                versionChanged.add(type.code());
            }
            if (kind.dicts().contains(type)) {
                assertThat(now.version()).as(kind + " 涉及 " + type.code() + "，给 ERP 的版本号变了")
                        .isNotEqualTo(was.version());
            }
        }
        System.out.println("T-M1-06 字典 | " + kind + " | 内容变了 " + contentChanged + " | 版本号变了 " + versionChanged);
    }
}
