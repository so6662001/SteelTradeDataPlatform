package com.sdp.app.downstream.uploadrule;

import static com.sdp.app.downstream.uploadrule.UploadRuleApiClient.fieldNames;
import static com.sdp.app.downstream.uploadrule.UploadRuleApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.access.AccessTime;
import com.sdp.access.rule.UploadRuleScheduler;
import com.sdp.access.rule.UploadRuleService;
import com.sdp.access.rule.UploadRuleValueLookup;
import com.sdp.app.downstream.DownstreamApiApplication;
import com.sdp.app.downstream.uploadrule.UploadRuleApiClient.Reply;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;

/**
 * 下游经销端“上传条件规则”页的九个接口，在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、
 * 业务库里正式的表（迁移 V250 建的规则版本表）、这个应用自己的数据库账号（用的就是 T-M2-04 加的那一条表级授权）、
 * 主数据里真的大类、品牌、行政区划（种子数据）。审计是放在内存里的替身。
 *
 * <p>企业只能从登录态来，替身登录的账号又固定在两家种子企业上（dn_ 开头的在 9200011，dual_ 开头的在 9200021），
 * 所以这个测试写的规则版本、准入申请、入驻步骤是这两家企业的。这两家在这些表里本来没有行；
 * 每个测试开头和全部结束时把这两家在这些表里的行删干净，跑完不留数据，种子数据（企业、成员、主数据）不动。
 * 应用的账号对这些表没有删除的权限，删除和摆出“准入已经通过”的局面用测试环境的管理员账号。
 *
 * <p>应用里的时钟是真的；到生效时间自动生效的定时任务不在这个应用里跑（见最后一个测试），
 * 版本、状态机、到期生效的规则在 sdp-access 的 UploadRuleServiceIT 里用可以拨的时钟测。
 */
