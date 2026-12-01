package com.sdp.app.upstream.scope;

import static com.sdp.app.upstream.scope.ScopeApiClient.fieldNames;
import static com.sdp.app.upstream.scope.ScopeApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.upstream.UpstreamApiApplication;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.scope.ScopeChangeExecuteScheduler;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import com.sdp.testsupport.seed.SeedScripts;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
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
 * 厂家自己的五个范围变更接口，在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、业务库里正式的表、
 * 这个应用自己的数据库账号（三张变更单的表的表级授权对不对在这里见分晓）。审计和通知是放在内存里的替身；对象存储用端口的本地替身。
 *
 * <p>企业只能从登录态来，替身登录的账号又固定在种子企业上，所以写的是 up_admin 所在的 9200001（种子里资格已通过，
 * 资格大类是建筑钢材、热轧板卷）名下的行：变更单的三张表里它的全部行（种子里没有），“资格变更”的申请和申请带的行
 * （种子里它只有一份首次申请），这个测试自己上传的材料（按标识记着）。每个测试开头和全部结束时删干净；种子脚本写的行不改、不删，
 * 有一个测试专门核对。这里的变更单都停在待复核、待资格审核，不会执行，所以 9200001 登记的资格大类不会变。
 * “资格变更”的申请别的工作目录里的旧代码不认识这个类型，所以那个测试一写完就删，不留到测试结束。
 * 应用的账号对这些表没有删除的权限，删除用测试环境的管理员账号。
 */
