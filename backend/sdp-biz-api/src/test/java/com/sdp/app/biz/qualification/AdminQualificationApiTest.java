package com.sdp.app.biz.qualification;

import static com.sdp.app.biz.qualification.QualificationApiClient.fieldNames;
import static com.sdp.app.biz.qualification.QualificationApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.qualification.BrandProofType;
import com.sdp.enterprise.qualification.QualificationApplicationService;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationSubmission;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredBrand;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.QualificationView;
import com.sdp.ports.certification.stub.StubEnterpriseCertificationPort;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import com.sdp.testsupport.seed.SeedScripts;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * 运营后台厂家资格审核的十八个接口，在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、业务库里正式的表、
 * 品类树、这个应用自己的数据库账号。审计和通知是放在内存里的替身；企业认证、对象存储用端口的本地替身。
 *
 * <p>厂家的提交在上游查询服务里做，这个应用没有那个接口，所以测试里直接调模块的服务、以那家企业管理员的身份提交。
 * 测试用的企业是 P 线专用的一段里的四家（9520201 至 9520204），正式的表里本来没有它们；每个测试开头和全部结束时
 * 把它们在资格九张表、企业档案、购买主体里的行删干净，材料清单里测试加的项（名称以“T-M1-08 接口测试”开头）也删掉。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "sdp.ports.object-storage.provider=stub",
                "sdp.ports.enterprise-certification.provider=stub",
                "sdp.ports.enterprise-certification.stub.enterprises[0].enterprise-id=9520201",
                "sdp.ports.enterprise-certification.stub.enterprises[0].name=接口测试资格甲钢铁有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[0].credit-code=91T000000009520201",
                "sdp.ports.enterprise-certification.stub.enterprises[1].enterprise-id=9520202",
                "sdp.ports.enterprise-certification.stub.enterprises[1].name=接口测试资格乙特钢有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[1].credit-code=91T000000009520202",
                "sdp.ports.enterprise-certification.stub.enterprises[1].business-scope=金属材料销售；钢材加工、配送",
                "sdp.ports.enterprise-certification.stub.enterprises[2].enterprise-id=9520203",
                "sdp.ports.enterprise-certification.stub.enterprises[2].name=接口测试资格丙紧固件有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[2].credit-code=91T000000009520203",
                "sdp.ports.enterprise-certification.stub.enterprises[3].enterprise-id=9520204",
                "sdp.ports.enterprise-certification.stub.enterprises[3].name=接口测试资格丁管业有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[3].credit-code=91T000000009520204"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminQualificationApiTest {

    private static final String APPLICATIONS = "/api/biz/admin/qualification-applications";
    private static final String QUALIFICATIONS = "/api/biz/admin/qualifications";
    private static final String RECORDS = "/api/biz/admin/qualification-records";
    private static final String OVERVIEW = "/api/biz/admin/qualification-overview";
    private static final String STATS = "/api/biz/admin/qualification-stats";
    private static final String ITEMS = "/api/biz/admin/qualification-material-items";
    private static final String ITEM_PREFIX = "T-M1-08 接口测试";

    private static final long JIA = 9_520_201L;
    private static final long YI = 9_520_202L;
    private static final long BING = 9_520_203L;
    private static final long DING = 9_520_204L;
    private static final List<Long> ENTERPRISES = List.of(JIA, YI, BING, DING);
    private static final String IN_ENTERPRISES = "(9520201, 9520202, 9520203, 9520204)";

    /** 会话那个测试给种子企业 9200003（种子里没有申请过）临时写的一份资格，标识在 S 线专用的一段里，测试里写、测试里删。 */
    private static final long SESSION_ENTERPRISE = 9_200_003L;
    private static final long SESSION_QUALIFICATION = 9_600_101L;

    /**
     * 品牌关联那个测试往品牌字典里写的一个生产厂家、四个品牌和它们适用的大类、名称别名，标识在 S 线专用的一段里
     * （9600501 至 9600599），测试里写、测试里删。
     */
    private static final long DICT_MILL = 9_600_501L;
    private static final long DICT_JIA = 9_600_511L;
    private static final long DICT_ALIAS_ONLY = 9_600_512L;
    private static final long DICT_OTHER_CATEGORY = 9_600_513L;
    private static final long DICT_OWNED = 9_600_514L;
    private static final long DICT_OWNER = 9_600_598L;

    /** 能审的两个账号：运营、超级管理员。 */
    private static final String FIRST = "op_operator";
    private static final String SECOND = "op_super";

    private static final byte[] PDF = "%PDF-1.4\n% 测试用的证明材料\n".getBytes(StandardCharsets.UTF_8);

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notifications;

    @Autowired
    private QualificationApplicationService mills;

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
            admin.update("DELETE FROM " + table + " WHERE application_id IN (SELECT application_id FROM "
                    + "qualification_application WHERE enterprise_id IN " + IN_ENTERPRISES + ")");
        }
        for (String table : List.of("qualification_application_brand", "qualification_material",
                "qualification_review", "qualification_category", "qualification_application",
                "mill_qualification", "enterprise")) {
            admin.update("DELETE FROM " + table + " WHERE enterprise_id IN " + IN_ENTERPRISES);
        }
        admin.update("DELETE FROM buyer_member WHERE buyer_id IN (SELECT buyer_id FROM buyer "
                + "WHERE principal_enterprise_id IN " + IN_ENTERPRISES + ")");
        admin.update("DELETE FROM buyer WHERE principal_enterprise_id IN " + IN_ENTERPRISES);
        admin.update("DELETE FROM qualification_material_item WHERE name LIKE ?", ITEM_PREFIX + "%");
        for (String table : List.of("md_brand_alias", "md_brand_category", "md_brand")) {
            admin.update("DELETE FROM " + table + " WHERE brand_id BETWEEN 9600511 AND 9600599");
        }
        admin.update("DELETE FROM md_mill WHERE mill_id = ?", DICT_MILL);
        admin.update("DELETE FROM md_material_change_log WHERE object_type = 'BRAND' AND object_id IN "
                + "('9600511', '9600512', '9600513', '9600514')");
    }

    // ---------------------------------------------------------------- 辅助

    private static <T> T asMill(long enterpriseId, java.util.function.Supplier<T> work) {
        RequestContext.setCurrentUser(new CurrentUser(enterpriseId * 10 + 3, enterpriseId, PortalSide.UPSTREAM,
                Set.of(Role.UP_ADMIN.code()), "up-admin-" + enterpriseId, "接口测试的企业管理员"));
        try {
            return work.get();
        } finally {
            RequestContext.clear();
        }
    }

    /** 这家企业以企业管理员的身份提交一份齐全的申报：一个大类（钢材或非钢材）、一个品牌、各项材料。返回申请标识。 */
    private String submit(long enterpriseId, boolean steel) {
        return asMill(enterpriseId, () -> {
            CategoryOption category = mills.options().categories().stream()
                    .filter(option -> option.steel() == steel && option.accepted() && !option.products().isEmpty())
                    .findFirst().orElseThrow(() -> new AssertionError("品类树里没有合适的大类"));
            List<DeclaredMaterial> materials = new ArrayList<>();
            for (long item : new long[] {1, 2, 5}) {
                materials.add(new DeclaredMaterial(upload(), item, null));
            }
            materials.add(new DeclaredMaterial(upload(), steel ? 7 : 8, category.code()));
            QualificationView view = mills.submit(new QualificationSubmission(
                    List.of(new DeclaredCategory(category.code(), List.of(category.products().get(0).productId()))),
                    List.of(new DeclaredBrand("接口测试牌" + enterpriseId, List.of(category.code()),
                            BrandProofType.TRADEMARK_CERTIFICATE, List.of())),
                    materials, List.of("接口测试关联企业" + enterpriseId), true));
            return Long.toString(view.application().application().applicationId());
        });
    }

    private long upload() {
        return mills.upload("证明.pdf", "application/pdf", PDF).materialId();
    }

    private static String application(String applicationId) {
        return APPLICATIONS + "/" + applicationId;
    }

    /** 初审通过要填的全套内容，照详情里申报的来：材料都相符、四项都满足、大类都登记、品牌都关联。 */
    private Map<String, Object> passBody(String applicationId, String validTo) {
        JsonNode detail = client.get(FIRST, application(applicationId)).ok().data().get("application");
        List<Map<String, Object>> checks = new ArrayList<>();
        for (String check : List.of("CAPACITY", "IN_SCOPE", "BRAND_OWNED", "AFFILIATES_CHECKED")) {
            checks.add(Map.of("check", check, "satisfied", true));
        }
        List<Map<String, Object>> materials = new ArrayList<>();
        detail.get("materials").forEach(material -> materials.add(Map.of(
                "materialId", material.get("materialId").asText(), "verdict", "MATCHED")));
        List<Map<String, Object>> categories = new ArrayList<>();
        detail.get("categories").forEach(category -> categories.add(Map.of(
                "categoryCode", category.get("categoryCode").asText(), "decision", "REGISTER",
                "productIds", texts(category.get("declaredProducts"), "productId"))));
        List<Map<String, Object>> brands = new ArrayList<>();
        detail.get("brands").forEach(brand -> brands.add(Map.of("brandId", brand.get("brandId").asText(),
                "link", true)));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("result", "PASS");
        body.put("basis", "材料齐全，核对相符");
        body.put("checks", checks);
        body.put("materials", materials);
        body.put("categories", categories);
        body.put("brands", brands);
        body.put("affiliates", texts(detail.get("affiliates"), null));
        body.put("validTo", validTo);
        return body;
    }

    private static String nextYear() {
        return LocalDate.now().plusYears(1).toString();
    }

    /** 提交、初审通过、另一人复核通过。返回资格标识。 */
    private String approved(long enterpriseId, boolean steel) {
        String applicationId = submit(enterpriseId, steel);
        client.post(FIRST, application(applicationId) + "/first-review", passBody(applicationId, nextYear())).ok();
        JsonNode detail = client.post(SECOND, application(applicationId) + "/second-review",
                Map.of("result", "PASS", "basis", "复核无异议")).ok().data();
        return detail.get("qualification").get("qualificationId").asText();
    }

    private static String qualification(String qualificationId) {
        return QUALIFICATIONS + "/" + qualificationId;
    }

    private String statusOf(long enterpriseId) {
        return admin.queryForObject("SELECT status FROM mill_qualification WHERE enterprise_id = ?", String.class,
                enterpriseId);
    }

    // ---------------------------------------------------------------- 登录、权限

    @Test
    void 没有登录_1101() {
        client.get(null, APPLICATIONS).denied(401, 1101);
        client.get(null, OVERVIEW).denied(401, 1101);
        client.post(null, ITEMS, Map.of("scope", "ALL", "name", "x", "requirement", "REQUIRED")).denied(401, 1101);
    }

    @ParameterizedTest
    @ValueSource(strings = {"op_master", "op_quality", "op_finance", "op_auditor", "up_admin", "dn_admin"})
    void 运营和超级管理员以外的人_看不了也审不了_1102(String account) {
        String applicationId = submit(JIA, true);

        for (String path : List.of(APPLICATIONS, application(applicationId), QUALIFICATIONS + "?scope=GRANTED",
                RECORDS, OVERVIEW, STATS, ITEMS)) {
            client.get(account, path).as(path).denied(403, 1102);
        }
        client.post(account, application(applicationId) + "/first-review",
                Map.of("result", "REJECT", "basis", "不让审")).denied(403, 1102);
        client.post(account, ITEMS, Map.of("scope", "ALL", "name", ITEM_PREFIX, "requirement", "REQUIRED"))
                .denied(403, 1102);
        assertThat(statusOf(JIA)).isEqualTo("PENDING_FIRST");
    }

    // ---------------------------------------------------------------- 申请列表和详情

    @Test
    void 申请列表_按状态种类钢材非钢材企业名称筛_一页一页取() {
        String steel = submit(JIA, true);
        String other = submit(YI, true);
        String nonSteel = submit(BING, false);

        JsonNode page = client.get(FIRST, APPLICATIONS + "?status=PENDING_FIRST&keyword=接口测试资格&pageSize=100")
                .ok().data();
        assertThat(fieldNames(page)).containsExactly("items");
        assertThat(texts(page.get("items"), null)).hasSize(3);
        JsonNode first = page.get("items").get(0);
        assertThat(fieldNames(first)).containsExactly("application", "hints");
        assertThat(first.get("application").get("applicationId").asText()).as("新提交的在前").isEqualTo(nonSteel);
        assertThat(first.get("application").get("materials")).as("列表里不带证明材料").isEmpty();
        assertThat(first.get("application").get("enterpriseName").asText()).isEqualTo("接口测试资格丙紧固件有限公司");

        JsonNode onlySteel = client.get(SECOND, APPLICATIONS + "?status=PENDING_FIRST&steel=true&type=FIRST"
                + "&keyword=接口测试资格").ok().data();
        assertThat(onlySteel.get("items")).hasSize(2);
        JsonNode byName = client.get(FIRST, APPLICATIONS + "?keyword=接口测试资格乙").ok().data();
        assertThat(byName.get("items")).hasSize(1);
        assertThat(byName.get("items").get(0).get("application").get("applicationId").asText()).isEqualTo(other);

        JsonNode one = client.get(FIRST, APPLICATIONS + "?keyword=接口测试资格&pageSize=1").ok().data();
        assertThat(one.get("items")).hasSize(1);
        JsonNode two = client.get(FIRST, APPLICATIONS + "?keyword=接口测试资格&pageSize=2&cursor="
                + one.get("nextCursor").asText()).ok().data();
        assertThat(two.get("items")).hasSize(2);
        assertThat(two.has("nextCursor")).isFalse();
        assertThat(two.get("items").get(1).get("application").get("applicationId").asText()).isEqualTo(steel);

        client.get(FIRST, APPLICATIONS + "?status=NO_SUCH").denied(400, 2003);
        client.get(FIRST, APPLICATIONS + "?pageSize=0").denied(400, 2003);
        client.get(FIRST, APPLICATIONS + "?pageSize=101").denied(400, 2003);
        client.get(FIRST, APPLICATIONS + "?cursor=not-a-cursor").denied(400, 2003);
    }

    @Test
    void 申请详情_申报的内容材料清单企业认证状态都在_不存在的404_标识不对的400() {
        String applicationId = submit(JIA, true);

        JsonNode detail = client.get(FIRST, application(applicationId)).ok().data();

        // T-M1-23：详情多了一个只读的 businessScope（营业执照经营范围），别的字段没有动
        assertThat(fieldNames(detail)).containsExactly("application", "qualification", "items", "options", "hints",
                "certificationStatus", "businessScope", "records");
        assertThat(detail.get("certificationStatus").asText()).isEqualTo("CERTIFIED");
        assertThat(detail.get("businessScope").asText()).as("替身没有配经营范围时给的是标明了“替身数据”的固定文字")
                .isEqualTo(StubEnterpriseCertificationPort.STUB_BUSINESS_SCOPE).contains("替身数据");
        String configured = submit(YI, true);
        assertThat(client.get(SECOND, application(configured)).ok().data().get("businessScope").asText())
                .as("配了的原样带出").isEqualTo("金属材料销售；钢材加工、配送");
        JsonNode application = detail.get("application");
        assertThat(fieldNames(application)).containsExactly("applicationId", "applicationNo", "qualificationId",
                "enterpriseId", "enterpriseName", "type", "status", "hasSteel", "hasNonSteel", "submitSeq",
                "submittedByName", "firstSubmittedAt", "submittedAt", "categories", "brands", "materials",
                "affiliates", "checks", "registeredAffiliates");
        assertThat(application.get("enterpriseId").asText()).isEqualTo(Long.toString(JIA));
        assertThat(application.get("materials")).hasSize(4);
        assertThat(application.get("checks")).isEmpty();
        assertThat(detail.get("qualification").get("status").asText()).isEqualTo("PENDING_FIRST");
        assertThat(fieldNames(detail.get("qualification"))).containsExactly("qualificationId", "enterpriseId",
                "enterpriseName", "status", "hasSteel", "hasNonSteel", "affiliates", "statusChangedAt", "categories");
        assertThat(detail.get("items").size()).isGreaterThanOrEqualTo(8);
        assertThat(detail.get("options")).hasSize(1);
        assertThat(detail.get("options").get(0).get("products").size()).isPositive();
        assertThat(texts(detail.get("records"), "step")).containsExactly("SUBMIT");
        assertThat(fieldNames(detail.get("records").get(0))).contains("qualificationId", "enterpriseName",
                "operatorName", "fromStatus");

        client.get(FIRST, application("999999999999")).denied(404, 3752);
        client.get(FIRST, application("abc")).denied(400, 2003);
        client.get(FIRST, application("0")).denied(400, 2003);
    }

    @Test
    void 看证明材料_给限时地址并留痕_别的申请的材料不给() {
        String mine = submit(JIA, true);
        String other = submit(YI, true);
        String materialId = client.get(FIRST, application(mine)).ok().data().get("application").get("materials")
                .get(0).get("materialId").asText();
        audit.clear();

        JsonNode link = client.get(FIRST, application(mine) + "/materials/" + materialId + "/link").ok().data();

        assertThat(fieldNames(link)).containsExactly("url", "expireAt");
        assertThat(link.get("url").asText()).isNotBlank();
        assertThat(audit.of(AuditAction.DATA_QUERY)).isNotEmpty();
        client.get(FIRST, application(other) + "/materials/" + materialId + "/link").denied(400, 3758);
        client.get(FIRST, application(mine) + "/materials/x/link").denied(400, 2003);
    }

    // ---------------------------------------------------------------- 初审、复核

    @Test
    void 初审通过转复核_另一人复核通过_资格生效_登记大类和品牌_建上游档案和购买主体_通知企业_留痕() {
        String applicationId = submit(JIA, true);
        notifications.clear();

        JsonNode first = client.post(FIRST, application(applicationId) + "/first-review",
                passBody(applicationId, nextYear())).ok().data();
        assertThat(first.get("application").get("status").asText()).isEqualTo("PENDING_SECOND");
        assertThat(first.get("application").get("firstReviewerName").asText()).isNotBlank();
        assertThat(first.get("application").get("checks")).hasSize(4);
        assertThat(first.get("application").get("grantedValidTo").asText()).isEqualTo(nextYear());
        assertThat(texts(first.get("application").get("categories"), "decision")).containsExactly("REGISTER");
        assertThat(statusOf(JIA)).isEqualTo("PENDING_SECOND");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM enterprise WHERE enterprise_id = ?", Long.class, JIA))
                .as("复核以前不建档").isZero();

        JsonNode second = client.post(SECOND, application(applicationId) + "/second-review",
                Map.of("result", "PASS", "basis", "同意")).ok().data();

        assertThat(second.get("application").get("status").asText()).isEqualTo("APPROVED");
        assertThat(second.get("application").has("decidedAt")).isTrue();
        JsonNode qualification = second.get("qualification");
        assertThat(qualification.get("status").asText()).isEqualTo("APPROVED");
        assertThat(qualification.get("hasSteel").asBoolean()).isTrue();
        assertThat(qualification.get("validTo").asText()).isEqualTo(nextYear());
        assertThat(qualification.get("remainingDays").asLong()).isBetween(364L, 366L);
        assertThat(qualification.get("categories")).hasSize(1);
        assertThat(fieldNames(qualification.get("categories").get(0))).containsExactly("categoryCode", "name",
                "steel", "products", "validFrom", "validTo");
        assertThat(second.get("application").get("brands").get(0).get("registered").asBoolean()).isTrue();
        assertThat(texts(second.get("records"), "step")).containsExactly("SECOND_REVIEW", "FIRST_REVIEW", "SUBMIT");

        Map<String, Object> enterprise = admin.queryForMap("SELECT * FROM enterprise WHERE enterprise_id = ?", JIA);
        assertThat(enterprise).containsEntry("name", "接口测试资格甲钢铁有限公司");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM buyer WHERE principal_enterprise_id = ?", Long.class,
                JIA)).isEqualTo(1);
        assertThat(notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)).hasSize(1);
        assertThat(audit.of(AuditAction.QUALIFICATION_REVIEW)).hasSize(4);
    }

    @Test
    void 复核人不能是初审人_3763_退回初审以后可以重新初审() {
        String applicationId = submit(JIA, true);
        client.post(FIRST, application(applicationId) + "/first-review", passBody(applicationId, nextYear())).ok();

        client.post(FIRST, application(applicationId) + "/second-review",
                Map.of("result", "PASS", "basis", "自己复核自己")).denied(409, 3763);
        client.post(SECOND, application(applicationId) + "/second-review", Map.of("result", "PASS"))
                .as("通过也要写依据").denied(400, 3761);
        assertThat(statusOf(JIA)).isEqualTo("PENDING_SECOND");

        client.post(SECOND, application(applicationId) + "/second-review", Map.of("result", "RETURN"))
                .denied(400, 3761);
        JsonNode returned = client.post(SECOND, application(applicationId) + "/second-review",
                Map.of("result", "RETURN", "basis", "有效期再核一下")).ok().data();
        assertThat(returned.get("application").get("status").asText()).isEqualTo("PENDING_FIRST");
        client.post(SECOND, application(applicationId) + "/second-review",
                Map.of("result", "PASS", "basis", "同意")).as("不在待复核").denied(409, 3753);
    }

    @Test
    void 初审_驳回和要求补充要写依据_通过的内容不全或有效期不晚于今天不行_结论不对的400() {
        String applicationId = submit(JIA, true);
        String url = application(applicationId) + "/first-review";

        client.post(FIRST, url, Map.of("result", "REJECT")).denied(400, 3761);
        client.post(FIRST, url, Map.of("result", "SUPPLEMENT", "basis", "  ")).denied(400, 3761);
        client.post(FIRST, url, Map.of("basis", "没有结论")).denied(400, 2002);
        client.post(FIRST, url, Map.of("result", "NO_SUCH", "basis", "x")).denied(400, 2003);
        client.post(FIRST, url, Map.of("result", "RETURN", "basis", "初审不能退回")).denied(400, 2003);

        Map<String, Object> incomplete = passBody(applicationId, nextYear());
        incomplete.put("materials", List.of());
        client.post(FIRST, url, incomplete).denied(409, 3762);
        Map<String, Object> past = passBody(applicationId, "2020-01-01");
        client.post(FIRST, url, past).as("有效期不晚于今天，算通过的条件没满足").denied(409, 3762);
        Map<String, Object> badId = passBody(applicationId, nextYear());
        badId.put("brands", List.of(Map.of("brandId", "abc", "link", true)));
        client.post(FIRST, url, badId).denied(400, 2003);
        assertThat(statusOf(JIA)).isEqualTo("PENDING_FIRST");

        JsonNode supplement = client.post(FIRST, url, Map.of("result", "SUPPLEMENT", "basis", "请补营业执照"))
                .ok().data();
        assertThat(supplement.get("application").get("status").asText()).isEqualTo("SUPPLEMENT");
        assertThat(supplement.get("application").get("reviewNote").asText()).isEqualTo("请补营业执照");
        client.post(FIRST, url, Map.of("result", "REJECT", "basis", "现在不在待初审")).denied(409, 3753);
        client.post(FIRST, application("999999999999") + "/first-review", Map.of("result", "REJECT", "basis", "x"))
                .denied(404, 3752);
    }

    @Test
    void 初审驳回_资格是已驳回_通知企业() {
        String applicationId = submit(BING, false);
        notifications.clear();

        JsonNode rejected = client.post(SECOND, application(applicationId) + "/first-review",
                Map.of("result", "REJECT", "basis", "不是生产厂家")).ok().data();

        assertThat(rejected.get("application").get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("qualification").get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("qualification").get("statusNote").asText()).isEqualTo("不是生产厂家");
        assertThat(notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)).hasSize(1);
    }

    // ---------------------------------------------------------------- 资格列表、状态变更

    @Test
    void 资格列表和详情_按范围看_一页一页取() {
        String jia = approved(JIA, true);
        String bing = approved(BING, false);
        submit(YI, true);

        JsonNode granted = client.get(FIRST, QUALIFICATIONS + "?scope=GRANTED&pageSize=100").ok().data();
        List<String> ids = new ArrayList<>();
        granted.get("items").forEach(item -> ids.add(item.get("qualification").get("qualificationId").asText()));
        assertThat(ids).contains(jia, bing).doesNotHaveDuplicates();
        JsonNode row = null;
        for (JsonNode item : granted.get("items")) {
            if (item.get("qualification").get("qualificationId").asText().equals(jia)) {
                row = item;
            }
        }
        assertThat(fieldNames(row)).containsExactly("qualification", "signals");
        assertThat(row.get("qualification").get("enterpriseName").asText()).isEqualTo("接口测试资格甲钢铁有限公司");
        assertThat(client.get(FIRST, QUALIFICATIONS + "?scope=SUSPENDED&pageSize=100").ok().data().get("items")
                .findValuesAsText("qualificationId")).doesNotContain(jia, bing);

        JsonNode detail = client.get(SECOND, qualification(jia)).ok().data();
        assertThat(fieldNames(detail)).containsExactly("qualification", "brands", "application", "records");
        assertThat(detail.get("brands")).hasSize(1);
        assertThat(detail.get("application").get("status").asText()).isEqualTo("APPROVED");

        client.get(FIRST, QUALIFICATIONS).denied(400, 2002);
        client.get(FIRST, QUALIFICATIONS + "?scope=NO_SUCH").denied(400, 2003);
        client.get(FIRST, QUALIFICATIONS + "?scope=GRANTED&pageSize=0").denied(400, 2003);
        client.get(FIRST, qualification("999999999999")).denied(404, 3751);
        client.get(FIRST, qualification("abc")).denied(400, 2003);
    }

    @Test
    void 暂停要选原因写依据_暂停以后可以恢复_状态不对的409_通知企业() {
        String id = approved(JIA, true);
        notifications.clear();

        client.post(FIRST, qualification(id) + "/suspend", Map.of("reason", "MATERIAL_EXPIRED")).denied(400, 2002);
        client.post(FIRST, qualification(id) + "/suspend", Map.of("basis", "没选原因")).denied(400, 2002);
        client.post(FIRST, qualification(id) + "/resume", Map.of("basis", "没有暂停过")).denied(409, 3753);

        JsonNode suspended = client.post(FIRST, qualification(id) + "/suspend",
                Map.of("reason", "MATERIAL_EXPIRED", "basis", "生产许可证过期")).ok().data();
        assertThat(suspended.get("qualification").get("status").asText()).isEqualTo("SUSPENDED");
        assertThat(suspended.get("qualification").get("reasonCode").asText()).isEqualTo("MATERIAL_EXPIRED");
        assertThat(suspended.get("qualification").get("statusNote").asText()).isEqualTo("生产许可证过期");
        assertThat(notifications.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED)).hasSize(1);
        client.post(FIRST, qualification(id) + "/suspend", Map.of("reason", "OTHER", "basis", "再暂停一次"))
                .denied(409, 3753);
        assertThat(client.get(FIRST, QUALIFICATIONS + "?scope=SUSPENDED&pageSize=100").ok().data().get("items")
                .findValuesAsText("qualificationId")).contains(id);

        JsonNode resumed = client.post(SECOND, qualification(id) + "/resume", Map.of("basis", "已补交新证"))
                .ok().data();
        assertThat(resumed.get("qualification").get("status").asText()).isEqualTo("APPROVED");
        assertThat(texts(resumed.get("records"), "step")).startsWith("RESUME", "SUSPEND");
        assertThat(audit.of(AuditAction.QUALIFICATION_STATUS_CHANGE)).hasSize(4);
    }

    @Test
    void 撤销要两个人_提出的人不能自己确认_不同意就取消_确认以后是已撤销() {
        String id = approved(JIA, true);
        Map<String, Object> proposal = Map.of("reason", "FALSE_DECLARATION", "basis", "核实不是生产厂家");

        client.post(SECOND, qualification(id) + "/revoke-decision", Map.of("confirm", true)).as("还没有人提出")
                .denied(409, 3753);
        JsonNode proposed = client.post(FIRST, qualification(id) + "/revoke-proposal", proposal).ok().data();
        assertThat(proposed.get("qualification").get("status").asText()).as("提出以后状态不变").isEqualTo("APPROVED");
        assertThat(fieldNames(proposed.get("qualification").get("revokeProposal"))).containsExactly("proposedByName",
                "proposedAt", "reason", "basis");
        client.post(SECOND, qualification(id) + "/revoke-proposal", proposal).as("已经有人提出了").denied(409, 3753);
        client.post(FIRST, qualification(id) + "/revoke-decision", Map.of("confirm", true)).denied(409, 3763);

        client.post(SECOND, qualification(id) + "/revoke-decision", Map.of("confirm", false)).denied(400, 3761);
        JsonNode declined = client.post(SECOND, qualification(id) + "/revoke-decision",
                Map.of("confirm", false, "basis", "证据不够")).ok().data();
        assertThat(declined.get("qualification").has("revokeProposal")).isFalse();
        assertThat(statusOf(JIA)).isEqualTo("APPROVED");

        client.post(SECOND, qualification(id) + "/revoke-proposal", proposal).ok();
        notifications.clear();
        JsonNode revoked = client.post(FIRST, qualification(id) + "/revoke-decision", Map.of("confirm", true))
                .ok().data();
        assertThat(revoked.get("qualification").get("status").asText()).isEqualTo("REVOKED");
        assertThat(revoked.get("brands")).as("登记的品牌取消了").isEmpty();
        assertThat(notifications.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED)).hasSize(1);
        assertThat(texts(revoked.get("records"), "step")).startsWith("REVOKE", "REVOKE_PROPOSE", "REVOKE_DECLINE",
                "REVOKE_PROPOSE");
    }

    @Test
    void 发起到期复核_建一份到期复核进待初审_已经有一份在审的不能再发起() {
        String id = approved(JIA, true);

        JsonNode renewal = client.post(FIRST, qualification(id) + "/renewal", null).ok().data();

        assertThat(renewal.get("application").get("type").asText()).isEqualTo("RENEWAL");
        assertThat(renewal.get("application").get("status").asText()).isEqualTo("PENDING_FIRST");
        assertThat(renewal.get("application").get("materials")).as("材料照上一份通过的申请").hasSize(4);
        assertThat(renewal.get("qualification").get("status").asText()).as("资格还是已通过").isEqualTo("APPROVED");
        client.post(SECOND, qualification(id) + "/renewal", null).denied(409, 3766);

        JsonNode granted = client.get(FIRST, QUALIFICATIONS + "?scope=GRANTED&pageSize=100").ok().data();
        for (JsonNode item : granted.get("items")) {
            if (item.get("qualification").get("qualificationId").asText().equals(id)) {
                assertThat(item.get("openRenewalId").asText())
                        .isEqualTo(renewal.get("application").get("applicationId").asText());
                assertThat(item.get("openRenewalStatus").asText()).isEqualTo("PENDING_FIRST");
            }
        }
        String pending = submit(YI, true);
        client.post(FIRST, QUALIFICATIONS + "/" + client.get(FIRST, application(pending)).ok().data()
                .get("qualification").get("qualificationId").asText() + "/renewal", null).denied(409, 3753);
    }

    // ---------------------------------------------------------------- 记录、指标卡、统计

    @Test
    void 审核记录_指标卡_按品类的统计() {
        approved(JIA, true);
        submit(YI, true);

        JsonNode records = client.get(FIRST, RECORDS + "?pageSize=3").ok().data();
        assertThat(records.get("items")).hasSize(3);
        assertThat(records.has("nextCursor")).isTrue();
        assertThat(texts(records.get("items"), "step")).as("新的在前").containsExactly("SUBMIT", "SECOND_REVIEW",
                "FIRST_REVIEW");
        assertThat(client.get(FIRST, RECORDS + "?pageSize=3&cursor=" + records.get("nextCursor").asText()).ok()
                .data().get("items").get(0).get("step").asText()).isEqualTo("SUBMIT");

        JsonNode overview = client.get(SECOND, OVERVIEW).ok().data();
        assertThat(fieldNames(overview)).contains("pendingFirst", "oldestPendingFirst", "pendingSecond",
                "expiringSoon", "expiringWindowDays", "renewalInProgress", "grantedSteelOnly", "grantedNonSteelOnly",
                "grantedBoth", "recentDays", "recentPassed", "recentRejected", "recentTruncated");
        assertThat(overview.get("pendingFirst").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(overview.get("grantedSteelOnly").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(overview.get("expiringWindowDays").asInt()).isEqualTo(60);

        // T-M1-23：指标卡多了按购买主体归并以后的数（这个应用读得到购买主体，所以带着）
        JsonNode buyers = overview.get("grantedBuyers");
        assertThat(fieldNames(buyers)).containsExactly("total", "steelOnly", "nonSteelOnly", "both", "truncated");
        assertThat(buyers.get("total").asLong()).isGreaterThanOrEqualTo(1).isEqualTo(
                buyers.get("steelOnly").asLong() + buyers.get("nonSteelOnly").asLong() + buyers.get("both").asLong());
        assertThat(buyers.get("truncated").asBoolean()).isFalse();

        // T-M1-23：统计多了合计一行，每一行多了驳回的主要原因、归不了类的驳回份数；原来的字段没有动
        JsonNode stats = client.get(FIRST, STATS).ok().data();
        assertThat(fieldNames(stats)).containsExactly("days", "categories", "steelTotal", "nonSteelTotal", "total",
                "truncated");
        assertThat(stats.get("steelTotal").get("applied").asLong()).isGreaterThanOrEqualTo(2);
        assertThat(stats.get("steelTotal").get("qualifiedMills").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(stats.get("steelTotal").has("categoryCode")).isFalse();
        JsonNode total = stats.get("total");
        assertThat(fieldNames(total)).contains("name", "steel", "applied", "passed", "rejected", "inReview",
                "qualifiedMills", "mainRejectReasons", "rejectedUnclassified").doesNotContain("categoryCode");
        assertThat(total.get("name").asText()).isEqualTo("合计");
        assertThat(total.get("applied").asLong()).isGreaterThanOrEqualTo(2)
                .isEqualTo(total.get("passed").asLong() + total.get("rejected").asLong()
                        + total.get("inReview").asLong());
        assertThat(total.get("mainRejectReasons").isArray()).isTrue();
        stats.get("categories").forEach(row -> {
            assertThat(row.get("mainRejectReasons").isArray()).as(row.toString()).isTrue();
            assertThat(row.get("rejectedUnclassified").asLong()).as(row.toString())
                    .isBetween(0L, row.get("rejected").asLong());
        });
    }

    /** 接口返回的统计里，这个大类那一行。 */
    private static JsonNode categoryRow(JsonNode stats, String categoryCode) {
        for (JsonNode row : stats.get("categories")) {
            if (categoryCode.equals(row.path("categoryCode").asText())) {
                return row;
            }
        }
        throw new AssertionError("统计里没有这个大类：" + categoryCode);
    }

    @Test
    void 按品类的统计_驳回的主要原因_记了哪一项不满足的进排名_只写依据的归不了类_合计按申请去重() {
        String classified = submit(BING, false);
        String code = client.get(FIRST, application(classified)).ok().data().get("application").get("categories")
                .get(0).get("categoryCode").asText();
        JsonNode before = client.get(FIRST, STATS).ok().data();

        // 丙：记了“生产能力”一项不满足；丁：只写了依据
        client.post(FIRST, application(classified) + "/first-review", Map.of("result", "REJECT", "basis",
                "经营范围以销售为主", "checks", List.of(Map.of("check", "CAPACITY", "satisfied", false),
                        Map.of("check", "IN_SCOPE", "satisfied", true)))).ok();
        client.post(SECOND, application(submit(DING, false)) + "/first-review",
                Map.of("result", "REJECT", "basis", "不是生产厂家")).ok();

        JsonNode after = client.get(SECOND, STATS).ok().data();
        JsonNode row = categoryRow(after, code);
        // 业务库是共用的，别的数据也在里面：数只和操作之前比，不写死
        assertThat(row.get("rejected").asLong())
                .isGreaterThanOrEqualTo(categoryRow(before, code).get("rejected").asLong() + 2);
        assertThat(row.get("rejectedUnclassified").asLong())
                .isGreaterThanOrEqualTo(categoryRow(before, code).get("rejectedUnclassified").asLong() + 1);
        assertThat(after.get("total").get("rejected").asLong())
                .isGreaterThanOrEqualTo(before.get("total").get("rejected").asLong() + 2);
        assertThat(after.get("total").get("rejectedUnclassified").asLong())
                .isGreaterThanOrEqualTo(before.get("total").get("rejectedUnclassified").asLong() + 1);
        assertThat(after.get("total").get("rejected").asLong()).as("合计按申请去重，不会比两行小计之和大")
                .isLessThanOrEqualTo(after.get("steelTotal").get("rejected").asLong()
                        + after.get("nonSteelTotal").get("rejected").asLong());
        // 这个大类现在至少有一份记了不满足项的驳回：主要原因不是空的，每一条的样子对，并列的次数一样
        Map<String, String> labels = Map.of("CAPACITY", "是否有自己的生产能力：否", "IN_SCOPE", "资格品类是否在受理范围内：不在",
                "BRAND_OWNED", "品牌是否归其所有：否", "AFFILIATES_CHECKED", "集团关联企业是否已核对：有疑问");
        for (JsonNode reasons : List.of(row.get("mainRejectReasons"),
                after.get("nonSteelTotal").get("mainRejectReasons"), after.get("total").get("mainRejectReasons"))) {
            assertThat(reasons).isNotEmpty();
            long top = reasons.get(0).get("count").asLong();
            assertThat(top).isGreaterThanOrEqualTo(1);
            reasons.forEach(reason -> {
                assertThat(fieldNames(reason)).containsExactly("check", "label", "count");
                assertThat(reason.get("label").asText()).isEqualTo(labels.get(reason.get("check").asText()));
                assertThat(reason.get("count").asLong()).isEqualTo(top);
            });
        }
    }

    @Test
    void 指标卡_已取得资格的厂家_集团归并生效以后_按购买主体归并的数比企业数少() {
        approved(JIA, true);
        approved(BING, false);
        JsonNode before = client.get(FIRST, OVERVIEW).ok().data();
        long buyerId = admin.queryForObject("SELECT buyer_id FROM buyer WHERE principal_enterprise_id = ?",
                Long.class, JIA);

        // 丙登记成甲的关联生产企业，另一人复核通过
        Map<String, Object> affiliate = Map.of("enterpriseName", "接口测试资格丙紧固件有限公司", "creditCode",
                "91T000000009520203", "relation", "AFFILIATED_MILL", "basis", "EQUITY");
        JsonNode registered = client.post(FIRST, "/api/biz/admin/buyers/" + buyerId + "/affiliates", affiliate).ok()
                .data();
        JsonNode pending = client.get(FIRST, OVERVIEW).ok().data();
        assertThat(merged(pending)).as("登记了还没有复核的不归并").isEqualTo(merged(before));
        client.post(SECOND, "/api/biz/admin/affiliations/" + registered.get("memberId").asText() + "/confirm",
                Map.of()).ok();

        JsonNode after = client.get(SECOND, OVERVIEW).ok().data();
        // 业务库是共用的：比的是“企业数减去归并以后的数”，这一对归并让它多 1；企业数那三个数不受归并影响
        assertThat(merged(after)).isGreaterThanOrEqualTo(merged(before) + 1).isGreaterThanOrEqualTo(1);
        assertThat(after.get("grantedBuyers").get("both").asLong()).as("甲只有钢材、丙只有非钢材，合起来两类都有")
                .isGreaterThanOrEqualTo(1);
    }

    /** 指标卡里，企业数比按购买主体归并以后的数多出来多少：就是被归并掉的家数。 */
    private static long merged(JsonNode overview) {
        return overview.get("grantedSteelOnly").asLong() + overview.get("grantedNonSteelOnly").asLong()
                + overview.get("grantedBoth").asLong() - overview.get("grantedBuyers").get("total").asLong();
    }

    // ---------------------------------------------------------------- 材料清单

    @Test
    void 材料清单_看_新增_修改要带行版本_别人改过了就拒绝_留痕() {
        JsonNode list = client.get(FIRST, ITEMS).ok().data();
        assertThat(texts(list.get("items"), "itemId")).contains("1", "2", "3", "4", "5", "6", "7", "8");

        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("scope", "ALL");
        draft.put("name", ITEM_PREFIX + "的环评批复");
        draft.put("checkPoint", "生产能力的证明");
        draft.put("requirement", "ANY_OF_GROUP");
        draft.put("groupName", "生产能力的证明");
        draft.put("enabled", false);
        JsonNode created = client.post(FIRST, ITEMS, draft).ok().data();
        assertThat(fieldNames(created)).containsExactly("itemId", "scope", "name", "checkPoint", "requirement",
                "groupName", "enabled", "sortNo", "rowVersion");
        assertThat(created.get("enabled").asBoolean()).isFalse();
        assertThat(created.get("rowVersion").asInt()).isEqualTo(1);
        String url = ITEMS + "/" + created.get("itemId").asText();

        client.post(FIRST, url, draft).as("没带行版本").denied(400, 2002);
        draft.put("name", ITEM_PREFIX + "的环评批复或验收意见");
        draft.put("rowVersion", 1);
        JsonNode updated = client.post(SECOND, url, draft).ok().data();
        assertThat(updated.get("name").asText()).endsWith("验收意见");
        assertThat(updated.get("rowVersion").asInt()).isEqualTo(2);
        client.post(FIRST, url, draft).as("行版本是旧的").denied(409, 3769);

        Map<String, Object> noGroup = new LinkedHashMap<>(draft);
        noGroup.remove("groupName");
        noGroup.put("rowVersion", 2);
        client.post(FIRST, url, noGroup).as("同组任选其一没有组名").denied(400, 3768);
        client.post(FIRST, ITEMS, Map.of("scope", "ALL", "requirement", "REQUIRED")).denied(400, 2002);
        client.post(FIRST, ITEMS + "/999999999999", draft).denied(404, 3101);
        Map<String, Object> disableSteel = Map.of("scope", "STEEL_EACH", "name", "近一年的产品质量证明书样本",
                "requirement", "REQUIRED", "enabled", false, "rowVersion", 1);
        client.post(FIRST, ITEMS + "/7", disableSteel).as("钢材各大类不能一项启用的都没有").denied(400, 3768);

        assertThat(audit.of(AuditAction.QUALIFICATION_CHECKLIST_CHANGE)).isNotEmpty();
    }

    // ---------------------------------------------------------------- 品牌关联到品牌字典

    /** 往品牌字典里写一个启用的品牌：适用于一个大类，在这个大类里按名称归得到；alias 不为空时再加一个别名。 */
    private void dictionaryBrand(long brandId, String name, String categoryCode, Long owner, String alias) {
        admin.update("INSERT IGNORE INTO md_mill (mill_id, name, name_norm, group_name, row_version, created_by, "
                + "created_at, updated_by, updated_at) VALUES (?, '接口测试资格的生产厂家', '接口测试资格的生产厂家', NULL, "
                + "0, 0, NOW(3), 0, NOW(3))", DICT_MILL);
        admin.update("INSERT INTO md_brand (brand_id, mill_id, name, standard_value, owner_enterprise_id, owner_basis, "
                + "link_note, status, row_version, created_by, created_at, updated_by, updated_at) VALUES (?, ?, ?, 0, "
                + "?, ?, NULL, 'ENABLED', 0, 0, NOW(3), 0, NOW(3))", brandId, DICT_MILL, name, owner,
                owner == null ? null : "接口测试的归属依据");
        admin.update("INSERT INTO md_brand_category (id, brand_id, category_code, created_by, created_at) "
                + "VALUES (?, ?, ?, 0, NOW(3))", brandId + 10, brandId, categoryCode);
        admin.update("INSERT INTO md_brand_alias (alias_id, brand_id, category_code, alias, alias_norm, kind, "
                + "created_by, created_at) VALUES (?, ?, ?, ?, ?, 'NAME', 0, NOW(3))", brandId + 20, brandId,
                categoryCode, name, name);
        if (alias != null) {
            admin.update("INSERT INTO md_brand_alias (alias_id, brand_id, category_code, alias, alias_norm, kind, "
                    + "created_by, created_at) VALUES (?, ?, ?, ?, ?, 'ALIAS', 0, NOW(3))", brandId + 30, brandId,
                    categoryCode, alias, alias);
        }
    }

    private Map<String, Object> dictionaryRow(long brandId) {
        return admin.queryForMap("SELECT owner_enterprise_id, owner_basis, row_version, updated_by FROM md_brand "
                + "WHERE brand_id = ?", brandId);
    }

    /** 提交、初审通过、另一人复核通过。返回复核通过时的申请详情。 */
    private JsonNode approve(long enterpriseId, boolean steel) {
        String applicationId = submit(enterpriseId, steel);
        client.post(FIRST, application(applicationId) + "/first-review", passBody(applicationId, nextYear())).ok();
        return client.post(SECOND, application(applicationId) + "/second-review",
                Map.of("result", "PASS", "basis", "复核无异议")).ok().data();
    }

    @Test
    void 复核通过_登记的品牌第一次关联到品牌字典里的同名品牌_关联不上的不关联_详情里看得到是哪一种() {
        // 先各提交一份，看申报的是哪个大类（品类树里第一个合适的钢材、非钢材大类）
        String jiaApplication = submit(JIA, true);
        JsonNode pending = client.get(FIRST, application(jiaApplication)).ok().data().get("application");
        String steelCode = pending.get("categories").get(0).get("categoryCode").asText();
        String applicationNo = pending.get("applicationNo").asText();
        assertThat(pending.get("brands").get(0).has("dictionaryLink")).as("还没有登记的品牌不带这一项").isFalse();
        String otherCode = steelCode.equals("PIPE") ? "SECTION_STEEL" : "PIPE";
        String nonSteelCode = admin.queryForObject("SELECT category_code FROM md_brand_category WHERE brand_id = 730000",
                String.class);

        dictionaryBrand(DICT_JIA, "接口测试牌" + JIA, steelCode, null, null);
        // 乙申报的品牌名只是这个品牌的别名，不算同名
        dictionaryBrand(DICT_ALIAS_ONLY, "接口测试别的牌", nonSteelCode, null, "接口测试牌" + YI);
        dictionaryBrand(DICT_OTHER_CATEGORY, "接口测试牌" + BING, otherCode, null, null);
        dictionaryBrand(DICT_OWNED, "接口测试牌" + DING, steelCode, DICT_OWNER, null);
        audit.clear();

        client.post(FIRST, application(jiaApplication) + "/first-review", passBody(jiaApplication, nextYear())).ok();
        assertThat(dictionaryRow(DICT_JIA).get("owner_enterprise_id")).as("初审通过不关联").isNull();
        JsonNode jia = client.post(SECOND, application(jiaApplication) + "/second-review",
                Map.of("result", "PASS", "basis", "复核无异议")).ok().data();

        assertThat(jia.get("application").get("brands").get(0).get("dictionaryLink").asText()).isEqualTo("LINKED");
        Map<String, Object> linked = dictionaryRow(DICT_JIA);
        assertThat(linked).containsEntry("owner_enterprise_id", JIA).containsEntry("row_version", 1);
        assertThat((String) linked.get("owner_basis")).contains(applicationNo, "商标注册证");
        Map<String, Object> changeLog = admin.queryForMap("SELECT action, change_ref, operator_name, content FROM "
                + "md_material_change_log WHERE object_type = 'BRAND' AND object_id = ?", Long.toString(DICT_JIA));
        assertThat(changeLog).containsEntry("action", "LINK").containsEntry("change_ref", applicationNo);
        assertThat((String) changeLog.get("content")).contains(Long.toString(JIA));
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).filteredOn(line -> line.outcome() == AuditOutcome.SUCCESS)
                .as("关联留了一条主数据变更的审计，操作人是复核的人").hasSize(1).allSatisfy(line -> {
                    assertThat(line.event().refNo()).isEqualTo(applicationNo);
                    assertThat(line.actor().name()).isEqualTo(SECOND);
                });
        String jiaQualification = jia.get("qualification").get("qualificationId").asText();
        JsonNode detail = client.get(FIRST, qualification(jiaQualification)).ok().data();
        assertThat(texts(detail.get("brands"), "dictionaryLink")).containsExactly("LINKED");
        assertThat(texts(detail.get("application").get("brands"), "dictionaryLink")).containsExactly("LINKED");

        assertThat(texts(approve(YI, false).get("application").get("brands"), "dictionaryLink"))
                .containsExactly("NOT_FOUND");
        assertThat(texts(approve(BING, true).get("application").get("brands"), "dictionaryLink"))
                .containsExactly("NO_CATEGORY_OVERLAP");
        assertThat(texts(approve(DING, true).get("application").get("brands"), "dictionaryLink"))
                .containsExactly("OWNED_BY_OTHER");

        for (long untouched : List.of(DICT_ALIAS_ONLY, DICT_OTHER_CATEGORY)) {
            assertThat(dictionaryRow(untouched)).containsEntry("owner_enterprise_id", null)
                    .containsEntry("row_version", 0);
        }
        assertThat(dictionaryRow(DICT_OWNED)).as("已经在别的企业名下的不改").containsEntry("owner_enterprise_id", DICT_OWNER)
                .containsEntry("row_version", 0);
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).filteredOn(line -> line.outcome() == AuditOutcome.SUCCESS)
                .as("关联不上的没有动品牌字典").hasSize(1);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM md_material_change_log WHERE object_type = 'BRAND' "
                + "AND object_id IN ('9600512', '9600513', '9600514')", Long.class)).isZero();
    }

    // ---------------------------------------------------------------- 会话里的资格状态

    @Test
    void 会话里上游的资格状态_读的是资格表_表里变了会话跟着变() {
        SeedScripts.ensure(SeedScripts.MILL_QUALIFICATION, sql -> admin.update(sql));
        JsonNode seeded = client.get("up_admin", "/api/biz/session").ok().data().get("upstream");
        assertThat(seeded.get("qualStatus").asText()).as("种子里这家已通过，资格大类是钢材").isEqualTo("ok");
        assertThat(seeded.get("hasSteelQual").asBoolean()).isTrue();

        // up3_admin 所在的 9200003 种子里没有申请过，登录替身给它的也是未申请。给它写一份测试自己的资格，会话要跟着变
        JsonNode none = client.get("up3_admin", "/api/biz/session").ok().data().get("upstream");
        assertThat(none.get("qualStatus").asText()).isEqualTo("none");
        assertThat(none.get("hasSteelQual").asBoolean()).isFalse();
        try {
            admin.update("INSERT INTO mill_qualification (qualification_id, enterprise_id, enterprise_name, status, "
                    + "status_version, has_steel, has_non_steel, valid_from, valid_to, current_application_id, "
                    + "status_changed_at, created_at, updated_at) VALUES (?, ?, '虚构丙建材有限公司', 'APPROVED', 1, 1, 0, "
                    + "'2026-01-01', '2099-12-31', ?, NOW(3), NOW(3), NOW(3))", SESSION_QUALIFICATION,
                    SESSION_ENTERPRISE, SESSION_QUALIFICATION + 1);
            admin.update("INSERT INTO qualification_category (qualification_id, category_code, enterprise_id, steel, "
                    + "product_ids, status, valid_from, valid_to, source_application_id, created_at, updated_at) "
                    + "VALUES (?, 'CONSTRUCTION_STEEL', ?, 1, '700101', 'ACTIVE', '2026-01-01', '2099-12-31', ?, "
                    + "NOW(3), NOW(3))", SESSION_QUALIFICATION, SESSION_ENTERPRISE, SESSION_QUALIFICATION + 1);
            JsonNode granted = client.get("up3_admin", "/api/biz/session").ok().data().get("upstream");
            assertThat(granted.get("qualStatus").asText()).as("登录替身给这家的是未申请，会话以表里的为准").isEqualTo("ok");
            assertThat(granted.get("hasSteelQual").asBoolean()).isTrue();

            admin.update("UPDATE mill_qualification SET status = 'SUSPENDED' WHERE qualification_id = ?",
                    SESSION_QUALIFICATION);
            JsonNode suspended = client.get("up3_admin", "/api/biz/session").ok().data().get("upstream");
            assertThat(suspended.get("qualStatus").asText()).isEqualTo("paused");
            assertThat(suspended.get("hasSteelQual").asBoolean()).as("暂停期间一个大类也不算").isFalse();
        } finally {
            deleteSessionRows();
        }
    }

    private void deleteSessionRows() {
        admin.update("DELETE FROM qualification_category WHERE qualification_id = ?", SESSION_QUALIFICATION);
        admin.update("DELETE FROM mill_qualification WHERE qualification_id = ?", SESSION_QUALIFICATION);
    }
}
