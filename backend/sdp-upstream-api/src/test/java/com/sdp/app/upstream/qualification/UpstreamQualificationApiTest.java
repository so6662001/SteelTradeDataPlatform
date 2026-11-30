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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;

/**
 * 厂家自己的四个接口（本企业的资格、可选项、上传材料、提交）和资格前置，在真的应用上走真的 HTTP：
 * 真的启动类和 application.yml、替身登录、业务库里正式的表、品类树、这个应用自己的数据库账号（表级授权对不对在这里见分晓）。
 * 审计和通知是放在内存里的替身；企业认证、对象存储用端口的本地替身。
 *
 * <p>企业只能从登录态来，替身登录的账号又固定在种子企业上。种子企业各家的资格是种子脚本给的
 * （deploy/seed/tidb/40-mill-qualification.sql：9200001 已通过，9200004 待初审，9200005 已驳回），这个测试只读它们，
 * 不改、不删。要写的地方（提交、驳回以后重新申请、资格前置的各种状态）都用 up3_admin 所在的 9200003：种子里这家没有申请过，
 * 在资格的九张表里一行都没有，每个测试开头和全部结束时把它在这些表里的行删干净。唯一写到 9200001 名下的是
 * “别的企业上传的材料”那一份，清理时按材料标识避开种子的行。应用的账号对这些表没有删除的权限，删除用测试环境的管理员账号。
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
    private static final String SCOPE = "/api/upstream/it-qualification-gate/scope";

    /** 9200001 的购买主体（种子里是单体）。集团并集的测试往它下面挂关联企业，挂的行测试里写、测试里删。 */
    private static final long JIA_BUYER = 9_300_001L;
    /** 集团并集的测试用的关联企业、它们的资格和归并关系的标识，都在 S 线专用的一段里（9600201 至 9600299）。 */
    private static final long GROUP_FIRST = 9_600_201L;
    private static final long GROUP_LAST = 9_600_299L;

    /** up_ 开头的五个账号所在的企业。种子里已通过，这个测试不动它的种子行。 */
    private static final long JIA = 9_200_001L;
    /** up3_admin 所在的企业。种子里没有申请过，这个测试写的都是它的行。 */
    private static final long BING = 9_200_003L;
    /** 种子行的标识都在这一段里，清理自己写的行时避开。 */
    private static final long SEED_FIRST = SeedScripts.MILL_QUALIFICATION_FIRST_ID;
    private static final long SEED_LAST = SeedScripts.MILL_QUALIFICATION_LAST_ID;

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
        SeedScripts.ensure(SeedScripts.MILL_QUALIFICATION, sql -> admin.update(sql));
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
        notifications.clear();
    }

    /** 只删这个测试自己写的行：9200003 的全部（种子里它没有行），和 9200001 名下不是种子的材料。 */
    @AfterAll
    void deleteRows() {
        for (String table : List.of("qualification_application_category", "qualification_application_material")) {
            admin.update("DELETE FROM " + table + " WHERE application_id IN "
                    + "(SELECT application_id FROM qualification_application WHERE enterprise_id = ?)", BING);
        }
        for (String table : List.of("qualification_application_brand", "qualification_material",
                "qualification_review", "qualification_category", "qualification_application",
                "mill_qualification")) {
            admin.update("DELETE FROM " + table + " WHERE enterprise_id = ?", BING);
        }
        admin.update("DELETE FROM qualification_material WHERE enterprise_id = ? AND material_id NOT BETWEEN ? AND ?",
                JIA, SEED_FIRST, SEED_LAST);
        admin.update("DELETE FROM buyer_member WHERE member_id BETWEEN ? AND ?", GROUP_FIRST, GROUP_LAST);
        admin.update("DELETE FROM qualification_category WHERE enterprise_id BETWEEN ? AND ?", GROUP_FIRST, GROUP_LAST);
        admin.update("DELETE FROM mill_qualification WHERE enterprise_id BETWEEN ? AND ?", GROUP_FIRST, GROUP_LAST);
    }

    /** 给 9200001 的购买主体挂一家关联企业。memberStatus 是归并关系的状态。 */
    private void affiliate(long enterpriseId, String memberStatus) {
        boolean open = memberStatus.equals("ACTIVE") || memberStatus.equals("PENDING_REVIEW");
        admin.update("INSERT INTO buyer_member (member_id, buyer_id, enterprise_id, member_role, basis, note, status, "
                + "open_marker, registered_by, registered_at, reviewed_by, reviewed_at, updated_at) "
                + "VALUES (?, ?, ?, 'AFFILIATED_MILL', 'EQUITY', 'T-M1-08 接口测试', ?, ?, 9100031, NOW(3), ?, ?, NOW(3))",
                enterpriseId + 50, JIA_BUYER, enterpriseId, memberStatus, open ? 1 : null,
                memberStatus.equals("PENDING_REVIEW") ? null : 9_100_036L,
                memberStatus.equals("PENDING_REVIEW") ? null : java.sql.Timestamp.from(java.time.Instant.now()));
    }

    /** 给一家关联企业直接写一份资格和登记的大类（不走申请，这里只看可见范围怎么算）。 */
    private void qualify(long enterpriseId, String status, String categoryCode, String categoryValidTo) {
        admin.update("INSERT IGNORE INTO mill_qualification (qualification_id, enterprise_id, enterprise_name, status, "
                + "status_version, has_steel, has_non_steel, valid_from, valid_to, current_application_id, "
                + "status_changed_at, created_at, updated_at) VALUES (?, ?, ?, ?, 1, 1, 0, '2026-01-01', '2099-12-31', ?, "
                + "NOW(3), NOW(3), NOW(3))", enterpriseId + 20, enterpriseId, "接口测试集团成员" + enterpriseId, status,
                enterpriseId + 40);
        admin.update("INSERT INTO qualification_category (qualification_id, category_code, enterprise_id, steel, "
                + "product_ids, status, valid_from, valid_to, source_application_id, created_at, updated_at) "
                + "VALUES (?, ?, ?, 1, '700101', 'ACTIVE', '2026-01-01', ?, ?, NOW(3), NOW(3))", enterpriseId + 20,
                categoryCode, enterpriseId, categoryValidTo, enterpriseId + 40);
    }

    /** 种子企业在资格八张表里的全部行，按表、按主键排好。用来核对“这个测试没有动种子行”。 */
    private Map<String, List<Map<String, Object>>> seedRows() {
        Map<String, List<Map<String, Object>>> rows = new LinkedHashMap<>();
        rows.put("mill_qualification", admin.queryForList("SELECT * FROM mill_qualification "
                + "WHERE qualification_id BETWEEN ? AND ? ORDER BY qualification_id", SEED_FIRST,
                SEED_LAST));
        rows.put("qualification_application", admin.queryForList("SELECT * FROM qualification_application "
                + "WHERE application_id BETWEEN ? AND ? ORDER BY application_id", SEED_FIRST,
                SEED_LAST));
        rows.put("qualification_application_category", admin.queryForList(
                "SELECT * FROM qualification_application_category WHERE application_id BETWEEN ? AND ? "
                        + "ORDER BY application_id, submit_seq, category_code", SEED_FIRST,
                SEED_LAST));
        rows.put("qualification_application_brand", admin.queryForList("SELECT * FROM qualification_application_brand "
                + "WHERE brand_id BETWEEN ? AND ? ORDER BY brand_id", SEED_FIRST,
                SEED_LAST));
        rows.put("qualification_material", admin.queryForList("SELECT * FROM qualification_material "
                + "WHERE material_id BETWEEN ? AND ? ORDER BY material_id", SEED_FIRST,
                SEED_LAST));
        rows.put("qualification_application_material", admin.queryForList(
                "SELECT * FROM qualification_application_material WHERE application_id BETWEEN ? AND ? "
                        + "ORDER BY application_id, submit_seq, material_id", SEED_FIRST,
                SEED_LAST));
        rows.put("qualification_category", admin.queryForList("SELECT * FROM qualification_category "
                + "WHERE qualification_id BETWEEN ? AND ? ORDER BY qualification_id, category_code",
                SEED_FIRST, SEED_LAST));
        rows.put("qualification_review", admin.queryForList("SELECT * FROM qualification_review "
                + "WHERE record_id BETWEEN ? AND ? ORDER BY record_id", SEED_FIRST,
                SEED_LAST));
        return rows;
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
        Map<String, List<Map<String, Object>>> before = seedRows();
        JsonNode mine = client.get(account, MINE).ok().data();
        assertThat(mine.get("status").asText()).as("这几个账号在 9200001，种子里已通过").isEqualTo("APPROVED");
        client.get(account, OPTIONS).ok();

        client.post(account, MATERIALS, file("证明.pdf", "application/pdf", PDF)).denied(403, 1102);
        client.post(account, SUBMIT, Map.of("categories", List.of(Map.of("categoryCode", "X")), "committed", true))
                .denied(403, 1102);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM qualification_material WHERE enterprise_id = ? "
                + "AND material_id NOT BETWEEN ? AND ?", Long.class, JIA, SEED_FIRST,
                SEED_LAST)).as("没有多出材料").isZero();
        assertThat(seedRows()).as("种子行一行没动").isEqualTo(before);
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
        Map<String, List<Map<String, Object>>> seedBefore = seedRows();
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
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM mill_qualification WHERE enterprise_id <> ? "
                + "AND qualification_id NOT BETWEEN ? AND ?", Long.class, BING, SEED_FIRST,
                SEED_LAST)).as("别的企业没有多出资格").isZero();
        assertThat(seedRows()).as("别的企业的资格、申请一行没动").isEqualTo(seedBefore);

        // 再看一次是同一份；别的企业看不到它，看到的是各自的
        assertThat(client.get("up3_admin", MINE).ok().data().get("application")).isEqualTo(application);
        for (String other : List.of("up_admin", "up4_admin")) {
            JsonNode theirs = client.get(other, MINE).ok().data();
            assertThat(theirs.get("qualificationId").asText()).as(other).isNotEqualTo(mine.get("qualificationId").asText());
            assertThat(theirs.get("application").get("applicationId").asText()).as(other)
                    .isNotEqualTo(application.get("applicationId").asText());
            assertThat(texts(theirs.get("application").get("brands"), "name")).as(other).doesNotContain("接口测试牌");
        }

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
        client.get("up3_admin", GATED).as("没有申请过").denied(403, 3750);
        client.get("up4_admin", GATED).as("种子里待初审").denied(403, 3750);
        client.get("up5_admin", GATED).as("种子里已驳回").denied(403, 3750);

        for (String account : List.of("up3_admin", "up4_admin", "up5_admin")) {
            client.get(account, MINE).ok();
            client.get(account, OPTIONS).ok();
        }

        client.post("up3_admin", SUBMIT, fullBody("up3_admin")).ok();
        client.get("up3_admin", GATED).as("提交了、还在审核的也不行").denied(403, 3750);
    }

    @Test
    void 资格已通过并且在有效期内才放行_暂停撤销到期过期都拒绝_只看本企业的() {
        client.post("up3_admin", SUBMIT, fullBody("up3_admin")).ok();

        decided(BING, "APPROVED", "2099-12-31");
        JsonNode data = client.get("up3_admin", GATED).ok().data();
        assertThat(data.get("dataOfEnterprise").asText()).isEqualTo(Long.toString(BING));
        client.get("up4_admin", GATED).as("别的企业有资格不算数").denied(403, 3750);

        decided(BING, "APPROVED", "2020-01-01");
        client.get("up3_admin", GATED).as("状态还是已通过，但过了有效期").denied(403, 3750);
        for (String status : List.of("SUSPENDED", "EXPIRED", "REVOKED", "REJECTED", "SUPPLEMENT", "PENDING_SECOND")) {
            decided(BING, status, "2099-12-31");
            client.get("up3_admin", GATED).as(status).denied(403, 3750);
        }
        client.get(null, GATED).as("没有登录的先报没有登录").denied(401, 1101);
    }

    // ---------------------------------------------------------------- 种子企业的资格

    @Test
    void 种子里已通过的企业_有权限的角色过得了资格前置_看到登记的大类品牌和三条记录() {
        for (String account : List.of("up_admin", "up_analyst", "up_readonly", "up2_admin")) {
            JsonNode data = client.get(account, GATED).as(account).ok().data();
            assertThat(data.get("dataOfEnterprise").asText()).isEqualTo(account.equals("up2_admin") ? "9200002"
                    : Long.toString(JIA));
        }
        client.get("up_finance", GATED).as("有资格也还要有功能权限").denied(403, 1102);

        JsonNode jia = client.get("up_admin", MINE).ok().data();
        assertThat(jia.get("status").asText()).isEqualTo("APPROVED");
        assertThat(jia.get("canSubmit").asBoolean()).as("离到期还远，不能提交到期复核").isFalse();
        assertThat(jia.get("hasSteel").asBoolean()).isTrue();
        assertThat(jia.get("hasNonSteel").asBoolean()).isFalse();
        assertThat(jia.get("validTo").asText()).isEqualTo("2031-12-31");
        assertThat(texts(jia.get("categories"), "categoryCode"))
                .containsExactlyInAnyOrder("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        for (JsonNode category : jia.get("categories")) {
            String name = admin.queryForObject("SELECT name FROM md_category WHERE category_code = ?", String.class,
                    category.get("categoryCode").asText());
            assertThat(category.get("name").asText()).as("大类的名称取自品类树").isEqualTo(name);
            assertThat(category.get("products")).isNotEmpty();
            for (JsonNode product : category.get("products")) {
                assertThat(product.get("name").asText()).as("品名取自品类树").isEqualTo(admin.queryForObject(
                        "SELECT name FROM md_product WHERE product_id = ?", String.class,
                        Long.parseLong(product.get("productId").asText())));
            }
        }
        assertThat(texts(jia.get("brands"), "name")).containsExactly("虚构甲钢");
        assertThat(jia.get("brands").get(0).get("registered").asBoolean()).isTrue();
        assertThat(jia.get("application").get("status").asText()).isEqualTo("APPROVED");
        assertThat(jia.get("application").get("materials")).hasSize(5);
        assertThat(texts(jia.get("records"), "step")).containsExactly("SECOND_REVIEW", "FIRST_REVIEW", "SUBMIT");

        JsonNode yi = client.get("up2_admin", MINE).ok().data();
        assertThat(yi.get("hasSteel").asBoolean()).isFalse();
        assertThat(yi.get("hasNonSteel").asBoolean()).isTrue();
        assertThat(texts(yi.get("categories"), "categoryCode")).containsExactly("AUX_MATERIAL");
    }

    @Test
    void 种子里待初审和已驳回的企业_看到自己的申请_驳回的看得到理由可以重新申请() {
        JsonNode ding = client.get("up4_admin", MINE).ok().data();
        assertThat(ding.get("status").asText()).isEqualTo("PENDING_FIRST");
        assertThat(ding.get("canSubmit").asBoolean()).isFalse();
        assertThat(ding.get("categories")).isEmpty();
        assertThat(ding.get("application").get("status").asText()).isEqualTo("PENDING_FIRST");
        assertThat(ding.get("application").get("materials")).hasSize(4);
        assertThat(texts(ding.get("records"), "step")).containsExactly("SUBMIT");

        JsonNode wu = client.get("up5_admin", MINE).ok().data();
        assertThat(wu.get("status").asText()).isEqualTo("REJECTED");
        assertThat(wu.get("canSubmit").asBoolean()).isTrue();
        assertThat(wu.get("submitKind").asText()).isEqualTo("REAPPLY");
        assertThat(wu.get("statusNote").asText()).contains("经营范围");
        assertThat(wu.get("application").get("reviewNote").asText()).isEqualTo(wu.get("statusNote").asText());
        assertThat(texts(wu.get("records"), "step")).containsExactly("FIRST_REVIEW", "SUBMIT");
    }

    // ---------------------------------------------------------------- 集团的可见范围

    @Test
    void 可见范围_集团里别的成员企业的有效资格大类算进来_没生效的归并和无效的资格不算_别的集团不受影响() {
        assertThat(texts(client.get("up_admin", SCOPE).ok().data().get("categoryCodes"), null))
                .as("还没有关联企业时只有自己的").containsExactlyInAnyOrder("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");

        long member = GROUP_FIRST;
        affiliate(member, "ACTIVE");
        qualify(member, "APPROVED", "PIPE", "2099-12-31");
        qualify(member, "APPROVED", "CONSTRUCTION_STEEL", "2099-12-31");
        qualify(member, "APPROVED", "SECTION_STEEL", "2020-12-31");
        long suspended = GROUP_FIRST + 1;
        affiliate(suspended, "ACTIVE");
        qualify(suspended, "SUSPENDED", "MEDIUM_PLATE", "2099-12-31");
        long pending = GROUP_FIRST + 2;
        affiliate(pending, "PENDING_REVIEW");
        qualify(pending, "APPROVED", "SPECIAL_STEEL", "2099-12-31");
        long removed = GROUP_FIRST + 3;
        affiliate(removed, "REMOVED");
        qualify(removed, "APPROVED", "STAINLESS_STEEL", "2099-12-31");
        long outsider = GROUP_FIRST + 4;
        qualify(outsider, "APPROVED", "COLD_ROLLED_COATED", "2099-12-31");

        for (String account : List.of("up_admin", "up_analyst", "up_readonly")) {
            assertThat(texts(client.get(account, SCOPE).ok().data().get("categoryCodes"), null))
                    .as("%s：自己的两个大类，加上已生效的关联企业有效的管材；同一个大类只算一次；过了有效期的大类、"
                            + "暂停的资格、待复核和已解除的归并、不在集团里的企业都不算", account)
                    .containsExactlyInAnyOrder("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "PIPE");
        }
        assertThat(texts(client.get("up2_admin", SCOPE).ok().data().get("categoryCodes"), null))
                .as("别的购买主体不受影响").containsExactly("AUX_MATERIAL");
        JsonNode mine = client.get("up_admin", MINE).ok().data();
        assertThat(texts(mine.get("categories"), "categoryCode")).as("“我的资格”里登记的还是企业自己的大类")
                .containsExactlyInAnyOrder("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");

        admin.update("UPDATE buyer_member SET status = 'REMOVED', open_marker = NULL WHERE member_id = ?", member + 50);
        assertThat(texts(client.get("up_admin", SCOPE).ok().data().get("categoryCodes"), null))
                .as("归并解除以后不再算").containsExactlyInAnyOrder("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
    }

    @Test
    void 资格前置不取并集_自己没有有效资格_集团里别的成员有也进不来() {
        // 9200004 种子里待初审。它的购买主体下挂一家有有效资格的关联企业，它还是进不了要资格的接口
        long member = GROUP_FIRST + 10;
        admin.update("INSERT INTO buyer_member (member_id, buyer_id, enterprise_id, member_role, basis, note, status, "
                + "open_marker, registered_by, registered_at, reviewed_by, reviewed_at, updated_at) "
                + "VALUES (?, 9300004, ?, 'AFFILIATED_MILL', 'EQUITY', 'T-M1-08 接口测试', 'ACTIVE', 1, 9100031, NOW(3), "
                + "9100036, NOW(3), NOW(3))", member + 50, member);
        qualify(member, "APPROVED", "PIPE", "2099-12-31");

        client.get("up4_admin", SCOPE).denied(403, 3750);
        client.get("up4_admin", GATED).denied(403, 3750);
    }
}