@SpringBootTest(classes = UpstreamApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "sdp.ports.object-storage.provider=stub",
                "sdp.ports.enterprise-certification.provider=stub",
                "sdp.ports.enterprise-certification.stub.enterprises[0].enterprise-id=9200001",
                "sdp.ports.enterprise-certification.stub.enterprises[0].name=虚构甲钢铁有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[0].credit-code=91T000000009200001"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UpstreamScopeChangeApiTest {

    private static final String CHANGES = "/api/upstream/scope-changes";
    private static final String PREVIEW = CHANGES + "/reduce-preview";
    private static final String REDUCE = CHANGES + "/reduce";
    private static final String ADD = CHANGES + "/add";
    private static final String OPTIONS = "/api/upstream/qualification/options";
    private static final String MATERIALS = "/api/upstream/qualification/materials";

    /** up_ 开头的五个账号所在的企业。 */
    private static final long JIA = 9_200_001L;
    private static final String ADMIN = "up_admin";
    private static final String CONSTRUCTION = "CONSTRUCTION_STEEL";
    private static final String HOT_ROLLED = "HOT_ROLLED_COIL";

    private static final byte[] PDF = "%PDF-1.4\n% 测试用的证明材料\n".getBytes(StandardCharsets.UTF_8);

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notifications;

    @Autowired
    private ApplicationContext context;

    private JdbcTemplate admin;
    private ScopeApiClient client;
    private final List<String> uploaded = new ArrayList<>();

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
        client = new ScopeApiClient(port);
        SeedScripts.ensure(SeedScripts.MILL_QUALIFICATION, sql -> admin.update(sql));
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
        notifications.clear();
    }

    /** 只删这个测试自己写的行。 */
    @AfterAll
    void deleteRows() {
        for (String table : List.of("scope_change_record", "scope_change_category", "scope_change")) {
            admin.update("DELETE FROM " + table + " WHERE enterprise_id = ?", JIA);
        }
        String mine = "(SELECT application_id FROM qualification_application WHERE enterprise_id = " + JIA
                + " AND type = 'CHANGE')";
        for (String table : List.of("qualification_application_category", "qualification_application_material",
                "qualification_review")) {
            admin.update("DELETE FROM " + table + " WHERE application_id IN " + mine);
        }
        admin.update("DELETE FROM qualification_application WHERE enterprise_id = ? AND type = 'CHANGE'", JIA);
        for (String materialId : uploaded) {
            admin.update("DELETE FROM qualification_material WHERE material_id = ? AND enterprise_id = ?",
                    Long.parseLong(materialId), JIA);
        }
        uploaded.clear();
    }

    // ---------------------------------------------------------------- 辅助

    private static Map<String, Object> reduceBody(List<String> codes, String reason, Boolean confirmed) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryCodes", codes);
        if (reason != null) {
            body.put("reason", reason);
        }
        if (confirmed != null) {
            body.put("impactConfirmed", confirmed);
        }
        return body;
    }

    private String upload() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fileName", "产品质量证明书.pdf");
        body.put("contentType", "application/pdf");
        body.put("contentBase64", Base64.getEncoder().encodeToString(PDF));
        String materialId = client.post(ADMIN, MATERIALS, body).ok().data().get("materialId").asText();
        uploaded.add(materialId);
        return materialId;
    }

    /** 品类树里一个在受理范围内、有品名、9200001 还没有登记的钢材大类。 */
    private JsonNode anotherSteelCategory() {
        for (JsonNode category : client.get(ADMIN, OPTIONS).ok().data().get("categories")) {
            String code = category.get("categoryCode").asText();
            if (category.get("steel").asBoolean() && category.get("accepted").asBoolean()
                    && category.get("products").size() > 0 && !code.equals(CONSTRUCTION) && !code.equals(HOT_ROLLED)) {
                return category;
            }
        }
        throw new AssertionError("品类树里没有 9200001 还没登记的、带品名的钢材大类");
    }

    private Map<String, Object> addBody(JsonNode category, boolean committed) {
        String code = category.get("categoryCode").asText();
        Map<String, Object> material = new LinkedHashMap<>();
        material.put("materialId", upload());
        material.put("itemId", "7");
        material.put("categoryCode", code);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categories", List.of(Map.of("categoryCode", code, "productIds",
                List.of(category.get("products").get(0).get("productId").asText()))));
        body.put("materials", List.of(material));
        body.put("reason", "新上了一条产线");
        body.put("committed", committed);
        return body;
    }

    private int rows(String table) {
        return admin.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE enterprise_id = ?", Integer.class, JIA);
    }

    private List<String> registeredCodes() {
        return admin.queryForList("SELECT category_code FROM qualification_category WHERE enterprise_id = ? "
                + "AND status = 'ACTIVE' ORDER BY category_code", String.class, JIA);
    }

    /** 种子脚本给 9200001 写的行：资格、登记的大类、申请。用来核对“这个测试没有动种子行”。 */
    private Map<String, List<Map<String, Object>>> seedRows() {
        Map<String, List<Map<String, Object>>> rows = new LinkedHashMap<>();
        rows.put("mill_qualification", admin.queryForList(
                "SELECT * FROM mill_qualification WHERE enterprise_id = ?", JIA));
        rows.put("qualification_category", admin.queryForList(
                "SELECT * FROM qualification_category WHERE enterprise_id = ? ORDER BY category_code", JIA));
        rows.put("qualification_application", admin.queryForList("SELECT * FROM qualification_application "
                + "WHERE application_id BETWEEN ? AND ? ORDER BY application_id",
                SeedScripts.MILL_QUALIFICATION_FIRST_ID, SeedScripts.MILL_QUALIFICATION_LAST_ID));
        rows.put("qualification_review", admin.queryForList("SELECT * FROM qualification_review "
                + "WHERE record_id BETWEEN ? AND ? ORDER BY record_id", SeedScripts.MILL_QUALIFICATION_FIRST_ID,
                SeedScripts.MILL_QUALIFICATION_LAST_ID));
        return rows;
    }

    // ---------------------------------------------------------------- 调度

    @Test
    void 上游查询服务里不跑到生效日执行的调度() {
        assertThat(context.getEnvironment().getProperty("sdp.enterprise.scope.execute-interval")).isNull();
        assertThat(context.getBeansOfType(ScopeChangeExecuteScheduler.class).values())
                .allSatisfy(scheduler -> assertThat(scheduler.isRunning()).isFalse());
    }

    // ---------------------------------------------------------------- 登录、资格前置、权限

    @Test
    void 没有登录_1101() {
        client.get(null, CHANGES).denied(401, 1101);
        client.post(null, PREVIEW, reduceBody(List.of(HOT_ROLLED), null, null)).denied(401, 1101);
        client.post(null, REDUCE, reduceBody(List.of(HOT_ROLLED), null, true)).denied(401, 1101);
        client.post(null, ADD, Map.of("categories", List.of(), "materials", List.of(), "committed", true))
                .denied(401, 1101);
        client.post(null, CHANGES + "/1/withdraw", null).denied(401, 1101);
    }

    @ParameterizedTest
    @ValueSource(strings = {"up4_admin", "up5_admin"})
    void 企业现在没有有效的厂家资格_五个接口都进不来_3750(String account) {
        client.get(account, CHANGES).denied(403, 3750);
        client.post(account, PREVIEW, reduceBody(List.of(HOT_ROLLED), null, null)).denied(403, 3750);
        client.post(account, REDUCE, reduceBody(List.of(HOT_ROLLED), null, true)).denied(403, 3750);
        client.post(account, ADD, Map.of("categories", List.of(), "materials", List.of(), "committed", true))
                .denied(403, 3750);
        client.post(account, CHANGES + "/1/withdraw", null).denied(403, 3750);
    }

    @ParameterizedTest
    @ValueSource(strings = {"up_analyst", "up_readonly", "up_finance", "up_channel"})
    void 企业管理员以外的角色_能看本企业的变更单_提交和撤回不行_1102(String account) {
        String changeId = client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED), "停产", true)).ok().data()
                .get("changeId").asText();

        JsonNode items = client.get(account, CHANGES).ok().data().get("items");
        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("changeId").asText()).isEqualTo(changeId);
        assertThat(items.get(0).get("withdrawable").asBoolean()).as("不能操作的人看到的是不能撤回").isFalse();

        client.post(account, PREVIEW, reduceBody(List.of(CONSTRUCTION), null, null)).denied(403, 1102);
        client.post(account, REDUCE, reduceBody(List.of(CONSTRUCTION), null, true)).denied(403, 1102);
        client.post(account, ADD, Map.of("categories", List.of(Map.of("categoryCode", "X", "productIds",
                List.of("1"))), "materials", List.of(), "committed", true)).denied(403, 1102);
        client.post(account, CHANGES + "/" + changeId + "/withdraw", null).denied(403, 1102);
        assertThat(admin.queryForObject("SELECT status FROM scope_change WHERE change_id = ?", String.class,
                Long.parseLong(changeId))).isEqualTo("PENDING_REVIEW");
    }

    @Test
    void 下游经销端和平台运营后台的账号_在这个应用里用不了_1102() {
        client.get("dn_admin", CHANGES).denied(403, 1102);
        client.get("op_operator", CHANGES).denied(403, 1102);
        client.post("dn_admin", REDUCE, reduceBody(List.of(HOT_ROLLED), null, true)).denied(403, 1102);
        assertThat(rows("scope_change")).isZero();
    }

    // ---------------------------------------------------------------- 减少

    @Test
    void 没有变更单时_列表是空的() {
        JsonNode data = client.get(ADMIN, CHANGES).ok().data();
        assertThat(fieldNames(data)).containsExactly("items");
        assertThat(data.get("items")).isEmpty();
    }

    @Test
    void 减少之前看受影响的内容_数据池没有来源时四个数都是空_只算不存() {
        JsonNode data = client.post(ADMIN, PREVIEW, reduceBody(List.of(HOT_ROLLED), null, null)).ok().data();

        assertThat(fieldNames(data)).containsExactly("categories", "total");
        assertThat(data.get("categories")).hasSize(1);
        JsonNode category = data.get("categories").get(0);
        assertThat(fieldNames(category)).containsExactly("categoryCode", "categoryName", "steel", "productIds",
                "productNames", "impact");
        assertThat(category.get("categoryCode").asText()).isEqualTo(HOT_ROLLED);
        assertThat(category.get("steel").asBoolean()).isTrue();
        assertThat(texts(category.get("productIds"), null)).containsExactly("700201");
        for (JsonNode impact : List.of(category.get("impact"), data.get("total"))) {
            assertThat(fieldNames(impact)).containsExactly("available", "poolEnterprises", "exportFiles",
                    "scheduledTasks", "queryPlans");
            assertThat(impact.get("available").asBoolean()).as("这个应用里没有接受影响内容的来源").isFalse();
            assertThat(impact.get("poolEnterprises").isNull()).isTrue();
            assertThat(impact.get("queryPlans").isNull()).isTrue();
        }
        assertThat(rows("scope_change")).isZero();
        assertThat(audit.of(AuditAction.VISIBLE_SCOPE_CHANGE)).isEmpty();
    }

    @Test
    void 提交减少_变更单进待复核_留痕_通知运营复核_列表里看得到并且能撤回() {
        JsonNode created = client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED), "  热轧产线停产  ", true))
                .ok().data();

        assertThat(created.get("type").asText()).isEqualTo("REDUCE");
        assertThat(created.get("origin").asText()).isEqualTo("MILL");
        assertThat(created.get("status").asText()).isEqualTo("PENDING_REVIEW");
        assertThat(created.get("reason").asText()).isEqualTo("热轧产线停产");
        assertThat(created.get("changeNo").asText()).startsWith("SC-");
        assertThat(created.get("submittedByName").asText()).isEqualTo("虚构用户01");
        assertThat(created.has("effectiveDate")).as("生效日由运营复核时定").isFalse();
        assertThat(texts(created.get("categories"), "categoryCode")).containsExactly(HOT_ROLLED);
        String changeId = created.get("changeId").asText();

        Map<String, Object> row = admin.queryForMap("SELECT * FROM scope_change WHERE change_id = ?",
                Long.parseLong(changeId));
        assertThat(row).containsEntry("enterprise_id", JIA).containsEntry("status", "PENDING_REVIEW")
                .containsEntry("origin", "MILL").containsEntry("change_type", "REDUCE");
        assertThat(admin.queryForList("SELECT action, to_status, actor FROM scope_change_record WHERE change_id = ?",
                Long.parseLong(changeId))).containsExactly(Map.of("action", "SUBMIT", "to_status", "PENDING_REVIEW",
                        "actor", "ENTERPRISE_ADMIN"));
        assertThat(admin.queryForObject("SELECT open_enterprise_id FROM scope_change_category WHERE change_id = ?",
                Long.class, Long.parseLong(changeId))).isEqualTo(JIA);

        List<Row> rows = audit.of(AuditAction.VISIBLE_SCOPE_CHANGE);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(rows.get(1).actor().name()).isEqualTo(ADMIN);
        assertThat(rows.get(1).event().objectId()).isEqualTo(changeId);
        assertThat(notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);

        JsonNode items = client.get(ADMIN, CHANGES).ok().data().get("items");
        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("changeId").asText()).isEqualTo(changeId);
        assertThat(items.get(0).get("withdrawable").asBoolean()).isTrue();
        assertThat(registeredCodes()).as("没有复核、没到生效日，登记的资格大类不变")
                .containsExactly(CONSTRUCTION, HOT_ROLLED);
    }

    @Test
    void 提交减少_各种不行的() {
        client.post(ADMIN, REDUCE, reduceBody(List.of(), null, true)).as("一个大类都没选").denied(400, 2002);
        client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED), null, null)).as("没带确认").denied(400, 2002);
        client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED), "x".repeat(501), true)).as("原因太长")
                .denied(400, 2003);
        client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED), null, false)).as("没有确认受影响的内容")
                .denied(400, 3915);
        client.post(ADMIN, REDUCE, reduceBody(List.of("STAINLESS_NOT_MINE"), null, true)).as("不是本企业有效的大类")
                .denied(400, 3913);
        client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED, HOT_ROLLED), null, true)).as("选重了")
                .denied(400, 3913);
        client.post(ADMIN, REDUCE, reduceBody(List.of(CONSTRUCTION, HOT_ROLLED), null, true)).as("减完一个不剩")
                .denied(409, 3914);
        client.post(ADMIN, PREVIEW, reduceBody(List.of(CONSTRUCTION, HOT_ROLLED), null, null)).as("预览也一样")
                .denied(409, 3914);
        assertThat(rows("scope_change")).isZero();

        client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED), null, true)).ok();
        client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED), null, true)).as("这个大类已经有一张没办完的")
                .denied(409, 3916);
        client.post(ADMIN, REDUCE, reduceBody(List.of(CONSTRUCTION), null, true))
                .as("连同已经定了要移出的算在一起，减完一个不剩").denied(409, 3914);
        assertThat(rows("scope_change")).isEqualTo(1);
    }

    @Test
    void 撤回_待复核的本企业发起的能撤_撤完大类放开_再撤一次不行() {
        String changeId = client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED), "停产", true)).ok().data()
                .get("changeId").asText();
        audit.clear();

        JsonNode withdrawn = client.post(ADMIN, CHANGES + "/" + changeId + "/withdraw", null).ok().data();

        assertThat(withdrawn.get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(withdrawn.get("withdrawable").asBoolean()).isFalse();
        assertThat(admin.queryForObject("SELECT open_enterprise_id FROM scope_change_category WHERE change_id = ?",
                Long.class, Long.parseLong(changeId))).as("办完以后把占着的标记放开").isNull();
        assertThat(admin.queryForList("SELECT action FROM scope_change_record WHERE change_id = ? ORDER BY record_id",
                String.class, Long.parseLong(changeId))).containsExactly("SUBMIT", "WITHDRAW");
        assertThat(audit.of(AuditAction.VISIBLE_SCOPE_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS)).hasSize(1);

        client.post(ADMIN, CHANGES + "/" + changeId + "/withdraw", null).as("已撤回的不能再撤").denied(409, 3911);
        client.post(ADMIN, CHANGES + "/963000000000000001/withdraw", null).as("没有这张").denied(404, 3910);
        client.post(ADMIN, CHANGES + "/abc/withdraw", null).as("标识不对").denied(400, 2003);
        client.post(ADMIN, REDUCE, reduceBody(List.of(HOT_ROLLED), "又要减", true)).as("撤回以后可以重新提交").ok();
    }

    @Test
    void 别的企业的变更单_看不到也撤不了_3910() {
        long other = 9_630_901L;
        admin.update("DELETE FROM scope_change WHERE enterprise_id = ?", other);
        try {
            admin.update("INSERT INTO scope_change (change_id, change_no, buyer_id, buyer_name, enterprise_id, "
                    + "enterprise_name, qualification_id, change_type, origin, status, status_version, impact_available, "
                    + "submitted_by, submitted_by_name, submitted_at, created_at, updated_at) VALUES "
                    + "(9630901001, 'SC-IT-9630901001', 9630902, 'T-M1-09 接口测试别家', ?, 'T-M1-09 接口测试别家', "
                    + "9630903, 'REDUCE', 'MILL', 'PENDING_REVIEW', 1, 0, 96309013, '别家的管理员', NOW(3), NOW(3), "
                    + "NOW(3))", other);

            assertThat(client.get(ADMIN, CHANGES).ok().data().get("items")).isEmpty();
            client.post(ADMIN, CHANGES + "/9630901001/withdraw", null).denied(404, 3910);
            assertThat(admin.queryForObject("SELECT status FROM scope_change WHERE change_id = 9630901001",
                    String.class)).isEqualTo("PENDING_REVIEW");
        } finally {
            admin.update("DELETE FROM scope_change WHERE enterprise_id = ?", other);
        }
    }

    // ---------------------------------------------------------------- 增加

    @Test
    void 申请增加_生成资格变更的申请_变更单进待资格审核_种子行不动() {
        Map<String, List<Map<String, Object>>> before = seedRows();
        JsonNode category = anotherSteelCategory();
        String code = category.get("categoryCode").asText();
        Map<String, Object> body = addBody(category, true);
        try {
            JsonNode created = client.post(ADMIN, ADD, body).ok().data();

            assertThat(created.get("type").asText()).isEqualTo("ADD");
            assertThat(created.get("status").asText()).isEqualTo("PENDING_QUALIFICATION");
            assertThat(created.get("withdrawable").asBoolean()).as("资格审核出结论以前不能撤回").isFalse();
            assertThat(texts(created.get("categories"), "categoryCode")).containsExactly(code);
            String applicationNo = created.get("applicationNo").asText();
            Map<String, Object> application = admin.queryForMap("SELECT type, status, enterprise_id FROM "
                    + "qualification_application WHERE application_no = ?", applicationNo);
            assertThat(application).containsEntry("type", "CHANGE").containsEntry("status", "PENDING_FIRST")
                    .containsEntry("enterprise_id", JIA);
            assertThat(admin.queryForObject("SELECT application_id FROM scope_change WHERE change_id = ?",
                    Long.class, created.get("changeId").asLong())).isNotNull();
            assertThat(notifications.of(NotifyEvent.OP_PENDING_REVIEW)).as("通知运营有新的资格初审").hasSize(1);
            assertThat(audit.of(AuditAction.VISIBLE_SCOPE_CHANGE).stream()
                    .filter(row -> row.outcome() == AuditOutcome.SUCCESS)).hasSize(1);

            client.post(ADMIN, CHANGES + "/" + created.get("changeId").asText() + "/withdraw", null)
                    .as("待资格审核的不能撤回").denied(409, 3911);
            client.post(ADMIN, ADD, addBody(category, true)).as("这个大类已经有一张没办完的").denied(409, 3916);
        } finally {
            deleteRows();
        }
        assertThat(registeredCodes()).containsExactly(CONSTRUCTION, HOT_ROLLED);
        assertThat(seedRows()).as("种子脚本写的行一行没动").isEqualTo(before);
    }

    @Test
    void 申请增加_各种不行的_什么都没写进去() {
        JsonNode category = anotherSteelCategory();
        String code = category.get("categoryCode").asText();
        String product = category.get("products").get(0).get("productId").asText();

        client.post(ADMIN, ADD, addBody(category, false)).as("没有勾选承诺").denied(400, 3760);
        Map<String, Object> registered = new LinkedHashMap<>();
        registered.put("categories", List.of(Map.of("categoryCode", HOT_ROLLED, "productIds", List.of("700201"))));
        registered.put("materials", List.of(Map.of("materialId", upload(), "itemId", "7", "categoryCode",
                HOT_ROLLED)));
        registered.put("committed", true);
        client.post(ADMIN, ADD, registered).as("已经登记着的大类").denied(400, 3917);
        Map<String, Object> noProof = new LinkedHashMap<>();
        noProof.put("categories", List.of(Map.of("categoryCode", code, "productIds", List.of(product))));
        noProof.put("materials", List.of());
        noProof.put("committed", true);
        client.post(ADMIN, ADD, noProof).as("没有这个大类的自产证明").denied(400, 3757);
        Map<String, Object> noCommit = new LinkedHashMap<>(noProof);
        noCommit.remove("committed");
        client.post(ADMIN, ADD, noCommit).as("没带承诺这一项").denied(400, 2002);

        assertThat(rows("scope_change")).isZero();
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM qualification_application WHERE enterprise_id = ? "
                + "AND type = 'CHANGE'", Integer.class, JIA)).isZero();
    }
}
