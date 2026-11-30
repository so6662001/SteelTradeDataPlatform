package com.sdp.app.upstream.qualification;

import static com.sdp.app.upstream.qualification.QualificationApiClient.fieldNames;
import static com.sdp.app.upstream.qualification.QualificationApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.upstream.UpstreamApiApplication;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;

/**
 * 厂家自己的四个接口（本企业的资格、可选项、上传材料、提交）和资格前置，在真的应用上走真的 HTTP：
 * 真的启动类和 application.yml、替身登录、业务库里正式的表、品类树、这个应用自己的数据库账号（表级授权对不对在这里见分晓）。
 * 审计和通知是放在内存里的替身；企业认证、对象存储用端口的本地替身。
 *
 * <p>企业只能从登录态来，替身登录的账号又固定在种子企业上，所以这个测试写的资格、申请、材料是两家种子企业的
 * （up_ 开头的在 9200001，up3_admin 在 9200003）。这两家在资格的九张表里本来没有行；每个测试开头和全部结束时
 * 把这两家在这些表里的行删干净，跑完不留数据。应用的账号对这些表没有删除的权限，删除用测试环境的管理员账号。
 */
@SpringBootTest(classes = UpstreamApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "sdp.ports.object-storage.provider=stub",
                "sdp.ports.enterprise-certification.provider=stub",
                "sdp.ports.enterprise-certification.stub.enterprises[0].enterprise-id=9200001",
                "sdp.ports.enterprise-certification.stub.enterprises[0].name=虚构甲钢铁有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[0].credit-code=91T000000009200001",
                "sdp.ports.enterprise-certification.stub.enterprises[1].enterprise-id=9200003",
                "sdp.ports.enterprise-certification.stub.enterprises[1].name=虚构丙建材有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[1].credit-code=91T000000009200003"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class, QualificationGateProbeController.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UpstreamQualificationApiTest {

    private static final String MINE = "/api/upstream/qualification";
    private static final String OPTIONS = "/api/upstream/qualification/options";
    private static final String MATERIALS = "/api/upstream/qualification/materials";
    private static final String SUBMIT = "/api/upstream/qualification/submit";
    private static final String GATED = "/api/upstream/it-qualification-gate/data";

    /** up_ 开头的五个账号所在的企业。 */
    private static final long JIA = 9_200_001L;
    /** up3_admin 所在的企业。 */
    private static final long BING = 9_200_003L;

    private static final byte[] PDF = "%PDF-1.4\n% 测试用的证明材料\n".getBytes(StandardCharsets.UTF_8);

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notifications;

    private JdbcTemplate admin;
    private QualificationApiClient client;

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
        client = new QualificationApiClient(port);
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
        notifications.clear();
    }

    @AfterAll
    void deleteRows() {
        for (String table : List.of("qualification_application_category", "qualification_application_material")) {
            admin.update("DELETE FROM " + table + " WHERE application_id IN "
                    + "(SELECT application_id FROM qualification_application WHERE enterprise_id IN (?, ?))", JIA, BING);
        }
        for (String table : List.of("qualification_application_brand", "qualification_material",
                "qualification_review", "qualification_category", "qualification_application",
                "mill_qualification")) {
            admin.update("DELETE FROM " + table + " WHERE enterprise_id IN (?, ?)", JIA, BING);
        }
    }

    // ---------------------------------------------------------------- 辅助

    private static Map<String, Object> file(String name, String type, byte[] content) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fileName", name);
        body.put("contentType", type);
        body.put("contentBase64", Base64.getEncoder().encodeToString(content));
        return body;
    }

    private String upload(String account) {
        return client.post(account, MATERIALS, file("证明.pdf", "application/pdf", PDF)).ok().data()
                .get("materialId").asText();
    }

    /** 品类树里第一个启用的、有品名的钢材大类。 */
    private JsonNode steelCategory(String account) {
        for (JsonNode category : client.get(account, OPTIONS).ok().data().get("categories")) {
            if (category.get("steel").asBoolean() && category.get("products").size() > 0) {
                return category;
            }
        }
        throw new AssertionError("品类树里没有带品名的钢材大类");
    }

    private static Map<String, Object> material(String materialId, String itemId, String categoryCode) {
        Map<String, Object> material = new LinkedHashMap<>();
        material.put("materialId", materialId);
        material.put("itemId", itemId);
        if (categoryCode != null) {
            material.put("categoryCode", categoryCode);
        }
        return material;
    }

    /** 一份齐全的申报：一个钢材大类、一个品牌、营业执照、生产能力的证明、品牌的证明、这个大类的质量证明书。 */
    private Map<String, Object> fullBody(String account) {
        JsonNode category = steelCategory(account);
        String code = category.get("categoryCode").asText();
        List<Map<String, Object>> materials = new ArrayList<>();
        materials.add(material(upload(account), "1", null));
        materials.add(material(upload(account), "2", null));
        materials.add(material(upload(account), "5", null));
        materials.add(material(upload(account), "7", code));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categories", List.of(Map.of("categoryCode", code,
                "productIds", List.of(category.get("products").get(0).get("productId").asText()))));
        body.put("brands", List.of(Map.of("name", "接口测试牌", "categoryCodes", List.of(code),
                "proofType", "TRADEMARK_CERTIFICATE", "aliases", List.of())));
        body.put("materials", materials);
        body.put("affiliates", List.of("虚构丙建材集团有限公司"));
        body.put("committed", true);
        return body;
    }

    private Map<String, Object> row(long enterpriseId) {
        return admin.queryForMap("SELECT * FROM mill_qualification WHERE enterprise_id = ?", enterpriseId);
    }

    /** 模拟运营下了结论：审核在业务后台做，这个应用里没有那个接口。 */
    private void decided(long enterpriseId, String status, String validTo) {
        assertThat(admin.update("UPDATE mill_qualification SET status = ?, valid_from = '2026-01-01', valid_to = ?, "
                + "has_steel = 1, status_version = status_version + 1, status_changed_at = NOW(3), "
                + "updated_at = NOW(3) WHERE enterprise_id = ?", status, validTo, enterpriseId)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 登录、权限

    @ParameterizedTest
    @ValueSource(strings = {MINE, OPTIONS})
    void 没有登录_1101(String path) {
        client.get(null, path).denied(401, 1101);
    }

    @Test
    void 下游的人和运营进不来_1102() {
        client.get("dn_admin", MINE).denied(403, 1102);
        client.get("op_operator", OPTIONS).denied(403, 1102);
        client.post("dn_admin", SUBMIT, Map.of("categories", List.of(), "committed", true)).denied(403, 1102);
    }

    @ParameterizedTest
    @ValueSource(strings = {"up_analyst", "up_readonly", "up_finance", "up_channel"})
    void 企业管理员以外的角色_能看_不能上传不能提交(String account) {
        JsonNode mine = client.get(account, MINE).ok().data();
        assertThat(mine.get("status").asText()).isEqualTo("NONE");
        client.get(account, OPTIONS).ok();

        client.post(account, MATERIALS, file("证明.pdf", "application/pdf", PDF)).denied(403, 1102);
        client.post(account, SUBMIT, Map.of("categories", List.of(Map.of("categoryCode", "X")), "committed", true))
                .denied(403, 1102);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM qualification_material WHERE enterprise_id = ?",
                Long.class, JIA)).isZero();
    }

    // ---------------------------------------------------------------- 看

    @Test
    void 没申请过_状态是未申请_可以提交() {
        JsonNode mine = client.get("up3_admin", MINE).ok().data();

        assertThat(fieldNames(mine)).containsExactly("status", "canSubmit", "submitKind", "hasSteel", "hasNonSteel",
                "remindDays", "affiliates", "categories", "brands", "records");
        assertThat(mine.get("status").asText()).isEqualTo("NONE");
        assertThat(mine.get("canSubmit").asBoolean()).isTrue();
        assertThat(mine.get("submitKind").asText()).isEqualTo("FIRST");
        assertThat(texts(mine.get("remindDays"), null)).containsExactly("60", "30", "7");
        assertThat(mine.get("categories")).isEmpty();
        assertThat(mine.get("records")).isEmpty();
    }

    @Test
    void 可选项_大类和品名来自品类树_材料清单八项_带上传的限制() {
        JsonNode options = client.get("up3_admin", OPTIONS).ok().data();

        assertThat(fieldNames(options)).containsExactly("categories", "items", "materialMaxBytes",
                "materialContentTypes");
        List<String> codes = admin.queryForList(
                "SELECT category_code FROM md_category WHERE status = 'ENABLED' ORDER BY sort_no, category_id",
                String.class);
        assertThat(texts(options.get("categories"), "categoryCode")).as("就是品类树里启用的大类")
                .containsExactlyInAnyOrderElementsOf(codes);
        JsonNode category = steelCategory("up3_admin");
        assertThat(fieldNames(category)).containsExactly("categoryCode", "name", "steel", "accepted", "products");
        assertThat(fieldNames(category.get("products").get(0))).containsExactly("productId", "name", "enabled");
        assertThat(admin.queryForObject("SELECT name FROM md_product WHERE product_id = ?", String.class,
                Long.parseLong(category.get("products").get(0).get("productId").asText())))
                .isEqualTo(category.get("products").get(0).get("name").asText());

        assertThat(texts(options.get("items"), "itemId")).containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
        assertThat(fieldNames(options.get("items").get(0))).containsExactly("itemId", "scope", "name", "checkPoint",
                "requirement", "enabled", "sortNo", "rowVersion");
        assertThat(options.get("items").get(1).get("groupName").asText()).isEqualTo("生产能力的证明");
        assertThat(options.get("materialMaxBytes").asLong()).isEqualTo(10L * 1024 * 1024);
        assertThat(texts(options.get("materialContentTypes"), null)).containsExactly("application/pdf",
                "image/jpeg", "image/png");
    }

    // ---------------------------------------------------------------- 上传

    @Test
    void 上传_拿到材料标识_企业和上传人取登录态() {
        JsonNode file = client.post("up3_admin", MATERIALS, file("营业执照.pdf", "application/pdf", PDF)).ok().data();

        assertThat(fieldNames(file)).containsExactly("materialId", "fileName", "contentType", "sizeBytes",
                "uploadedAt");
        assertThat(file.get("fileName").asText()).isEqualTo("营业执照.pdf");
        assertThat(file.get("sizeBytes").asLong()).isEqualTo(PDF.length);
        Map<String, Object> row = admin.queryForMap("SELECT * FROM qualification_material WHERE material_id = ?",
                Long.parseLong(file.get("materialId").asText()));
        assertThat(((Number) row.get("enterprise_id")).longValue()).isEqualTo(BING);
        assertThat(((Number) row.get("uploaded_by")).longValue()).isEqualTo(9_100_007L);
    }

    @Test
    void 上传_不是Base64的_类型不让传的_内容和类型对不上的_都拒绝() {
        Map<String, Object> broken = file("a.pdf", "application/pdf", PDF);
        broken.put("contentBase64", "不是 Base64 !!!");
        client.post("up3_admin", MATERIALS, broken).denied(400, 2003);
        client.post("up3_admin", MATERIALS, file("a.exe", "application/octet-stream", PDF)).denied(400, 3767);
        client.post("up3_admin", MATERIALS, file("a.png", "image/png", PDF)).denied(400, 3767);
        client.post("up3_admin", MATERIALS, Map.of("fileName", "a.pdf", "contentType", "application/pdf"))
                .denied(400, 2002);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM qualification_material WHERE enterprise_id = ?",
                Long.class, BING)).isZero();
    }

    // ---------------------------------------------------------------- 提交

    @Test
    void 提交_进入待初审_企业和提交人取登录态_名称取企业认证_通知运营_留痕() {
        Map<String, Object> body = fullBody("up3_admin");

        JsonNode mine = client.post("up3_admin", SUBMIT, body).ok().data();

        assertThat(mine.get("status").asText()).isEqualTo("PENDING_FIRST");
        assertThat(mine.get("canSubmit").asBoolean()).isFalse();
        assertThat(mine.has("submitKind")).isFalse();
        JsonNode application = mine.get("application");
        assertThat(fieldNames(application)).containsExactly("applicationId", "applicationNo", "type", "status",
                "hasSteel", "hasNonSteel", "submitSeq", "submittedByName", "firstSubmittedAt", "submittedAt",
                "categories", "brands", "materials", "affiliates");
        assertThat(application.get("type").asText()).isEqualTo("FIRST");
        assertThat(application.get("status").asText()).isEqualTo("PENDING_FIRST");
        assertThat(application.get("submitSeq").asInt()).isEqualTo(1);
        assertThat(application.get("hasSteel").asBoolean()).isTrue();
        assertThat(application.get("hasNonSteel").asBoolean()).isFalse();
        assertThat(fieldNames(application.get("categories").get(0))).containsExactly("categoryCode", "name", "steel",
                "accepted", "declaredProducts", "verifiedProducts");
        assertThat(application.get("categories").get(0).get("declaredProducts")).hasSize(1);
        assertThat(texts(application.get("brands"), "name")).containsExactly("接口测试牌");
        assertThat(application.get("brands").get(0).get("registered").asBoolean()).isFalse();
        assertThat(texts(application.get("materials"), "itemId")).containsExactlyInAnyOrder("1", "2", "5", "7");
        assertThat(texts(application.get("affiliates"), null)).containsExactly("虚构丙建材集团有限公司");
        assertThat(texts(mine.get("records"), "step")).containsExactly("SUBMIT");
        assertThat(fieldNames(mine.get("records").get(0))).as("企业看到的记录里没有操作人")
                .containsExactly("recordId", "step", "renewal", "fromStatus", "toStatus", "actor", "createdAt");

        Map<String, Object> row = row(BING);
        assertThat(row.get("qualification_id").toString()).isEqualTo(mine.get("qualificationId").asText());
        assertThat(row).containsEntry("enterprise_name", "虚构丙建材有限公司").containsEntry("status", "PENDING_FIRST");
        assertThat(admin.queryForObject("SELECT submitted_by FROM qualification_application WHERE enterprise_id = ?",
                Long.class, BING)).isEqualTo(9_100_007L);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM mill_qualification WHERE enterprise_id = ?",
                Long.class, JIA)).as("别的企业没有多出资格").isZero();

        // 再看一次是同一份；别的企业看不到
        assertThat(client.get("up3_admin", MINE).ok().data().get("application")).isEqualTo(application);
        assertThat(client.get("up_admin", MINE).ok().data().get("status").asText()).isEqualTo("NONE");

        assertThat(notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);
        List<Row> rows = audit.of(AuditAction.QUALIFICATION_SUBMIT);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(rows.get(1).actor().name()).isEqualTo("up3_admin");
        assertThat(rows.get(1).actor().enterpriseId()).isEqualTo(BING);
    }

    @Test
    void 待初审时不能再提交_3753() {
        client.post("up3_admin", SUBMIT, fullBody("up3_admin")).ok();

        client.post("up3_admin", SUBMIT, fullBody("up3_admin")).denied(409, 3753);

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM qualification_application WHERE enterprise_id = ?",
                Long.class, BING)).isEqualTo(1);
    }

    @Test
    void 提交_内容不对的拒绝_没有留下资格() {
        Map<String, Object> noCategory = fullBody("up3_admin");
        noCategory.put("categories", List.of());
        client.post("up3_admin", SUBMIT, noCategory).denied(400, 2002);

        Map<String, Object> notCommitted = fullBody("up3_admin");
        notCommitted.put("committed", false);
        client.post("up3_admin", SUBMIT, notCommitted).denied(400, 3760);

        Map<String, Object> unknownCategory = fullBody("up3_admin");
        unknownCategory.put("categories", List.of(Map.of("categoryCode", "NO_SUCH_CATEGORY", "productIds",
                List.of("1"))));
        client.post("up3_admin", SUBMIT, unknownCategory).denied(400, 3755);

        Map<String, Object> badId = fullBody("up3_admin");
        badId.put("materials", List.of(material("abc", "1", null)));
        client.post("up3_admin", SUBMIT, badId).denied(400, 2003);

        Map<String, Object> noMaterial = fullBody("up3_admin");
        noMaterial.put("materials", List.of());
        client.post("up3_admin", SUBMIT, noMaterial).denied(400, 3757);

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM mill_qualification WHERE enterprise_id = ?",
                Long.class, BING)).isZero();
    }

    @Test
    void 别的企业上传的材料不能拿来用_3758() {
        String foreign = upload("up_admin");
        Map<String, Object> body = fullBody("up3_admin");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> materials = new ArrayList<>((List<Map<String, Object>>) body.get("materials"));
        materials.set(0, material(foreign, "1", null));
        body.put("materials", materials);

        client.post("up3_admin", SUBMIT, body).denied(400, 3758);
    }

    @Test
    void 驳回以后可以重新申请_看得到驳回的理由() {
        client.post("up3_admin", SUBMIT, fullBody("up3_admin")).ok();
        admin.update("UPDATE mill_qualification SET status = 'REJECTED', status_note = '材料看不清', "
                + "status_version = status_version + 1 WHERE enterprise_id = ?", BING);
        admin.update("UPDATE qualification_application SET status = 'REJECTED', review_note = '材料看不清', "
                + "decided_at = NOW(3), status_version = status_version + 1 WHERE enterprise_id = ?", BING);

        JsonNode rejected = client.get("up3_admin", MINE).ok().data();
        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("submitKind").asText()).isEqualTo("REAPPLY");
        assertThat(rejected.get("statusNote").asText()).isEqualTo("材料看不清");
        assertThat(rejected.get("application").get("reviewNote").asText()).isEqualTo("材料看不清");

        JsonNode again = client.post("up3_admin", SUBMIT, fullBody("up3_admin")).ok().data();
        assertThat(again.get("status").asText()).isEqualTo("PENDING_FIRST");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM qualification_application WHERE enterprise_id = ?",
                Long.class, BING)).as("重新申请是新的一份").isEqualTo(2);
    }

    // ---------------------------------------------------------------- 资格前置

    @Test
    void 没有取得资格_别的接口一律3750_资格认证的接口照常能用() {
        client.get("up3_admin", GATED).denied(403, 3750);
        client.get("up_analyst", GATED).denied(403, 3750);

        client.get("up3_admin", MINE).ok();
        client.get("up3_admin", OPTIONS).ok();

        client.post("up3_admin", SUBMIT, fullBody("up3_admin")).ok();
        client.get("up3_admin", GATED).as("提交了、还在审核的也不行").denied(403, 3750);
    }

    @Test
    void 资格已通过并且在有效期内才放行_暂停撤销到期过期都拒绝_只看本企业的() {
        client.post("up3_admin", SUBMIT, fullBody("up3_admin")).ok();

        decided(BING, "APPROVED", "2099-12-31");
        JsonNode data = client.get("up3_admin", GATED).ok().data();
        assertThat(data.get("dataOfEnterprise").asText()).isEqualTo(Long.toString(BING));
        client.get("up_admin", GATED).as("别的企业有资格不算数").denied(403, 3750);

        decided(BING, "APPROVED", "2020-01-01");
        client.get("up3_admin", GATED).as("状态还是已通过，但过了有效期").denied(403, 3750);
        for (String status : List.of("SUSPENDED", "EXPIRED", "REVOKED", "REJECTED", "SUPPLEMENT", "PENDING_SECOND")) {
            decided(BING, status, "2099-12-31");
            client.get("up3_admin", GATED).as(status).denied(403, 3750);
        }
        client.get(null, GATED).as("没有登录的先报没有登录").denied(401, 1101);
    }
}