@SpringBootTest(classes = DownstreamApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DownstreamUploadRuleApiTest {

    private static final String RULES = "/api/downstream/upload-rules";
    private static final String DIMENSIONS = RULES + "/dimensions";
    private static final String DRAFT = RULES + "/draft";
    private static final String TRIAL = DRAFT + "/trial";
    private static final String SAVE = DRAFT + "/save";
    private static final String VERSIONS = RULES + "/versions";

    /** dn_ 开头的四个账号所在的企业。 */
    private static final long GENG = 9_200_011L;
    /** dual_ 开头的账号所在的企业。 */
    private static final long XIN = 9_200_021L;
    /** 这个测试写的准入申请的标识，在 7A 线的测试专用段里。 */
    private static final long GENG_APPLICATION = 9_655_000_011L;

    private static final String ADMIN = "dn_admin";
    private static final String DATA = "dn_data";
    private static final String INTEGRATOR = "dn_integrator";
    private static final String READONLY = "dn_readonly";
    private static final String OTHER_ENTERPRISE = "dual_admin";

    /** 种子主数据里的品牌“东岳”、标准值“无品牌”的品牌标识。 */
    private static final String BRAND_DONGYUE = "730001";
    private static final String NO_BRAND = "730000";

    private static final List<String> VERSION_FIELDS_DRAFT = List.of("versionId", "dataType", "status", "conditions",
            "text", "trialed", "editedByName", "editedByRole", "editedAt", "cancellable", "canRollback");

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private ParamReader params;

    @Autowired
    private ApplicationContext context;

    private JdbcTemplate admin;
    private UploadRuleApiClient client;

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
        client = new UploadRuleApiClient(port);
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
    }

    @AfterAll
    void deleteRows() {
        admin.update("DELETE FROM upload_rule_version WHERE enterprise_id IN (?, ?)", GENG, XIN);
        admin.update("DELETE FROM enterprise_onboarding_step WHERE enterprise_id IN (?, ?)", GENG, XIN);
        admin.update("DELETE FROM downstream_admission_category WHERE application_id = ?", GENG_APPLICATION);
        admin.update("DELETE FROM downstream_admission WHERE enterprise_id IN (?, ?)", GENG, XIN);
    }

    // ---------------------------------------------------------------- 辅助

    /** 模拟准入已经通过：准入的提交和审核是另外的接口，这里直接写一份通过了的申请。 */
    private void gengAdmitted(boolean nonSteelOnly) {
        admin.update("INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, "
                + "status_version, business_form, non_steel_only, source, certified_at_submit, submit_seq, "
                + "submitted_by, submitted_by_name, first_submitted_at, submitted_at, conclusion, reviewed_by, "
                + "reviewed_at, created_at, updated_at) VALUES (?, ?, ?, 'APPROVED', 1, 'TRADER', ?, "
                + "'SELF_REGISTERED', 1, 1, 1, '联系人', NOW(3), NOW(3), 'APPROVE', 9100101, NOW(3), NOW(3), NOW(3))",
                GENG_APPLICATION, GENG, "虚构庚钢贸有限公司", nonSteelOnly ? 1 : 0);
        admin.update("INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, is_main, "
                + "created_at) VALUES (?, 1, ?, 1, NOW(3))", GENG_APPLICATION,
                nonSteelOnly ? "AUX_MATERIAL" : "CONSTRUCTION_STEEL");
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private static Map<String, Object> condition(String mode, String dim, String op, String... values) {
        return body("mode", mode, "dim", dim, "op", op, "values", Arrays.asList(values));
    }

    @SafeVarargs
    private static Map<String, Object> draftBody(String dataType, Map<String, Object>... conditions) {
        return body("dataType", dataType, "conditions", List.of(conditions));
    }

    @SafeVarargs
    private final Reply putDraft(String account, String dataType, Map<String, Object>... conditions) {
        return client.put(account, DRAFT, draftBody(dataType, conditions));
    }

    private Reply trial(String account, String dataType) {
        return client.post(account, TRIAL, body("dataType", dataType));
    }

    private Reply save(String account, String dataType, String timing) {
        return client.post(account, SAVE, body("dataType", dataType, "timing", timing));
    }

    /** 改草稿、试算、立即生效，一口气保存出一个版本。返回版本的标识。 */
    @SafeVarargs
    private final String saveNow(String dataType, Map<String, Object>... conditions) {
        putDraft(ADMIN, dataType, conditions).ok();
        trial(ADMIN, dataType).ok();
        return save(ADMIN, dataType, "NOW").ok().get("versionId").asText();
    }

    private JsonNode overview(String account, String dataType) {
        return client.get(account, RULES + "?dataType=" + dataType).ok();
    }

    private List<String> rows(long enterpriseId) {
        return admin.queryForList("SELECT CONCAT(data_type, ' ', IFNULL(CONCAT('v', version_no), '-'), ' ', status, ' ', "
                + "condition_count) FROM upload_rule_version WHERE enterprise_id = ? ORDER BY version_id", String.class,
                enterpriseId);
    }

    private List<InMemoryAuditLogger.Row> changes() {
        return audit.rows().stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS)
                .filter(row -> row.event().action() == AuditAction.UPLOAD_RULE_CHANGE).toList();
    }

    private List<String> summaries() {
        return changes().stream().map(row -> row.event().summary()).toList();
    }

    private static List<String> dims(JsonNode dimensions) {
        return texts(dimensions.get("items"), "dim");
    }

    private static JsonNode dimOf(JsonNode dimensions, String dim) {
        for (JsonNode item : dimensions.get("items")) {
            if (item.get("dim").asText().equals(dim)) {
                return item;
            }
        }
        throw new AssertionError("没有维度 " + dim + "：" + dimensions);
    }

    // ---------------------------------------------------------------- 看

    @Test
    void 从来没有设过规则_三样都没有_字段和契约一致_看一眼不往表里写() {
        JsonNode sales = overview(INTEGRATOR, "SALES");
        assertThat(fieldNames(sales)).as("没有的版本不返回字段").containsExactly("dataType", "draftAdded",
                "draftRemoved");
        assertThat(sales.get("dataType").asText()).isEqualTo("SALES");
        assertThat(sales.get("draftAdded")).isEmpty();
        assertThat(sales.get("draftRemoved")).isEmpty();
        assertThat(overview(DATA, "INVENTORY").get("dataType").asText()).isEqualTo("INVENTORY");
        assertThat(client.get(ADMIN, VERSIONS + "?dataType=SALES").ok().get("items")).isEmpty();

        assertThat(rows(GENG)).isEmpty();
        assertThat(changes()).isEmpty();
    }

    @Test
    void 能用的条件_销售十八个_库存没有流向地客户类型单笔吨位和数量_大类品牌地区平台会核对() {
        JsonNode sales = client.get(INTEGRATOR, DIMENSIONS + "?dataType=SALES").ok();
        assertThat(fieldNames(sales)).containsExactly("dataType", "nonSteelOnly", "maxConditions", "maxValues",
                "maxValueLength", "items");
        assertThat(sales.get("nonSteelOnly").asBoolean()).isFalse();
        assertThat(sales.get("maxConditions").asInt()).isEqualTo(50);
        assertThat(sales.get("maxValues").asInt()).isEqualTo(200);
        assertThat(sales.get("maxValueLength").asInt()).isEqualTo(64);
        assertThat(dims(sales)).containsExactly("CATEGORY", "PRODUCT", "MATERIAL", "MILL", "WAREHOUSE",
                "WAREHOUSE_REGION", "DEST_REGION", "CUSTOMER_TYPE", "BIZ_DATE_FROM", "LINE_WEIGHT", "LINE_QUANTITY",
                "MEASURE_TYPE", "DIAMETER", "THICKNESS", "WIDTH", "WALL_THICKNESS", "NEG_TOLERANCE_PCT",
                "UNIT_WEIGHT_KG");

        JsonNode category = dimOf(sales, "CATEGORY");
        assertThat(fieldNames(category)).as("没有单位、模板、固定取值的维度不返回那三个字段").containsExactly("dim",
                "apiName", "label", "kind", "modes", "ops", "erpOnlyInDailySummary", "checked");
        assertThat(category.get("apiName").asText()).isEqualTo("category");
        assertThat(category.get("label").asText()).isEqualTo("大类");
        assertThat(category.get("kind").asText()).isEqualTo("VALUES");
        assertThat(texts(category.get("modes"), null)).containsExactly("INCLUDE", "EXCLUDE");
        assertThat(texts(category.get("ops"), null)).containsExactly("IN");

        // 这个应用的账号读得到大类、品牌、行政区划，读不到品名和材质
        for (String dim : List.of("CATEGORY", "MILL", "WAREHOUSE_REGION", "DEST_REGION")) {
            assertThat(dimOf(sales, dim).get("checked").asBoolean()).as(dim).isTrue();
        }
        for (String dim : List.of("PRODUCT", "MATERIAL", "WAREHOUSE", "CUSTOMER_TYPE", "LINE_WEIGHT")) {
            assertThat(dimOf(sales, dim).get("checked").asBoolean()).as(dim).isFalse();
        }
        assertThat(texts(dimOf(sales, "BIZ_DATE_FROM").get("modes"), null)).containsExactly("INCLUDE");
        assertThat(dimOf(sales, "LINE_WEIGHT").get("erpOnlyInDailySummary").asBoolean()).isTrue();
        assertThat(dimOf(sales, "LINE_QUANTITY").get("erpOnlyInDailySummary").asBoolean()).isTrue();
        assertThat(dimOf(sales, "CATEGORY").get("erpOnlyInDailySummary").asBoolean()).isFalse();
        assertThat(dimOf(sales, "LINE_WEIGHT").get("unit").asText()).isEqualTo("吨");
        assertThat(texts(dimOf(sales, "LINE_WEIGHT").get("ops"), null)).containsExactly("GT", "LT");
        JsonNode thickness = dimOf(sales, "THICKNESS");
        assertThat(thickness.get("template").asText()).isEqualTo("PLATE");
        assertThat(thickness.get("unit").asText()).isEqualTo("mm");
        assertThat(thickness.get("kind").asText()).isEqualTo("RANGE");
        assertThat(texts(dimOf(sales, "CUSTOMER_TYPE").get("options"), "value")).containsExactly("终端", "贸易商");
        assertThat(texts(dimOf(sales, "MEASURE_TYPE").get("options"), "value")).containsExactly("TONNAGE", "QUANTITY");
        assertThat(texts(dimOf(sales, "MEASURE_TYPE").get("options"), "label")).containsExactly("吨位（钢材）",
                "数量（非钢材）");

        JsonNode inventory = client.get(DATA, DIMENSIONS + "?dataType=INVENTORY").ok();
        assertThat(dims(inventory)).hasSize(14).doesNotContain("DEST_REGION", "CUSTOMER_TYPE", "LINE_WEIGHT",
                "LINE_QUANTITY");
    }

    @Test
    void 只经营非钢材的企业_没有钢材的规格条件和单笔吨位_单笔数量还在() {
        gengAdmitted(true);

        JsonNode sales = client.get(ADMIN, DIMENSIONS + "?dataType=SALES").ok();
        assertThat(sales.get("nonSteelOnly").asBoolean()).isTrue();
        assertThat(dims(sales)).containsExactly("CATEGORY", "PRODUCT", "MATERIAL", "MILL", "WAREHOUSE",
                "WAREHOUSE_REGION", "DEST_REGION", "CUSTOMER_TYPE", "BIZ_DATE_FROM", "LINE_QUANTITY", "MEASURE_TYPE");
        assertThat(client.get(OTHER_ENTERPRISE, DIMENSIONS + "?dataType=SALES").ok().get("nonSteelOnly").asBoolean())
                .as("别的企业不受影响").isFalse();
    }

    // ---------------------------------------------------------------- 改草稿、试算、保存

    @Test
    void 改草稿_名称用主数据里的_试算以前不能保存_试算写明现在算不了_保存后立即生效() {
        JsonNode draft = putDraft(DATA, "SALES",
                condition("EXCLUDE", "LINE_WEIGHT", "GT", "500.0"),
                body("mode", "INCLUDE", "dim", "CATEGORY", "op", "IN", "values",
                        List.of("HOT_ROLLED_COIL", "CONSTRUCTION_STEEL"), "labels", List.of("页面写的甲", "页面写的乙")),
                condition("EXCLUDE", "MILL", "IN", BRAND_DONGYUE),
                condition("INCLUDE", "WAREHOUSE_REGION", "IN", "320200", "310000"),
                body("mode", "INCLUDE", "dim", "WAREHOUSE", "op", "IN", "values", List.of("WH02", "WH01"), "labels",
                        List.of("上海宝山库", "苏州望亭库"))).ok();

        assertThat(fieldNames(draft)).as("草稿没有版本号、生效时间、变更摘要").containsExactlyElementsOf(VERSION_FIELDS_DRAFT);
        assertThat(draft.get("status").asText()).isEqualTo("DRAFT");
        assertThat(draft.get("trialed").asBoolean()).isFalse();
        assertThat(draft.get("editedByName").asText()).isEqualTo("虚构用户12");
        assertThat(draft.get("editedByRole").asText()).isEqualTo("DN_DATA");
        assertThat(draft.get("cancellable").asBoolean()).isFalse();
        assertThat(draft.get("canRollback").asBoolean()).isFalse();
        // “只上传”的在前；取值按编码排好；大类、品牌、地区的名称是主数据里的，仓库的名称是页面带来的
        assertThat(texts(draft.get("conditions"), "text")).containsExactly(
                "只上传 大类 属于 建筑钢材、热轧板卷",
                "只上传 仓库所在地 属于 上海市、江苏省 · 无锡市",
                "只上传 仓库 属于 苏州望亭库、上海宝山库",
                "排除 单笔吨位 大于 500 吨",
                "排除 品牌 为 东岳");
        JsonNode category = draft.get("conditions").get(0);
        assertThat(fieldNames(category)).containsExactly("mode", "dim", "op", "values", "labels", "text");
        assertThat(texts(category.get("values"), null)).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        assertThat(texts(category.get("labels"), null)).containsExactly("建筑钢材", "热轧板卷");
        JsonNode weight = draft.get("conditions").get(3);
        assertThat(fieldNames(weight)).as("数没有名称").containsExactly("mode", "dim", "op", "values", "text");
        assertThat(texts(weight.get("values"), null)).containsExactly("500");
        assertThat(draft.get("text").asText()).startsWith("只上传：大类 属于 建筑钢材、热轧板卷，且").contains("；排除：");

        // 看得到草稿和它相对现在（全量上传）的增减
        JsonNode seen = overview(INTEGRATOR, "SALES");
        assertThat(fieldNames(seen)).containsExactly("dataType", "draft", "draftAdded", "draftRemoved");
        assertThat(seen.get("draft").get("versionId").asText()).isEqualTo(draft.get("versionId").asText());
        assertThat(seen.get("draftAdded")).hasSize(5);
        assertThat(seen.get("draftRemoved")).isEmpty();
        assertThat(overview(DATA, "INVENTORY").has("draft")).as("库存规则是另一套").isFalse();

        // 没有试算不能保存
        save(DATA, "SALES", "NOW").denied(409, 3964);

        // 试算：已上传数据的来源还没有接上，写明现在算不了，不给数
        JsonNode trial = trial(DATA, "SALES").ok();
        assertThat(fieldNames(trial)).containsExactly("dataType", "conditions", "added", "removed", "impact",
                "noData", "trialedAt");
        assertThat(trial.get("added")).hasSize(5);
        assertThat(trial.get("removed")).isEmpty();
        JsonNode impact = trial.get("impact");
        assertThat(fieldNames(impact)).as("算不了的时候没有 steel、nonSteel").containsExactly("available",
                "unavailableReason", "lookbackDays", "from", "to");
        assertThat(impact.get("available").asBoolean()).isFalse();
        assertThat(impact.get("unavailableReason").asText()).isEqualTo("NO_DATA_SOURCE");
        int lookback = params.snapshot().intValue(PlatformParams.INGEST_RULE_TRIAL_LOOKBACK_DAYS);
        LocalDate yesterday = LocalDate.now(AccessTime.ZONE).minusDays(1);
        assertThat(impact.get("lookbackDays").asInt()).isEqualTo(lookback);
        assertThat(impact.get("to").asText()).isIn(yesterday.toString(), yesterday.plusDays(1).toString());
        assertThat(LocalDate.parse(impact.get("from").asText()))
                .isEqualTo(LocalDate.parse(impact.get("to").asText()).minusDays(lookback - 1L));
        JsonNode noData = trial.get("noData");
        assertThat(fieldNames(noData)).as("算不了的时候没有五个天数").containsExactly("hidden", "available",
                "unavailableReason", "windowDays", "from", "to");
        assertThat(noData.get("hidden").asBoolean()).isFalse();
        assertThat(noData.get("available").asBoolean()).isFalse();
        assertThat(noData.get("unavailableReason").asText()).isEqualTo("NO_DATA_SOURCE");
        assertThat(noData.get("windowDays").asInt()).isEqualTo(30);
        assertThat(overview(DATA, "SALES").get("draft").get("trialed").asBoolean()).isTrue();

        // 保存并立即生效
        JsonNode saved = client.post(DATA, SAVE, body("dataType", "SALES", "timing", "NOW", "note", " 首次配置 ")).ok();
        assertThat(fieldNames(saved)).containsExactly("versionId", "dataType", "versionNo", "status", "conditions",
                "text", "trialed", "changeSummary", "changeNote", "effectiveAt", "editedByName", "editedByRole",
                "editedAt", "cancellable", "canRollback");
        assertThat(saved.get("versionId").asText()).isEqualTo(draft.get("versionId").asText());
        assertThat(saved.get("versionNo").asInt()).isEqualTo(1);
        assertThat(saved.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(saved.get("changeSummary").asText()).startsWith("首次设置：只上传：大类 属于 建筑钢材、热轧板卷");
        assertThat(saved.get("changeNote").asText()).isEqualTo("首次配置");
        assertThat(OffsetDateTime.parse(saved.get("effectiveAt").asText()).getOffset().getId()).isEqualTo("+08:00");
        assertThat(saved.get("cancellable").asBoolean()).isFalse();
        assertThat(saved.get("canRollback").asBoolean()).isFalse();

        JsonNode after = overview(INTEGRATOR, "SALES");
        assertThat(fieldNames(after)).containsExactly("dataType", "effective", "draftAdded", "draftRemoved");
        assertThat(after.get("effective").get("versionNo").asInt()).isEqualTo(1);
        assertThat(rows(GENG)).containsExactly("SALES v1 ACTIVE 5");
        assertThat(rows(XIN)).isEmpty();
        assertThat(overview(OTHER_ENTERPRISE, "SALES").has("effective")).as("别的企业看不到").isFalse();

        // 留痕：改草稿、保存各一条，试算不留痕；审计里没有企业以外的人看不到的数以外的东西
        assertThat(summaries()).containsExactly("修改上传条件规则（销售）的草稿", "保存上传条件规则（销售）的新版本，立即生效");
        assertThat(changes()).allSatisfy(row -> {
            assertThat(row.event().objectType()).isEqualTo(UploadRuleService.OBJECT_VERSION);
            assertThat(row.event().objectId()).isEqualTo(draft.get("versionId").asText());
        });
    }

    @Test
    void 和现在执行的规则一样的草稿不能保存_换回原样就是放弃修改() {
        saveNow("SALES", condition("INCLUDE", "CATEGORY", "IN", "CONSTRUCTION_STEEL"));

        // 取值的先后不一样，内容一样
        putDraft(ADMIN, "SALES", condition("INCLUDE", "CATEGORY", "IN", "CONSTRUCTION_STEEL", "CONSTRUCTION_STEEL"))
                .ok();
        JsonNode seen = overview(ADMIN, "SALES");
        assertThat(seen.get("draftAdded")).isEmpty();
        assertThat(seen.get("draftRemoved")).isEmpty();
        trial(ADMIN, "SALES").ok();
        save(ADMIN, "SALES", "NOW").denied(400, 3968);
        assertThat(rows(GENG)).containsExactly("SALES v1 ACTIVE 1", "SALES - DRAFT 1");
    }

    @Test
    void 指定将来的时间保存是待生效_这时不能再改_取消以后变回草稿_试算还算数_重新保存用新的版本号() {
        saveNow("INVENTORY");
        putDraft(ADMIN, "INVENTORY", condition("EXCLUDE", "MILL", "IN", NO_BRAND)).ok();
        trial(ADMIN, "INVENTORY").ok();
        audit.clear();

        JsonNode pending = save(ADMIN, "INVENTORY", "NEXT_DAY").ok();
        String versionId = pending.get("versionId").asText();
        assertThat(pending.get("status").asText()).isEqualTo("PENDING");
        assertThat(pending.get("versionNo").asInt()).isEqualTo(2);
        assertThat(pending.get("cancellable").asBoolean()).isTrue();
        assertThat(pending.get("changeSummary").asText()).isEqualTo("新增排除“品牌 为 无品牌”");
        assertThat(OffsetDateTime.parse(pending.get("effectiveAt").asText()).toLocalDateTime())
                .isEqualTo(LocalDate.now(AccessTime.ZONE).plusDays(1).atStartOfDay());

        JsonNode seen = overview(INTEGRATOR, "INVENTORY");
        assertThat(fieldNames(seen)).containsExactly("dataType", "effective", "pending", "draftAdded", "draftRemoved");
        assertThat(seen.get("effective").get("versionNo").asInt()).as("现在执行的还是原来的").isEqualTo(1);
        assertThat(seen.get("pending").get("versionId").asText()).isEqualTo(versionId);

        // 有待生效的版本：不能改草稿、试算、保存、回滚
        putDraft(ADMIN, "INVENTORY").denied(409, 3965);
        trial(ADMIN, "INVENTORY").denied(409, 3965);
        save(ADMIN, "INVENTORY", "NOW").denied(409, 3965);

        // 取消：变回草稿，试算还算数
        JsonNode cancelled = client.post(DATA, VERSIONS + "/" + versionId + "/cancel", null).ok();
        assertThat(fieldNames(cancelled)).as("变回草稿以后不再带版本号和生效时间")
                .containsExactlyElementsOf(VERSION_FIELDS_DRAFT);
        assertThat(cancelled.get("versionId").asText()).isEqualTo(versionId);
        assertThat(cancelled.get("status").asText()).isEqualTo("DRAFT");
        assertThat(cancelled.get("trialed").asBoolean()).isTrue();
        client.post(DATA, VERSIONS + "/" + versionId + "/cancel", null).denied(409, 3962);
        assertThat(fieldNames(overview(ADMIN, "INVENTORY"))).containsExactly("dataType", "effective", "draft",
                "draftAdded", "draftRemoved");
        assertThat(client.get(ADMIN, VERSIONS + "?dataType=INVENTORY").ok().get("items")).as("版本历史里没有草稿")
                .hasSize(1);

        // 重新保存：版本号不重用
        JsonNode again = save(ADMIN, "INVENTORY", "NOW").ok();
        assertThat(again.get("versionNo").asInt()).isEqualTo(3);
        assertThat(again.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(rows(GENG)).containsExactly("INVENTORY v1 RETIRED 0", "INVENTORY v3 ACTIVE 1");
        assertThat(summaries()).containsExactly("保存上传条件规则（库存）的新版本，到时间生效",
                "取消待生效的上传条件规则（库存）版本", "保存上传条件规则（库存）的新版本，立即生效");
    }

    @Test
    void 指定时刻生效_时刻带时区_不晚于现在或者没给时刻都不行() {
        putDraft(ADMIN, "SALES", condition("INCLUDE", "BIZ_DATE_FROM", "GTE", "2026-01-01")).ok();
        trial(ADMIN, "SALES").ok();

        client.post(ADMIN, SAVE, body("dataType", "SALES", "timing", "AT")).denied(400, 3968);
        client.post(ADMIN, SAVE, body("dataType", "SALES", "timing", "NOW", "effectiveAt",
                OffsetDateTime.now().plusDays(1).toString())).denied(400, 3968);
        client.post(ADMIN, SAVE, body("dataType", "SALES", "timing", "AT", "effectiveAt",
                OffsetDateTime.now().minusMinutes(1).toString())).denied(400, 3967);
        client.post(ADMIN, SAVE, body("dataType", "SALES", "timing", "AT", "effectiveAt",
                OffsetDateTime.now().plusDays(366).toString())).denied(400, 3967);
        client.post(ADMIN, SAVE, body("dataType", "SALES", "timing", "AT", "effectiveAt", "明天")).denied(400, 2003);
        client.post(ADMIN, SAVE, body("dataType", "SALES", "timing", "NOW", "note", "长".repeat(201)))
                .denied(400, 2003);

        // 用 UTC 写的时刻，存下来、返回的是东八区的同一个时刻
        LocalDate day = LocalDate.now(AccessTime.ZONE).plusDays(3);
        JsonNode pending = client.post(ADMIN, SAVE, body("dataType", "SALES", "timing", "AT", "effectiveAt",
                day + "T02:30:00Z")).ok();
        assertThat(pending.get("status").asText()).isEqualTo("PENDING");
        assertThat(pending.get("effectiveAt").asText()).isEqualTo(day + "T10:30:00+08:00");
        assertThat(admin.queryForObject("SELECT DATE_FORMAT(effective_at, '%Y-%m-%d %H:%i:%s') FROM "
                + "upload_rule_version WHERE enterprise_id = ?", String.class, GENG)).isEqualTo(day + " 10:30:00");
    }

    @Test
    void 回滚_拿历史版本的内容生成草稿_试算保存以后是一个新版本_旧版本不动() {
        String first = saveNow("SALES", condition("INCLUDE", "CATEGORY", "IN", "CONSTRUCTION_STEEL"));
        String second = saveNow("SALES", condition("INCLUDE", "CATEGORY", "IN", "CONSTRUCTION_STEEL"),
                condition("EXCLUDE", "CUSTOMER_TYPE", "IN", "贸易商"));
        audit.clear();

        assertThat(client.get(INTEGRATOR, VERSIONS + "/" + first).ok().get("canRollback").asBoolean()).isTrue();
        client.post(ADMIN, VERSIONS + "/" + second + "/rollback", null).denied(409, 3962);

        JsonNode draft = client.post(DATA, VERSIONS + "/" + first + "/rollback", null).ok();
        assertThat(draft.get("status").asText()).isEqualTo("DRAFT");
        assertThat(draft.get("rollbackOfVersionNo").asInt()).isEqualTo(1);
        assertThat(draft.get("trialed").asBoolean()).as("回滚来的草稿也要试算").isFalse();
        assertThat(texts(draft.get("conditions"), "text")).containsExactly("只上传 大类 属于 建筑钢材");
        JsonNode seen = overview(ADMIN, "SALES");
        assertThat(seen.get("draftAdded")).isEmpty();
        assertThat(texts(seen.get("draftRemoved"), "text")).containsExactly("排除 客户类型 为 贸易商");

        save(DATA, "SALES", "NOW").denied(409, 3964);
        trial(DATA, "SALES").ok();
        JsonNode third = save(DATA, "SALES", "NOW").ok();
        assertThat(third.get("versionNo").asInt()).isEqualTo(3);
        assertThat(third.get("rollbackOfVersionNo").asInt()).isEqualTo(1);
        assertThat(third.get("changeSummary").asText()).isEqualTo("回滚到 v1：移除排除“客户类型 为 贸易商”");

        // 版本历史：新的在前，旧版本原样还在
        JsonNode page = client.get(INTEGRATOR, VERSIONS + "?dataType=SALES&pageSize=2").ok();
        assertThat(fieldNames(page)).containsExactly("items", "nextCursor");
        assertThat(texts(page.get("items"), "versionNo")).containsExactly("3", "2");
        assertThat(texts(page.get("items"), "status")).containsExactly("ACTIVE", "RETIRED");
        JsonNode rest = client.get(INTEGRATOR, VERSIONS + "?dataType=SALES&pageSize=2&cursor="
                + page.get("nextCursor").asText()).ok();
        assertThat(fieldNames(rest)).as("最后一页没有 nextCursor").containsExactly("items");
        assertThat(texts(rest.get("items"), "versionNo")).containsExactly("1");
        assertThat(rest.get("items").get(0).get("versionId").asText()).isEqualTo(first);
        assertThat(client.get(INTEGRATOR, VERSIONS + "?dataType=INVENTORY").ok().get("items")).isEmpty();
        assertThat(rows(GENG)).containsExactly("SALES v1 RETIRED 1", "SALES v2 RETIRED 2", "SALES v3 ACTIVE 1");
        assertThat(summaries()).containsExactly("回滚上传条件规则（销售）到 v1，生成草稿",
                "保存上传条件规则（销售）的新版本，立即生效");
    }

    // ---------------------------------------------------------------- 拒绝

    @Test
    void 条件写得不对_平台不认得的大类品牌地区_都保存不了_提示里写明哪里不对() {
        Reply unknownCategory = putDraft(ADMIN, "SALES",
                condition("INCLUDE", "CATEGORY", "IN", "CONSTRUCTION_STEEL", "NO_SUCH_CATEGORY"));
        unknownCategory.denied(400, 3969);
        assertThat(unknownCategory.body().get("message").asText()).contains("大类").contains("不认得");
        putDraft(ADMIN, "SALES", condition("EXCLUDE", "MILL", "IN", "999999999")).denied(400, 3969);
        putDraft(ADMIN, "SALES", condition("EXCLUDE", "MILL", "IN", "东岳")).denied(400, 3969);
        putDraft(ADMIN, "SALES", condition("INCLUDE", "DEST_REGION", "IN", "999999")).denied(400, 3969);
        putDraft(ADMIN, "SALES", condition("INCLUDE", "DEST_REGION", "IN", "无锡")).denied(400, 3969);

        // 模块里的校验：库存规则不能用销售才有的条件、起点日期不能做排除、范围上下限、同一种条件重复
        Reply salesOnly = putDraft(ADMIN, "INVENTORY", condition("EXCLUDE", "LINE_WEIGHT", "GT", "500"));
        salesOnly.denied(400, 3969);
        assertThat(salesOnly.body().get("message").asText()).contains("库存规则不能用“单笔吨位”");
        putDraft(ADMIN, "SALES", condition("EXCLUDE", "BIZ_DATE_FROM", "GTE", "2026-01-01")).denied(400, 3969);
        putDraft(ADMIN, "SALES", condition("INCLUDE", "THICKNESS", "BETWEEN", "6", "2")).denied(400, 3969);
        putDraft(ADMIN, "SALES", condition("INCLUDE", "CATEGORY", "GT", "1")).denied(400, 3969);
        putDraft(ADMIN, "SALES", condition("INCLUDE", "CUSTOMER_TYPE", "IN", "个人")).denied(400, 3969);
        putDraft(ADMIN, "SALES", condition("INCLUDE", "WAREHOUSE", "IN", "WH01"),
                condition("INCLUDE", "WAREHOUSE", "IN", "WH02")).denied(400, 3969);
        putDraft(ADMIN, "SALES", condition("INCLUDE", "WAREHOUSE", "IN")).denied(400, 3969);
        putDraft(ADMIN, "SALES", condition("INCLUDE", "WAREHOUSE", "IN", "WH01", null)).denied(400, 3969);
        List<Map<String, Object>> tooMany = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            tooMany.add(condition("INCLUDE", "WAREHOUSE", "IN", "WH" + i));
        }
        client.put(ADMIN, DRAFT, body("dataType", "SALES", "conditions", tooMany)).denied(400, 3969);

        // 请求的格式
        client.put(ADMIN, DRAFT, body("conditions", List.of())).denied(400, 2002);
        client.put(ADMIN, DRAFT, body("dataType", "SALES")).denied(400, 2002);
        client.put(ADMIN, DRAFT, body("dataType", "SALES", "conditions",
                List.of(body("mode", "INCLUDE", "dim", "WAREHOUSE", "op", "IN")))).denied(400, 2002);
        client.put(ADMIN, DRAFT, body("dataType", "PRICE", "conditions", List.of())).denied(400, 2003);
        client.put(ADMIN, DRAFT, body("dataType", "SALES", "conditions",
                List.of(condition("INCLUDE", "ERP_CODE", "IN", "C001")))).denied(400, 2003);
        client.put(ADMIN, DRAFT, "{不是 JSON").denied(400, 2004);
        client.post(ADMIN, TRIAL, body()).denied(400, 2002);
        client.post(ADMIN, SAVE, body("dataType", "SALES")).denied(400, 2002);
        client.post(ADMIN, SAVE, body("dataType", "SALES", "timing", "LATER")).denied(400, 2003);
        client.get(ADMIN, RULES).denied(400, 2002);
        client.get(ADMIN, RULES + "?dataType=PRICE").denied(400, 2003);
        client.get(ADMIN, DIMENSIONS + "?dataType=PRICE").denied(400, 2003);
        client.get(ADMIN, VERSIONS + "?dataType=SALES&pageSize=101").denied(400, 2003);
        client.get(ADMIN, VERSIONS + "?dataType=SALES&cursor=xyz").denied(400, 2003);

        // 没有草稿
        trial(ADMIN, "SALES").denied(404, 3961);
        save(ADMIN, "SALES", "NOW").denied(404, 3961);

        assertThat(rows(GENG)).as("被拒绝的都没有落库").isEmpty();
        assertThat(changes()).isEmpty();
    }

    @Test
    void 版本标识_格式不对的不查库_别的企业的版本按不存在处理() {
        String mine = saveNow("SALES", condition("INCLUDE", "CATEGORY", "IN", "CONSTRUCTION_STEEL"));
        putDraft(ADMIN, "SALES").ok();
        trial(ADMIN, "SALES").ok();
        String pending = save(ADMIN, "SALES", "NEXT_DAY").ok().get("versionId").asText();
        audit.clear();

        for (String bad : List.of("abc", "0", "-1", "1.5", "99999999999999999999")) {
            client.get(ADMIN, VERSIONS + "/" + bad).denied(400, 2003);
            client.post(ADMIN, VERSIONS + "/" + bad + "/cancel", null).denied(400, 2003);
            client.post(ADMIN, VERSIONS + "/" + bad + "/rollback", null).denied(400, 2003);
        }
        client.get(ADMIN, VERSIONS + "/965500000000000001").denied(404, 3960);

        // 辛（另一家企业）的管理员拿着庚的版本标识：看不到、取消不了、回滚不了
        client.get(OTHER_ENTERPRISE, VERSIONS + "/" + mine).denied(404, 3960);
        client.post(OTHER_ENTERPRISE, VERSIONS + "/" + pending + "/cancel", null).denied(404, 3960);
        client.post(OTHER_ENTERPRISE, VERSIONS + "/" + mine + "/rollback", null).denied(404, 3960);
        assertThat(client.get(OTHER_ENTERPRISE, VERSIONS + "?dataType=SALES").ok().get("items")).isEmpty();

        assertThat(rows(GENG)).containsExactly("SALES v1 ACTIVE 1", "SALES v2 PENDING 0");
        assertThat(rows(XIN)).isEmpty();
        assertThat(changes()).isEmpty();
    }

    // ---------------------------------------------------------------- 权限

    @Test
    void 接口对接员_能看不能改() {
        String first = saveNow("SALES");
        saveNow("SALES", condition("INCLUDE", "CATEGORY", "IN", "CONSTRUCTION_STEEL"));
        putDraft(ADMIN, "SALES", condition("INCLUDE", "CATEGORY", "IN", "HOT_ROLLED_COIL")).ok();
        trial(ADMIN, "SALES").ok();
        audit.clear();

        assertThat(overview(INTEGRATOR, "SALES").has("draft")).isTrue();
        client.get(INTEGRATOR, DIMENSIONS + "?dataType=SALES").ok();
        assertThat(client.get(INTEGRATOR, VERSIONS + "?dataType=SALES").ok().get("items")).hasSize(2);
        client.get(INTEGRATOR, VERSIONS + "/" + first).ok();

        putDraft(INTEGRATOR, "SALES").denied(403, 1102);
        trial(INTEGRATOR, "SALES").denied(403, 1102);
        save(INTEGRATOR, "SALES", "NOW").denied(403, 1102);
        client.post(INTEGRATOR, VERSIONS + "/" + first + "/cancel", null).denied(403, 1102);
        client.post(INTEGRATOR, VERSIONS + "/" + first + "/rollback", null).denied(403, 1102);

        assertThat(rows(GENG)).containsExactly("SALES v1 RETIRED 0", "SALES v2 ACTIVE 1", "SALES - DRAFT 1");
        assertThat(changes()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {READONLY, "没有登录"})
    void 只读成员和没有登录的_九个接口都进不来(String who) {
        String first = saveNow("SALES");
        String account = who.equals(READONLY) ? READONLY : null;
        int status = account == null ? 401 : 403;
        int code = account == null ? 1101 : 1102;
        audit.clear();

        client.get(account, RULES + "?dataType=SALES").denied(status, code);
        client.get(account, DIMENSIONS + "?dataType=SALES").denied(status, code);
        putDraft(account, "SALES").denied(status, code);
        trial(account, "SALES").denied(status, code);
        save(account, "SALES", "NOW").denied(status, code);
        client.get(account, VERSIONS + "?dataType=SALES").denied(status, code);
        client.get(account, VERSIONS + "/" + first).denied(status, code);
        client.post(account, VERSIONS + "/" + first + "/cancel", null).denied(status, code);
        client.post(account, VERSIONS + "/" + first + "/rollback", null).denied(status, code);

        assertThat(rows(GENG)).containsExactly("SALES v1 ACTIVE 0");
        assertThat(changes()).isEmpty();
    }

    // ---------------------------------------------------------------- 入驻步骤

    @Test
    void 准入通过的企业保存了规则_入驻步骤设置上传条件规则标成已完成_再保存不再去碰() {
        gengAdmitted(false);

        putDraft(ADMIN, "SALES").ok();
        trial(ADMIN, "SALES").ok();
        assertThat(stepsOf(GENG)).as("改草稿、试算不算办完这一步").isEmpty();
        save(ADMIN, "SALES", "NOW").ok();
        assertThat(stepsOf(GENG)).containsExactly("UPLOAD_RULES DONE");
        String completedAt = admin.queryForObject("SELECT CAST(completed_at AS CHAR) FROM enterprise_onboarding_step "
                + "WHERE enterprise_id = ?", String.class, GENG);

        saveNow("INVENTORY");
        saveNow("SALES", condition("INCLUDE", "CATEGORY", "IN", "CONSTRUCTION_STEEL"));
        assertThat(stepsOf(GENG)).containsExactly("UPLOAD_RULES DONE");
        assertThat(admin.queryForObject("SELECT CAST(completed_at AS CHAR) FROM enterprise_onboarding_step "
                + "WHERE enterprise_id = ?", String.class, GENG)).isEqualTo(completedAt);
    }

    @Test
    void 准入还没有通过的企业也能保存规则_入驻步骤不去标() {
        saveNow("SALES", condition("INCLUDE", "CATEGORY", "IN", "CONSTRUCTION_STEEL"));

        assertThat(rows(GENG)).containsExactly("SALES v1 ACTIVE 1");
        assertThat(stepsOf(GENG)).isEmpty();
    }

    private List<String> stepsOf(long enterpriseId) {
        return admin.queryForList("SELECT CONCAT(step_code, ' ', status) FROM enterprise_onboarding_step "
                + "WHERE enterprise_id = ? ORDER BY step_code", String.class, enterpriseId);
    }

    // ---------------------------------------------------------------- 装配

    @Test
    void 这个应用里不跑到期生效的定时任务_它只在业务后台跑_取值核对接的是主数据() {
        assertThat(context.getBeanNamesForType(UploadRuleScheduler.class)).isEmpty();
        assertThat(context.getBeanNamesForType(UploadRuleService.class)).hasSize(1);
        assertThat(context.getBean(UploadRuleValueLookup.class)).isInstanceOf(MasterDataUploadRuleValueLookup.class);
    }
}
