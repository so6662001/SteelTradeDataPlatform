package com.sdp.app.biz.masterchange;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.masterchange.MasterChangeApiClient.Reply;
import com.sdp.app.biz.masterchange.MasterChangeApiTest.EventSink;
import com.sdp.app.biz.masterchange.MasterChangeApiTest.ShiftedClock;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.change.ChangeOpKind;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.change.DictVersion;
import com.sdp.masterdata.change.DictVersions;
import com.sdp.masterdata.change.MasterChangeActivator;
import com.sdp.masterdata.dimension.DimensionChange;
import com.sdp.masterdata.dimension.DimensionChangeContext;
import com.sdp.masterdata.dimension.DimensionChangeService;
import com.sdp.masterdata.mill.QualifiedCategoryLookup;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 变更单的二十八种操作在真的应用、正式的表上：页面接口收进来的操作内容、应用里装配的四个模块的改动入口、业务库里迁移建好的表。
 * （二十八种操作各自从草稿走到生效，在主数据模块的 {@code MasterChangeModuleOpsIT} 里用临时表逐种做过；这里看的是接到应用上以后。）
 *
 * <p>共用的测试环境里别的线也在读这些表，所以分两种做法：
 * <ul>
 *   <li>二十八种每一种都经页面接口做一次影响评估（试做）：四个模块真的 SQL 在正式表上执行，做完回滚；
 *       前后把二十六张主数据表和字典版本号的表逐行比，一行都不能变。</li>
 *   <li>真的生效只落在测试自己建的对象上：自己建的品名、它上面的标准取值和别名、自己建的牌号、自己建的生产厂家和品牌，
 *       名称都以“集成测试T线”（牌号以 ITT05-）开头，一共十九种。剩下九种只试做：大类的新增、修改、受理范围（九个大类
 *       各条线都在读），公称通径对照表和合并组的四种（全平台共用，不分品名），品牌关联和解除关联（要有有效厂家资格的企业，
 *       只有种子企业有，不往它们名下挂品牌）。</li>
 * </ul>
 * 每个用例前后把自己写的行都删掉、字典版本号退回原来的，并且逐行比过确实和开始时一样。生效日期填的是后天：
 * 别处在跑的业务后台（它们的定时任务按真的时间走）不会来动这几张单。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"sdp.masterdata.change.audience-source=memory",
                "sdp.masterdata.change.activation.enabled=false"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class, MasterChangeApiTest.TestBeans.class})
class MasterChangeModuleOpsApiTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String CHANGES = "/api/biz/admin/master-changes";

    private static final String TARGET = "IT_T_M1_05 二十八种操作";
    private static final String PREFIX = "集成测试T线";
    private static final String GRADE_PREFIX = "ITT05-";
    private static final String FIXTURE_REF = "IT_T_M1_05-FIXTURE";
    /** T 线测试用的标识段：9605000 至 9609999。 */
    private static final long OPERATOR_ID = 9_605_001L;
    private static final long ENTERPRISE_ID = 9_605_101L;
    /** 种子里有有效厂家资格的一家企业（建筑钢材、热轧板卷）：只在试做里用，不会真的把品牌挂到它名下。 */
    private static final long SEED_MILL_ENTERPRISE = 9_200_001L;
    /** 准备数据时登记在种子品名（热轧卷板的厚度）上的候选取值：种子里没有这个厚度，跑完就删。 */
    private static final String CANDIDATE = "96.05";

    private static final long REBAR = 700101;
    private static final long WIRE_ROD = 700103;
    private static final long HOT_COIL = 700201;
    private static final long WELDED_PIPE = 700501;
    private static final long SQUARE_TUBE = 700504;
    private static final long I_BEAM = 700602;
    private static final long CARBON_STEEL = 700701;
    private static final long CONSTRUCTION_SPEC = 71011;
    private static final long THICKNESS = 71021;
    private static final long PIPE_SPEC = 71031;
    private static final long OTHER_SPEC = 71051;

    /** 主数据的二十六张表和字典版本号的两张表：试做前后、清理前后逐行比的就是它们。 */
    private static final List<String> TABLES = List.of("md_category", "md_dimension_template",
            "md_dimension_template_dim", "md_product", "md_product_config", "md_product_unit_conv",
            "md_product_compat", "md_category_change_log", "md_dim_def", "md_dim_rollup", "md_dim_band_scheme",
            "md_dim_band", "md_dim_band_member", "md_dim_std_value", "md_dim_std_alias", "md_dim_dn_map",
            "md_dim_merge_group", "md_dim_theory_weight", "md_dim_change_log", "md_material_grade",
            "md_material_alias", "md_mill", "md_brand", "md_brand_category", "md_brand_alias",
            "md_material_change_log", "md_dict_version", "md_dict_version_log");

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate biz;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private MasterChangeActivator activator;

    @Autowired
    private DictVersions dictVersions;

    @Autowired
    private CategoryDirectory categories;

    @Autowired
    private DimensionChangeService dimensionChanges;

    @Autowired
    private QualifiedCategoryLookup qualifications;

    @Autowired
    private ShiftedClock clock;

    @Autowired
    private EventSink sink;

    private MasterChangeApiClient client;
    private String master;
    private String superAdmin;

    @BeforeEach
    void setUp() {
        client = new MasterChangeApiClient(port);
        cleanUp();
        audit.clear();
        sink.events.clear();
        master = client.login("op_master");
        superAdmin = client.login("op_super");
    }

    // ---------------------------------------------------------------- 清理

    /** 删掉这个测试写进正式表的东西：都按名称、编码、标识段、变更单号认，表都小，取出来在程序里挑。 */
    @AfterEach
    void cleanUp() {
        clock.shift.set(Duration.ZERO);
        Set<String> changeNos = new LinkedHashSet<>(List.of(FIXTURE_REF));
        for (Map<String, Object> change : biz.queryForList(
                "SELECT change_id, change_no, target FROM master_change WHERE change_id > 0")) {
            if (!String.valueOf(change.get("target")).startsWith(TARGET)) {
                continue;
            }
            Object changeId = change.get("change_id");
            changeNos.add(String.valueOf(change.get("change_no")));
            List<Long> batchIds = biz.queryForList("SELECT /*+ USE_INDEX(norm_backfill_item, uk_norm_backfill_item_op) */ "
                    + "batch_id FROM norm_backfill_item WHERE change_id = ?", Long.class, changeId);
            biz.update("DELETE FROM norm_backfill_item WHERE change_id = ?", changeId);
            for (Long batchId : new LinkedHashSet<>(batchIds)) {
                biz.update("DELETE FROM norm_backfill_batch WHERE batch_id = ? AND status = 'PENDING' AND NOT EXISTS "
                        + "(SELECT 1 FROM norm_backfill_item i WHERE i.batch_id = ?)", batchId, batchId);
            }
            biz.update("DELETE FROM master_change WHERE change_id = ?", changeId);
        }
        // 自己建的品名，连同它上面的取值、别名、分段、理论重量、合法组合
        for (Map<String, Object> product : biz.queryForList(
                "SELECT product_id, name FROM md_product WHERE product_id > 0")) {
            if (!String.valueOf(product.get("name")).startsWith(PREFIX)) {
                continue;
            }
            Object productId = product.get("product_id");
            biz.update("DELETE FROM md_dim_std_alias WHERE product_id = ?", productId);
            biz.update("DELETE FROM md_dim_std_value WHERE product_id = ?", productId);
            for (Long schemeId : biz.queryForList("SELECT scheme_id FROM md_dim_band_scheme WHERE product_id = ?",
                    Long.class, productId)) {
                biz.update("DELETE FROM md_dim_band_member WHERE scheme_id = ?", schemeId);
                biz.update("DELETE FROM md_dim_band WHERE scheme_id = ?", schemeId);
                biz.update("DELETE FROM md_dim_band_scheme WHERE scheme_id = ?", schemeId);
            }
            biz.update("DELETE FROM md_dim_theory_weight WHERE product_id = ?", productId);
            biz.update("DELETE FROM md_product_compat WHERE product_id = ?", productId);
            biz.update("DELETE FROM md_product_unit_conv WHERE product_id = ?", productId);
            biz.update("DELETE FROM md_product_config WHERE product_id = ?", productId);
            biz.update("DELETE FROM md_product WHERE product_id = ?", productId);
        }
        // 准备数据时放在种子品名上的别名和候选取值
        for (Map<String, Object> alias : biz.queryForList(
                "SELECT alias_id, alias_text FROM md_dim_std_alias WHERE alias_id > 0")) {
            if (String.valueOf(alias.get("alias_text")).startsWith(PREFIX)) {
                biz.update("DELETE FROM md_dim_std_alias WHERE alias_id = ?", alias.get("alias_id"));
            }
        }
        biz.update("DELETE FROM md_dim_std_value WHERE product_id = ? AND dim_id = ? AND status = 'CANDIDATE' "
                + "AND code = ?", HOT_COIL, THICKNESS, CANDIDATE);
        // 自己建的牌号
        for (Map<String, Object> grade : biz.queryForList(
                "SELECT grade_id, grade_code FROM md_material_grade WHERE grade_id > 0")) {
            if (String.valueOf(grade.get("grade_code")).startsWith(GRADE_PREFIX)) {
                biz.update("DELETE FROM md_material_alias WHERE grade_id = ?", grade.get("grade_id"));
                biz.update("DELETE FROM md_material_grade WHERE grade_id = ?", grade.get("grade_id"));
            }
        }
        // 自己建的生产厂家和它名下的品牌
        for (Map<String, Object> mill : biz.queryForList("SELECT mill_id, name FROM md_mill WHERE mill_id > 0")) {
            if (!String.valueOf(mill.get("name")).startsWith(PREFIX)) {
                continue;
            }
            for (Long brandId : biz.queryForList("SELECT brand_id FROM md_brand WHERE mill_id = ?", Long.class,
                    mill.get("mill_id"))) {
                biz.update("DELETE FROM md_brand_alias WHERE brand_id = ?", brandId);
                biz.update("DELETE FROM md_brand_category WHERE brand_id = ?", brandId);
                biz.update("DELETE FROM md_brand WHERE brand_id = ?", brandId);
            }
            biz.update("DELETE FROM md_mill WHERE mill_id = ?", mill.get("mill_id"));
        }
        // 三个模块的变更日志里这个测试的变更单留下的
        for (String table : List.of("md_category_change_log", "md_dim_change_log", "md_material_change_log")) {
            for (Map<String, Object> log : biz.queryForList(
                    "SELECT log_id, change_ref FROM " + table + " WHERE log_id > 0")) {
                if (changeNos.contains(String.valueOf(log.get("change_ref")))) {
                    biz.update("DELETE FROM " + table + " WHERE log_id = ?", log.get("log_id"));
                }
            }
        }
        // 字典版本号：这个测试加上去的版本记录删掉，现行的退回剩下的最新一条
        for (DictType type : DictType.values()) {
            List<Map<String, Object>> versions = biz.queryForList("SELECT version_seq, version_label, change_ref, "
                    + "changed_at FROM md_dict_version_log WHERE dict_type = ? AND version_seq > 0 "
                    + "ORDER BY dict_type DESC, version_seq DESC LIMIT 50", type.code());
            boolean removed = false;
            Map<String, Object> latest = null;
            for (Map<String, Object> version : versions) {
                if (changeNos.contains(String.valueOf(version.get("change_ref")))) {
                    biz.update("DELETE FROM md_dict_version_log WHERE dict_type = ? AND version_seq = ?", type.code(),
                            version.get("version_seq"));
                    removed = true;
                } else if (latest == null) {
                    latest = version;
                }
            }
            if (removed && latest != null) {
                biz.update("UPDATE md_dict_version SET version_seq = ?, version_label = ?, change_ref = ?, "
                        + "changed_at = ? WHERE dict_type = ?", latest.get("version_seq"), latest.get("version_label"),
                        latest.get("change_ref"), latest.get("changed_at"), type.code());
            }
        }
    }

    // ---------------------------------------------------------------- 小工具

    private static JsonNode ok(Reply reply) {
        assertThat(reply.code()).as(reply.body().toString()).isZero();
        assertThat(reply.status()).isEqualTo(200);
        return reply.data();
    }

    private String path(String changeId, String action) {
        return CHANGES + "/" + changeId + (action.isEmpty() ? "" : "/" + action);
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            Object value = pairs[i + 1];
            body.put((String) pairs[i], value instanceof Long id ? Long.toString(id) : value);
        }
        return body;
    }

    /** 一个操作，照契约的写法：种类小写，标识是文字。 */
    private static Map<String, Object> op(ChangeOpKind kind, Map<String, Object> body) {
        return body("kind", kind.name().toLowerCase(Locale.ROOT), "body", body);
    }

    private static String draftJson(String title, List<Map<String, Object>> ops) {
        try {
            return JSON.writeValueAsString(body("target", TARGET + " · " + title, "ops", ops));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private long number(String sql, Object... args) {
        Long value = biz.queryForObject(sql, Long.class, args);
        assertThat(value).as(sql).isNotNull();
        return value;
    }

    /** 这些表现在的样子：表名到各行的文字，行按文字排了序。两次的结果相等，就是一行都没有变。 */
    private Map<String, List<String>> snapshot() {
        Map<String, List<String>> tables = new TreeMap<>();
        for (String table : TABLES) {
            List<String> rows = new ArrayList<>();
            for (Map<String, Object> row : biz.queryForList("SELECT * FROM " + table)) {
                rows.add(row.toString());
            }
            rows.sort(null);
            tables.put(table, List.copyOf(rows));
        }
        return tables;
    }

    private static Set<String> changed(Map<String, List<String>> before, Map<String, List<String>> after) {
        Set<String> tables = new TreeSet<>();
        for (String table : before.keySet()) {
            if (!before.get(table).equals(after.get(table))) {
                tables.add(table);
            }
        }
        return tables;
    }

    private long logRows(String table, String changeNo) {
        return biz.queryForList("SELECT log_id, change_ref FROM " + table + " WHERE log_id > 0").stream()
                .filter(log -> changeNo.equals(log.get("change_ref"))).count();
    }

    /** 用应用里登记的统计维度改动入口直接准备一个对象（不走变更单），返回它的标识。 */
    private long fixture(DimensionChange change) {
        return AuditActors.callAs(AuditActor.system("IT_T_M1_05 准备数据"), () -> dimensionChanges.apply(change,
                new DimensionChangeContext(FIXTURE_REF, OPERATOR_ID, "集成测试T线", "IT_T_M1_05 准备数据，跑完就删", null,
                        null)).objectId());
    }

    private long valueId(long productId, long dimId, String code) {
        return number("SELECT value_id FROM md_dim_std_value WHERE product_id = ? AND dim_id = ? AND code = ?",
                productId, dimId, code);
    }

    // ---------------------------------------------------------------- 二十八种操作各试做一次

    private Map<String, Object> linkToSeedMill() {
        assertThat(qualifications.qualifiedCategoryCodes(SEED_MILL_ENTERPRISE))
                .as("种子企业 %s 应当有有效的厂家资格（deploy/seed/tidb 里的种子）", SEED_MILL_ENTERPRISE).isNotEmpty();
        return op(ChangeOpKind.BRAND_LINK, body("brandId", 730001L, "ownerEnterpriseId", SEED_MILL_ENTERPRISE,
                "ownerBasis", "商标注册号 第 9605201 号"));
    }

    /** 一种操作在正式表上试做用的内容。多数是一张单一个操作；解除关联前面要先有一个关联，放在同一张单里。 */
    private List<Map<String, Object>> trialOps(ChangeOpKind kind) {
        Map<String, Object> body = switch (kind) {
            case CATEGORY_CREATE -> body("code", "IT_T05_ROPE", "name", PREFIX + "钢丝绳", "steel", false,
                    "measureType", "quantity", "accepted", true, "targetDepth", 3);
            case CATEGORY_UPDATE -> body("categoryId", 7002L, "name", PREFIX + "热轧", "targetDepth", 5, "sortNo", 25);
            case CATEGORY_ACCEPTANCE -> body("acceptance", List.of(
                    body("categoryCode", "AUX_MATERIAL", "accepted", false),
                    body("categoryCode", "STAINLESS_STEEL", "accepted", false)));
            case PRODUCT_CREATE -> body("categoryCode", "CONSTRUCTION_STEEL", "name", PREFIX + "精轧螺纹钢",
                    "referenceProductId", REBAR);
            case PRODUCT_UPDATE -> body("productId", REBAR, "name", PREFIX + "螺纹钢筋");
            case PRODUCT_MOVE -> body("productId", WIRE_ROD, "targetCategoryCode", "HOT_ROLLED_COIL");
            case COMPAT_SAVE -> body("productId", REBAR, "rules", List.of(
                    body("materialCode", "HRB400E", "verdict", "legal", "specRange", "Φ6 至 Φ50", "handling", "none"),
                    body("materialCode", "Q235B", "verdict", "illegal", "handling", "fail_row")));
            case STD_VALUE_ADD -> body("productId", SQUARE_TUBE, "dimId", PIPE_SPEC, "value", "120×80",
                    "pendingText", "120x80", "enterpriseCount", 6);
            case CANDIDATE_DROP -> body("valueId",
                    fixture(new DimensionChange.RegisterCandidate(HOT_COIL, THICKNESS, CANDIDATE)));
            case STD_VALUE_STATUS -> body("valueId", valueId(HOT_COIL, THICKNESS, "2.75"), "enabled", false);
            case ALIAS_ADD -> body("valueId", valueId(WELDED_PIPE, PIPE_SPEC, "DN50"), "aliasText", PREFIX + "五十管",
                    "enterpriseId", ENTERPRISE_ID, "fromPending", true);
            case ALIAS_REMOVE -> body("aliasId", fixture(new DimensionChange.AddAlias(
                    valueId(WELDED_PIPE, PIPE_SPEC, "DN50"), PREFIX + "要去掉的别名", ENTERPRISE_ID, false)));
            case DN_ENTRY_ADD -> body("dnCode", "DN50", "kind", "od", "text", "61", "fromPending", true);
            case DN_ENTRY_REMOVE -> body("mapId", number("SELECT MIN(map_id) FROM md_dim_dn_map "
                    + "WHERE dn_code = 'DN50' AND entry_kind = 'OD'"));
            case MERGE_GROUP_SAVE -> body("family", "square_tube", "members", List.of("150×100", "100*100"));
            case MERGE_GROUP_DISSOLVE -> body("family", "square_tube", "groupId", 7600003L);
            case BAND_PUBLISH -> body("productId", CARBON_STEEL, "dimId", OTHER_SPEC, "kind", "cut", "bands", List.of(
                    body("name", "Φ60 以下"), body("name", "Φ60–150", "lower", 60),
                    body("name", "Φ150 以上", "lower", 150)));
            case THEORY_WEIGHT_SAVE -> body("productId", I_BEAM, "modelCode", "32a", "kgPerMeter", 52.717,
                    "standard", "GB/T 706");
            case GRADE_CREATE -> body("code", GRADE_PREFIX + "Q420B", "steelFamily", "低合金高强度结构钢", "aliases",
                    List.of(PREFIX + "四二零"));
            case GRADE_UPDATE -> body("gradeId", 720023L, "steelFamily", "可锻铸铁", "standard", "GB/T 9440",
                    "gbGrade", "KTH330-08", "status", "enabled");
            case GRADE_ALIASES -> body("gradeId", 720005L, "aliases", List.of("Q235", "普碳", PREFIX + "二三五"));
            case MILL_CREATE -> body("name", PREFIX + "北辰钢铁", "groupName", "北辰集团");
            case MILL_UPDATE -> body("millId", 731001L, "name", PREFIX + "东岳钢铁股份", "groupName", "东岳集团");
            case BRAND_CREATE -> body("millId", 731004L, "name", PREFIX + "海川精工", "categoryCodes",
                    List.of("SPECIAL_STEEL", "PIPE"), "aliases", List.of(PREFIX + "精工"), "linkNote", "该厂家尚未入驻");
            case BRAND_MATCHING -> body("brandId", 730004L, "categoryCodes", List.of("SPECIAL_STEEL", "PIPE"),
                    "aliases", List.of("海川特钢", PREFIX + "HC"));
            case BRAND_UPDATE -> body("brandId", 730002L, "status", "disabled", "linkNote", PREFIX + "：先停用");
            case BRAND_LINK -> null;
            case BRAND_UNLINK -> body("brandId", 730001L, "linkNote", PREFIX + "：解除关联");
        };
        if (kind == ChangeOpKind.BRAND_LINK) {
            return List.of(linkToSeedMill());
        }
        if (kind == ChangeOpKind.BRAND_UNLINK) {
            return List.of(linkToSeedMill(), op(kind, body));
        }
        return List.of(op(kind, body));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ChangeOpKind.class)
    void 每一种操作经页面接口在正式表上试做一次_做完回滚_主数据的表一行都没有变(ChangeOpKind kind) {
        Map<String, List<String>> initial = snapshot();
        List<Map<String, Object>> ops = trialOps(kind);
        Map<String, List<String>> before = snapshot();
        audit.clear();
        sink.events.clear();

        JsonNode draft = ok(client.post(CHANGES, master, draftJson("试做 " + kind.label(), ops)));
        String changeId = draft.get("changeId").asText();
        assertThat(draft.get("ops").size()).as("操作内容原样读得回来").isEqualTo(ops.size());
        assertThat(draft.get("ops").get(ops.size() - 1).get("kind").asText())
                .isEqualTo(kind.name().toLowerCase(Locale.ROOT));

        JsonNode assessed = ok(client.post(path(changeId, "assess"), master, "{}"));
        assertThat(assessed.get("status").asText()).isEqualTo("assessing");
        assertThat(assessed.get("impact").get("rows").size()).as("影响评估里有这个操作改了什么").isPositive();
        assertThat(changed(before, snapshot())).as("试做以后变了的表").isEmpty();
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).as("试做不留痕").isEmpty();
        assertThat(sink.events).as("试做不发事件").isEmpty();

        ok(client.post(path(changeId, "revise"), master, "{}"));
        ok(client.post(path(changeId, "discard"), master, "{}"));
        assertThat(client.get(path(changeId, ""), master).status()).isEqualTo(404);

        // 有两种操作（去掉候选取值、去掉别名）要先准备一个对象：准备的也删掉，和最开始逐行比
        cleanUp();
        assertThat(changed(initial, snapshot())).as("清理以后和开始时不一样的表").isEmpty();
    }

    // ---------------------------------------------------------------- 真的生效：只落在测试自己建的对象上

    /**
     * 一张变更单从草稿走到生效：建草稿、影响评估、提交、另一人复核、把钟拨到生效日期、到期生效。
     * 顺带看：没到期不生效；这些操作涉及的字典各加一版并带着变更单号、别的不动；生效的留痕和每个操作所属模块的留痕都成功。
     *
     * @return 变更单号
     */
    private String activate(String title, List<Map<String, Object>> ops, ChangeOpKind... kinds) {
        JsonNode draft = ok(client.post(CHANGES, master, draftJson(title, ops)));
        String changeId = draft.get("changeId").asText();
        String changeNo = draft.get("changeNo").asText();
        boolean permissionChange = draft.get("permissionChange").asBoolean();
        Map<DictType, DictVersion> versionsBefore = versions();

        // 大类变更要留出公示期、要勾“已核对影响”；别的填后天
        JsonNode impact = ok(client.post(path(changeId, "assess"), master, "{}")).get("impact");
        assertThat(impact.has("permission")).isEqualTo(permissionChange);
        int days = permissionChange ? impact.get("permission").get("noticeDays").asInt() + 1 : 2;
        LocalDate effectiveDate = LocalDate.now(ZONE).plusDays(days);
        ok(client.post(path(changeId, "submit"), master,
                "{\"reason\":\"IT_T_M1_05 集成测试，跑完就删\",\"effectiveDate\":\"" + effectiveDate + "\""
                        + (permissionChange ? ",\"impactAcked\":true" : "") + "}"));
        JsonNode approved = ok(client.post(path(changeId, "approve"), superAdmin, "{\"comment\":\"同意\"}"));
        assertThat(approved.get("status").asText()).isEqualTo("pending_effective");
        assertThat(activator.activate(Long.parseLong(changeId))).as("没到生效日期不生效").isFalse();
        assertThat(versions()).isEqualTo(versionsBefore);
        audit.clear();

        clock.shift.set(Duration.ofDays(days));
        boolean activated;
        try {
            activated = activator.activate(Long.parseLong(changeId));
        } finally {
            clock.shift.set(Duration.ZERO);
        }
        JsonNode effective = ok(client.get(path(changeId, ""), master));
        assertThat(activated).as("到期生效：%s", effective).isTrue();
        assertThat(effective.get("status").asText()).isEqualTo("effective");
        assertThat(effective.get("applyError").isNull()).isTrue();

        Set<DictType> dicts = EnumSet.noneOf(DictType.class);
        for (ChangeOpKind kind : kinds) {
            dicts.addAll(kind.dicts());
        }
        Map<DictType, DictVersion> versionsAfter = versions();
        for (DictType type : DictType.values()) {
            if (dicts.contains(type)) {
                assertThat(versionsAfter.get(type).seq()).as(type + " 的版本序号")
                        .isEqualTo(versionsBefore.get(type).seq() + 1);
                assertThat(versionsAfter.get(type).changeRef()).isEqualTo(changeNo);
            } else {
                assertThat(versionsAfter.get(type)).as(type + " 没有涉及，版本不变").isEqualTo(versionsBefore.get(type));
            }
        }

        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.MASTER_DATA_CHANGE).stream()
                .filter(row -> row.outcome() != AuditOutcome.STARTED).toList();
        assertThat(rows).as("生效一条，每个操作所属的模块各一条").hasSize(kinds.length + 1).allSatisfy(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
            assertThat(row.event().refNo()).isEqualTo(changeNo);
        });
        assertThat(rows).extracting(row -> row.event().objectType()).contains("MASTER_CHANGE");
        return changeNo;
    }

    private Map<DictType, DictVersion> versions() {
        Map<DictType, DictVersion> versions = new EnumMap<>(DictType.class);
        for (DictType type : DictType.values()) {
            versions.put(type, dictVersions.current(type));
        }
        return versions;
    }

    private long productId(String name) {
        return number("SELECT product_id FROM md_product WHERE product_id > 0 AND name = ?", name);
    }

    private Map<String, Object> createProduct(String categoryCode, String name, long referenceProductId) {
        return op(ChangeOpKind.PRODUCT_CREATE, body("categoryCode", categoryCode, "name", name, "referenceProductId",
                referenceProductId));
    }

    @Test
    void 品类树_在正式表上真的生效_新增品名_改品名_保存合法组合_给它发布分段_品名改归别的大类() {
        Map<String, List<String>> initial = snapshot();
        String name = PREFIX + "精轧螺纹钢";

        String created = activate("新增品名", List.of(createProduct("CONSTRUCTION_STEEL", name, REBAR)),
                ChangeOpKind.PRODUCT_CREATE);
        long productId = productId(name);
        assertThat(number("SELECT COUNT(*) FROM md_product WHERE product_id = ? AND category_id = 7001 "
                + "AND status = 'ENABLED' AND template_id = (SELECT template_id FROM md_product WHERE product_id = ?)",
                productId, REBAR)).as("挂在建筑钢材下面，规格模板照参照的螺纹钢").isEqualTo(1);
        assertThat(number("SELECT COUNT(*) FROM md_product_config WHERE product_id = ?", productId)).isEqualTo(1);
        assertThat(categories.product(productId)).as("品类树的查询入口马上看得到").isPresent();
        assertThat(logRows("md_category_change_log", created)).isEqualTo(1);
        assertThat(changed(initial, snapshot())).as("新增品名动到的表").containsExactly("md_category_change_log",
                "md_dict_version", "md_dict_version_log", "md_product", "md_product_config");

        // 一张单三个操作，两个模块：品类树的两个、统计维度的一个，同一个事务里生效
        String renamed = PREFIX + "精轧螺纹钢乙";
        String updated = activate("改品名、保存合法组合、发布分段", List.of(
                op(ChangeOpKind.PRODUCT_UPDATE, body("productId", productId, "name", renamed)),
                op(ChangeOpKind.COMPAT_SAVE, body("productId", productId, "rules", List.of(
                        body("materialCode", "HRB400E", "verdict", "legal", "handling", "none")))),
                op(ChangeOpKind.BAND_PUBLISH, body("productId", productId, "dimId", CONSTRUCTION_SPEC, "kind", "cut",
                        "bands", List.of(body("name", "Φ20 以下"), body("name", "Φ20 及以上", "lower", 20))))),
                ChangeOpKind.PRODUCT_UPDATE, ChangeOpKind.COMPAT_SAVE, ChangeOpKind.BAND_PUBLISH);
        assertThat(productId(renamed)).isEqualTo(productId);
        assertThat(number("SELECT COUNT(*) FROM md_product_compat WHERE product_id = ? AND material_code = 'HRB400E' "
                + "AND verdict = 'LEGAL'", productId)).isEqualTo(1);
        long schemeId = number("SELECT scheme_id FROM md_dim_band_scheme WHERE product_id = ? AND dim_id = ? "
                + "AND version_no = 1 AND band_kind = 'CUT' AND effective_date = ?", productId, CONSTRUCTION_SPEC,
                LocalDate.now(ZONE).plusDays(2));
        assertThat(number("SELECT COUNT(*) FROM md_dim_band WHERE scheme_id = ?", schemeId)).isEqualTo(2);
        assertThat(logRows("md_category_change_log", updated)).isEqualTo(2);
        assertThat(logRows("md_dim_change_log", updated)).isEqualTo(1);

        // 品名改归别的大类是大类变更：留出公示期、勾了已核对才提交得了，到期照样生效
        String moved = activate("品名改归别的大类", List.of(op(ChangeOpKind.PRODUCT_MOVE, body("productId", productId,
                "targetCategoryCode", "HOT_ROLLED_COIL"))), ChangeOpKind.PRODUCT_MOVE);
        assertThat(number("SELECT category_id FROM md_product WHERE product_id = ?", productId)).isEqualTo(7002);
        assertThat(number("SELECT COUNT(*) FROM master_change WHERE change_no = ? AND permission_change = 1 "
                + "AND notice_days > 0", moved)).as("按权限变更管理").isEqualTo(1);
        assertThat(logRows("md_category_change_log", moved)).isEqualTo(1);

        cleanUp();
        assertThat(changed(initial, snapshot())).as("清理以后和开始时不一样的表").isEmpty();
    }

    /** 一张变更单名下的待回补项有几个；生效以后每一个都要挂着统计维度变更日志的标识。 */
    private long backfillItems(String changeNo) {
        List<Map<String, Object>> items = biz.queryForList("SELECT item_id, change_no, dim_log_id FROM norm_backfill_item "
                + "WHERE item_id > 0").stream().filter(item -> changeNo.equals(item.get("change_no"))).toList();
        assertThat(items).as("待回补项都挂上了变更日志").allSatisfy(item -> assertThat(item.get("dim_log_id")).isNotNull());
        return items.size();
    }

    @Test
    void 统计维度_在正式表上真的生效_新增标准取值_理论重量_登记别名_去掉别名_停用取值_去掉候选取值() {
        Map<String, List<String>> initial = snapshot();
        String bar = PREFIX + "盘螺";
        String beam = PREFIX + "工字钢";
        String plate = PREFIX + "卷板";
        activate("准备三个测试用的品名", List.of(createProduct("CONSTRUCTION_STEEL", bar, REBAR),
                createProduct("SECTION_STEEL", beam, I_BEAM), createProduct("HOT_ROLLED_COIL", plate, HOT_COIL)),
                ChangeOpKind.PRODUCT_CREATE, ChangeOpKind.PRODUCT_CREATE, ChangeOpKind.PRODUCT_CREATE);
        long barId = productId(bar);
        long beamId = productId(beam);
        // 候选取值是上传时自动登记的，变更单里没有这种操作：用统计维度的改动入口直接在自己的品名上登记一个
        long candidateId = fixture(new DimensionChange.RegisterCandidate(productId(plate), THICKNESS, CANDIDATE));
        assertThat(number("SELECT COUNT(*) FROM md_dim_std_value WHERE value_id = ? AND status = 'CANDIDATE'",
                candidateId)).isEqualTo(1);
        Map<String, List<String>> prepared = snapshot();

        // 规格清单新增规格在归一回补范围内（PRD 08 第 1.7 节），理论重量不在
        String added = activate("新增标准取值、保存理论重量", List.of(
                op(ChangeOpKind.STD_VALUE_ADD, body("productId", barId, "dimId", CONSTRUCTION_SPEC, "value", "Φ96")),
                op(ChangeOpKind.THEORY_WEIGHT_SAVE, body("productId", beamId, "modelCode", "IT05a", "kgPerMeter",
                        9.605, "standard", PREFIX))),
                ChangeOpKind.STD_VALUE_ADD, ChangeOpKind.THEORY_WEIGHT_SAVE);
        long valueId = number("SELECT value_id FROM md_dim_std_value WHERE product_id = ? AND dim_id = ? "
                + "AND code = 'Φ96' AND status = 'ENABLED'", barId, CONSTRUCTION_SPEC);
        assertThat(number("SELECT COUNT(*) FROM md_dim_theory_weight WHERE product_id = ? AND model_code = 'IT05a' "
                + "AND kg_per_meter = 9.605", beamId)).isEqualTo(1);
        assertThat(logRows("md_dim_change_log", added)).isEqualTo(2);
        assertThat(backfillItems(added)).as("新增规格一个待回补项，理论重量没有").isEqualTo(1);
        assertThat(changed(prepared, snapshot())).as("新增标准取值、保存理论重量动到的表").containsExactly(
                "md_dict_version", "md_dict_version_log", "md_dim_change_log", "md_dim_std_value",
                "md_dim_theory_weight");

        String aliased = activate("登记别名", List.of(op(ChangeOpKind.ALIAS_ADD, body("valueId", valueId, "aliasText",
                PREFIX + "九六", "enterpriseId", ENTERPRISE_ID, "fromPending", true))), ChangeOpKind.ALIAS_ADD);
        long aliasId = number("SELECT alias_id FROM md_dim_std_alias WHERE value_id = ? AND enterprise_id = ? "
                + "AND alias_text = ?", valueId, ENTERPRISE_ID, PREFIX + "九六");
        assertThat(logRows("md_dim_change_log", aliased)).isEqualTo(1);
        assertThat(backfillItems(aliased)).as("规格清单上登记别名在归一回补范围内").isEqualTo(1);

        String removed = activate("去掉别名、停用取值、去掉候选取值", List.of(
                op(ChangeOpKind.ALIAS_REMOVE, body("aliasId", aliasId)),
                op(ChangeOpKind.STD_VALUE_STATUS, body("valueId", valueId, "enabled", false)),
                op(ChangeOpKind.CANDIDATE_DROP, body("valueId", candidateId))),
                ChangeOpKind.ALIAS_REMOVE, ChangeOpKind.STD_VALUE_STATUS, ChangeOpKind.CANDIDATE_DROP);
        assertThat(number("SELECT COUNT(*) FROM md_dim_std_alias WHERE value_id = ?", valueId)).isZero();
        assertThat(number("SELECT COUNT(*) FROM md_dim_std_value WHERE value_id = ? AND status = 'DISABLED'", valueId))
                .isEqualTo(1);
        assertThat(number("SELECT COUNT(*) FROM md_dim_std_value WHERE value_id = ?", candidateId))
                .as("候选取值从表里去掉了").isZero();
        assertThat(logRows("md_dim_change_log", removed)).isEqualTo(3);
        assertThat(backfillItems(removed)).as("这三种都不进归一回补批次").isZero();

        cleanUp();
        assertThat(changed(initial, snapshot())).as("清理以后和开始时不一样的表").isEmpty();
    }

    @Test
    void 材质_在正式表上真的生效_新增牌号_修改牌号_保存别名() {
        Map<String, List<String>> initial = snapshot();
        String code = GRADE_PREFIX + "Q420B";

        String created = activate("新增牌号", List.of(op(ChangeOpKind.GRADE_CREATE, body("code", code, "steelFamily",
                "低合金高强度结构钢", "aliases", List.of(PREFIX + "四二零")))), ChangeOpKind.GRADE_CREATE);
        long gradeId = number("SELECT grade_id FROM md_material_grade WHERE grade_id > 0 AND grade_code = ?", code);
        assertThat(number("SELECT COUNT(*) FROM md_material_alias WHERE grade_id = ?", gradeId))
                .as("标准牌号自己一条，别名一条").isEqualTo(2);
        assertThat(logRows("md_material_change_log", created)).isEqualTo(1);
        assertThat(changed(initial, snapshot())).as("新增牌号动到的表").containsExactly("md_dict_version",
                "md_dict_version_log", "md_material_alias", "md_material_change_log", "md_material_grade");

        String updated = activate("修改牌号、保存别名", List.of(
                op(ChangeOpKind.GRADE_UPDATE, body("gradeId", gradeId, "steelFamily", PREFIX + "钢种", "standard",
                        "GB/T 1591", "status", "enabled")),
                op(ChangeOpKind.GRADE_ALIASES, body("gradeId", gradeId, "aliases",
                        List.of(PREFIX + "四二零", PREFIX + "四二零乙")))),
                ChangeOpKind.GRADE_UPDATE, ChangeOpKind.GRADE_ALIASES);
        assertThat(number("SELECT COUNT(*) FROM md_material_grade WHERE grade_id = ? AND steel_family = ? "
                + "AND standard = 'GB/T 1591' AND status = 'ENABLED'", gradeId, PREFIX + "钢种")).isEqualTo(1);
        assertThat(number("SELECT COUNT(*) FROM md_material_alias WHERE grade_id = ? AND kind = 'ALIAS'", gradeId))
                .isEqualTo(2);
        assertThat(logRows("md_material_change_log", updated)).isEqualTo(2);

        cleanUp();
        assertThat(changed(initial, snapshot())).as("清理以后和开始时不一样的表").isEmpty();
    }

    @Test
    void 生产厂家与品牌_在正式表上真的生效_新增和修改生产厂家_新增品牌_保存适用大类和别名_停用品牌() {
        Map<String, List<String>> initial = snapshot();
        String mill = PREFIX + "北辰钢铁";

        String created = activate("新增生产厂家", List.of(op(ChangeOpKind.MILL_CREATE, body("name", mill, "groupName",
                PREFIX + "集团"))), ChangeOpKind.MILL_CREATE);
        long millId = number("SELECT mill_id FROM md_mill WHERE mill_id > 0 AND name = ?", mill);
        assertThat(logRows("md_material_change_log", created)).isEqualTo(1);
        assertThat(changed(initial, snapshot())).as("新增生产厂家动到的表").containsExactly("md_dict_version",
                "md_dict_version_log", "md_material_change_log", "md_mill");

        String brand = PREFIX + "北辰";
        String branded = activate("修改生产厂家、新增品牌", List.of(
                op(ChangeOpKind.MILL_UPDATE, body("millId", millId, "name", mill + "股份", "groupName", PREFIX + "集团")),
                op(ChangeOpKind.BRAND_CREATE, body("millId", millId, "name", brand, "categoryCodes",
                        List.of("SPECIAL_STEEL"), "aliases", List.of(PREFIX + "BC"), "linkNote", PREFIX + "：没有关联"))),
                ChangeOpKind.MILL_UPDATE, ChangeOpKind.BRAND_CREATE);
        assertThat(number("SELECT COUNT(*) FROM md_mill WHERE mill_id = ? AND name = ?", millId, mill + "股份"))
                .isEqualTo(1);
        long brandId = number("SELECT brand_id FROM md_brand WHERE mill_id = ? AND name = ? AND status = 'ENABLED' "
                + "AND owner_enterprise_id IS NULL", millId, brand);
        assertThat(logRows("md_material_change_log", branded)).isEqualTo(2);

        String matched = activate("保存适用的大类和别名、停用品牌", List.of(
                op(ChangeOpKind.BRAND_MATCHING, body("brandId", brandId, "categoryCodes",
                        List.of("SPECIAL_STEEL", "PIPE"), "aliases", List.of(PREFIX + "BC", PREFIX + "北辰牌"))),
                op(ChangeOpKind.BRAND_UPDATE, body("brandId", brandId, "status", "disabled", "linkNote",
                        PREFIX + "：先停用"))),
                ChangeOpKind.BRAND_MATCHING, ChangeOpKind.BRAND_UPDATE);
        assertThat(number("SELECT COUNT(*) FROM md_brand_category WHERE brand_id = ?", brandId)).isEqualTo(2);
        assertThat(number("SELECT COUNT(*) FROM md_brand_alias WHERE brand_id = ? AND kind = 'ALIAS'", brandId))
                .as("两个大类各两个别名").isEqualTo(4);
        assertThat(number("SELECT COUNT(*) FROM md_brand WHERE brand_id = ? AND status = 'DISABLED' AND link_note = ?",
                brandId, PREFIX + "：先停用")).isEqualTo(1);
        assertThat(logRows("md_material_change_log", matched)).isEqualTo(2);

        cleanUp();
        assertThat(changed(initial, snapshot())).as("清理以后和开始时不一样的表").isEmpty();
    }
}
