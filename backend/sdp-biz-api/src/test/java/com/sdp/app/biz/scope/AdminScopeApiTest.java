package com.sdp.app.biz.scope;

import static com.sdp.app.biz.scope.ScopeApiClient.fieldNames;
import static com.sdp.app.biz.scope.ScopeApiClient.texts;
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
import com.sdp.enterprise.qualification.QualificationSubmission;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredBrand;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.scope.ScopeChangeExecuteScheduler;
import com.sdp.enterprise.scope.ScopeChangeExecutor;
import com.sdp.enterprise.scope.ScopeChangeService;
import com.sdp.enterprise.scope.ScopeChangeType;
import com.sdp.enterprise.scope.ScopeChangeViews.AddCategory;
import com.sdp.enterprise.scope.ScopeChangeViews.AddMaterial;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeView;
import com.sdp.enterprise.scope.VisibleScopeChanged;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;

/**
 * 可见范围管理运营一侧的十二个接口，在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、业务库里正式的表、
 * 品类树、业务后台自己的数据库账号。审计和通知是放在内存里的替身；企业认证、对象存储用端口的本地替身。
 *
 * <p>厂家那一侧的接口在上游查询服务里（那边的接口测试是 {@code UpstreamScopeChangeApiTest}）；这里要厂家先提交时，
 * 用企业管理员的身份直接调企业模块的服务。资格的初审、复核、范围变更的复核都走 HTTP。
 *
 * <p>测试用的企业是 6B 线专用的一段里的几家（9630201 至 9630209），正式的表里本来没有它们；每个测试开头和全部结束时
 * 把它们在变更单的四张表、资格九张表、企业档案、购买主体里的行删干净。待生效的变更单生效日都填明天以后，
 * 要看执行的由测试自己按变更单标识叫执行器执行，不等调度任务。“资格变更”的申请别的工作目录里的旧代码不认识这个类型，
 * 写了它的那个测试一做完就删，不留到下一个测试开头。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "sdp.ports.object-storage.provider=stub",
                "sdp.ports.enterprise-certification.provider=stub",
                "sdp.ports.enterprise-certification.stub.enterprises[0].enterprise-id=9630201",
                "sdp.ports.enterprise-certification.stub.enterprises[0].name=接口测试范围甲钢铁有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[0].credit-code=91T000000009630201",
                "sdp.ports.enterprise-certification.stub.enterprises[1].enterprise-id=9630202",
                "sdp.ports.enterprise-certification.stub.enterprises[1].name=接口测试范围乙特钢有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[1].credit-code=91T000000009630202"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class, AdminScopeApiTest.ScopeEvents.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminScopeApiTest {

    private static final String SCOPE = "/api/biz/admin/scope";
    private static final String OVERVIEW = SCOPE + "/overview";
    private static final String BUYERS = SCOPE + "/buyers";
    private static final String CHANGES = SCOPE + "/changes";
    private static final String RECORDS = SCOPE + "/records";
    private static final String OUT_OF_SCOPE = SCOPE + "/monitor/out-of-scope-requests";
    private static final String FREQUENT = SCOPE + "/monitor/frequent-changes";
    private static final String LOW_POOLS = SCOPE + "/monitor/low-pools";
    private static final String APPLICATIONS = "/api/biz/admin/qualification-applications";

    private static final long JIA = 9_630_201L;
    private static final long YI = 9_630_202L;
    /** 只出现在监控数据里的一家，没有资格、没有企业档案。 */
    private static final long BING = 9_630_203L;
    private static final long NOBODY = 9_630_209L;
    private static final String IN_ENTERPRISES = "(9630201, 9630202, 9630203, 9630209)";
    private static final String JIA_NAME = "接口测试范围甲钢铁有限公司";

    /** 能操作的两个账号：运营、超级管理员。 */
    private static final String FIRST = "op_operator";
    private static final String SECOND = "op_super";
    private static final String AUDITOR = "op_auditor";

    private static final byte[] PDF = "%PDF-1.4\n% 测试用的证明材料\n".getBytes(StandardCharsets.UTF_8);

    /** 把执行以后发出来的“范围变更”事件收起来。 */
    @TestConfiguration(proxyBeanMethods = false)
    static class ScopeEvents {

        static final List<VisibleScopeChanged> RECEIVED = new CopyOnWriteArrayList<>();

        @EventListener
        void on(VisibleScopeChanged event) {
            RECEIVED.add(event);
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notifications;

    @Autowired
    private QualificationApplicationService mills;

    @Autowired
    private ScopeChangeService scopeChanges;

    @Autowired
    private ScopeChangeExecutor executor;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private QualificationScopeQueries scopeQueries;

    private JdbcTemplate admin;
    private ScopeApiClient client;

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
        client = new ScopeApiClient(port);
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
        notifications.clear();
        ScopeEvents.RECEIVED.clear();
    }

    @AfterAll
    void deleteRows() {
        for (String table : List.of("scope_change_record", "scope_change_category", "scope_change",
                "scope_out_request_daily")) {
            admin.update("DELETE FROM " + table + " WHERE enterprise_id IN " + IN_ENTERPRISES);
        }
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
    }

    // ---------------------------------------------------------------- 辅助

    private static <T> T asMill(long enterpriseId, Supplier<T> work) {
        RequestContext.setCurrentUser(new CurrentUser(enterpriseId * 10 + 3, enterpriseId, PortalSide.UPSTREAM,
                Set.of(Role.UP_ADMIN.code()), "up-admin-" + enterpriseId, "接口测试的企业管理员"));
        try {
            return work.get();
        } finally {
            RequestContext.clear();
        }
    }

    /** 品类树里在受理范围内、有品名的钢材大类，按品类树的顺序。 */
    private List<CategoryOption> steelCategories() {
        List<CategoryOption> found = asMill(JIA, () -> mills.options().categories().stream()
                .filter(option -> option.steel() && option.accepted() && !option.products().isEmpty()).toList());
        assertThat(found).as("品类树里要有三个以上带品名的钢材大类").hasSizeGreaterThanOrEqualTo(3);
        return found;
    }

    private long upload() {
        return mills.upload("证明.pdf", "application/pdf", PDF).materialId();
    }

    /** 这家企业申报品类树里前两个钢材大类，初审通过、另一人复核通过。返回登记的两个大类的编码。 */
    private List<String> qualified(long enterpriseId) {
        List<CategoryOption> categories = steelCategories().subList(0, 2);
        String applicationId = asMill(enterpriseId, () -> {
            List<DeclaredMaterial> materials = new ArrayList<>();
            for (long item : new long[] {1, 2, 5}) {
                materials.add(new DeclaredMaterial(upload(), item, null));
            }
            categories.forEach(category -> materials.add(new DeclaredMaterial(upload(), 7, category.code())));
            return Long.toString(mills.submit(new QualificationSubmission(
                    categories.stream().map(category -> new DeclaredCategory(category.code(),
                            List.of(category.products().get(0).productId()))).toList(),
                    List.of(new DeclaredBrand("接口测试范围牌" + enterpriseId,
                            categories.stream().map(CategoryOption::code).toList(),
                            BrandProofType.TRADEMARK_CERTIFICATE, List.of())),
                    materials, List.of(), true)).application().application().applicationId());
        });
        passQualification(applicationId, LocalDate.now().plusYears(1).toString());
        return categories.stream().map(CategoryOption::code).toList();
    }

    /** 资格申请初审通过（照详情里申报的逐项填）、另一人复核通过。资格变更的申请不填有效期。 */
    private void passQualification(String applicationId, String validTo) {
        String path = APPLICATIONS + "/" + applicationId;
        JsonNode detail = client.get(FIRST, path).ok().data().get("application");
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
        if (validTo != null) {
            body.put("validTo", validTo);
        }
        client.post(FIRST, path + "/first-review", body).ok();
        client.post(SECOND, path + "/second-review", Map.of("result", "PASS", "basis", "复核无异议")).ok();
    }

    private static Map<String, Object> reduceBody(List<String> codes, String reason, String effectiveDate,
            Boolean confirmed) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryCodes", codes);
        if (reason != null) {
            body.put("reason", reason);
        }
        if (effectiveDate != null) {
            body.put("effectiveDate", effectiveDate);
        }
        if (confirmed != null) {
            body.put("impactConfirmed", confirmed);
        }
        return body;
    }

    private static String reduceOf(long enterpriseId) {
        return SCOPE + "/enterprises/" + enterpriseId + "/reduce";
    }

    private static String change(String changeId) {
        return CHANGES + "/" + changeId;
    }

    private static String tomorrow() {
        return LocalDate.now().plusDays(1).toString();
    }

    /** FIRST 给这家企业发起减少一个大类，生效日明天。返回变更单标识。 */
    private String initiated(long enterpriseId, String code) {
        return client.post(FIRST, reduceOf(enterpriseId), reduceBody(List.of(code), "年度复核不通过", tomorrow(),
                true)).ok().data().get("changeId").asText();
    }

    private String statusOf(String changeId) {
        return admin.queryForObject("SELECT status FROM scope_change WHERE change_id = ?", String.class,
                Long.parseLong(changeId));
    }

    private List<Row> audited() {
        return audit.of(AuditAction.VISIBLE_SCOPE_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS).toList();
    }

    /** 在各购买主体的可见范围里一页一页找这家企业的购买主体。 */
    private JsonNode buyerScopeOf(String buyerName) {
        String cursor = null;
        for (int page = 0; page < 100; page++) {
            JsonNode data = client.get(FIRST, BUYERS + "?pageSize=50" + (cursor == null ? "" : "&cursor=" + cursor))
                    .ok().data();
            for (JsonNode item : data.get("items")) {
                if (item.get("buyerName").asText().equals(buyerName)) {
                    return item;
                }
            }
            if (!data.hasNonNull("nextCursor")) {
                break;
            }
            cursor = data.get("nextCursor").asText();
        }
        throw new AssertionError("可见范围列表里没有找到 " + buyerName);
    }

    private static JsonNode categoryOf(JsonNode buyerScope, String code) {
        for (JsonNode category : buyerScope.get("categories")) {
            if (category.get("categoryCode").asText().equals(code)) {
                return category;
            }
        }
        throw new AssertionError("这个购买主体的可见范围里没有 " + code);
    }

    /** 直接写一张已执行的变更单（只给监控用，不走流程）。 */
    private void executedChange(long changeId, long enterpriseId, String type, String code, LocalDate effective) {
        admin.update("INSERT INTO scope_change (change_id, change_no, buyer_id, buyer_name, enterprise_id, "
                + "enterprise_name, qualification_id, change_type, origin, status, status_version, effective_date, "
                + "impact_available, submitted_by, submitted_by_name, submitted_at, executed_at, created_at, "
                + "updated_at) VALUES (?, ?, 9630299, '接口测试范围丙', ?, '接口测试范围丙', 9630298, ?, 'MILL', "
                + "'EXECUTED', 4, ?, 0, 96302033, '接口测试的企业管理员', NOW(3), NOW(3), NOW(3), NOW(3))", changeId,
                "SC-IT-" + changeId, enterpriseId, type, java.sql.Date.valueOf(effective));
        admin.update("INSERT INTO scope_change_category (change_id, category_code, enterprise_id, steel, product_ids, "
                + "created_at, updated_at) VALUES (?, ?, ?, 1, '', NOW(3), NOW(3))", changeId, code, enterpriseId);
    }

    // ---------------------------------------------------------------- 调度

    @Test
    void 业务后台里到生效日执行的调度在跑_五分钟一遍() {
        assertThat(context.getEnvironment().getProperty("sdp.enterprise.scope.execute-interval")).isEqualTo("5m");
        assertThat(context.getBeansOfType(ScopeChangeExecuteScheduler.class).values())
                .hasSize(1).allSatisfy(scheduler -> assertThat(scheduler.isRunning()).isTrue());
    }

    // ---------------------------------------------------------------- 登录、权限

    @Test
    void 没有登录_1101() {
        for (String path : List.of(OVERVIEW, BUYERS, CHANGES, change("1"), RECORDS, OUT_OF_SCOPE, FREQUENT,
                LOW_POOLS)) {
            client.get(null, path).as(path).denied(401, 1101);
        }
        client.post(null, reduceOf(JIA) + "-preview", reduceBody(List.of("X"), null, null, null)).denied(401, 1101);
        client.post(null, reduceOf(JIA), reduceBody(List.of("X"), "原因", tomorrow(), true)).denied(401, 1101);
        client.post(null, change("1") + "/review", Map.of("approve", true)).denied(401, 1101);
        client.post(null, change("1") + "/withdraw", null).denied(401, 1101);
    }

    @ParameterizedTest
    @ValueSource(strings = {"op_master", "op_quality", "op_finance", "up_admin", "dn_admin"})
    void 运营_超级管理员_安全审计员以外的人_看不了也动不了_1102(String account) {
        String code = qualified(JIA).get(0);
        String changeId = initiated(JIA, code);

        for (String path : List.of(OVERVIEW, BUYERS, CHANGES, change(changeId), RECORDS, OUT_OF_SCOPE, FREQUENT,
                LOW_POOLS)) {
            client.get(account, path).as(path).denied(403, 1102);
        }
        client.post(account, reduceOf(JIA) + "-preview", reduceBody(List.of(code), null, null, null))
                .denied(403, 1102);
        client.post(account, reduceOf(JIA), reduceBody(List.of(code), "原因", tomorrow(), true)).denied(403, 1102);
        client.post(account, change(changeId) + "/review", Map.of("approve", true)).denied(403, 1102);
        client.post(account, change(changeId) + "/withdraw", null).denied(403, 1102);
        assertThat(statusOf(changeId)).isEqualTo("PENDING_REVIEW");
    }

    @Test
    void 安全审计员_八个查询都能看_四个操作都不行() {
        String code = qualified(JIA).get(0);
        String changeId = initiated(JIA, code);

        for (String path : List.of(OVERVIEW, BUYERS, CHANGES, change(changeId), RECORDS, OUT_OF_SCOPE, FREQUENT,
                LOW_POOLS)) {
            client.get(AUDITOR, path).as(path).ok();
        }
        JsonNode detail = client.get(AUDITOR, change(changeId)).ok().data();
        assertThat(detail.get("reviewable").asBoolean()).as("只读的人看到的是不能复核").isFalse();
        assertThat(detail.get("withdrawable").asBoolean()).isFalse();
        client.post(AUDITOR, reduceOf(JIA) + "-preview", reduceBody(List.of(code), null, null, null))
                .denied(403, 1102);
        client.post(AUDITOR, reduceOf(JIA), reduceBody(List.of(code), "原因", tomorrow(), true)).denied(403, 1102);
        client.post(AUDITOR, change(changeId) + "/review", Map.of("approve", true)).denied(403, 1102);
        client.post(AUDITOR, change(changeId) + "/withdraw", null).denied(403, 1102);
        assertThat(statusOf(changeId)).isEqualTo("PENDING_REVIEW");
    }

    // ---------------------------------------------------------------- 运营发起减少、复核、执行

    @Test
    void 运营发起减少_另一人复核通过_到生效日执行_可见范围跟着变_发范围变更事件() {
        List<String> codes = qualified(JIA);
        String removed = codes.get(1);
        audit.clear();
        notifications.clear();

        JsonNode preview = client.post(FIRST, reduceOf(JIA) + "-preview",
                reduceBody(List.of(removed), null, null, null)).ok().data();
        assertThat(fieldNames(preview)).containsExactly("categories", "total");
        assertThat(texts(preview.get("categories"), "categoryCode")).containsExactly(removed);
        assertThat(preview.get("total").get("available").asBoolean()).as("数据池还没有来源").isFalse();
        assertThat(preview.get("total").get("poolEnterprises").isNull()).isTrue();

        JsonNode created = client.post(FIRST, reduceOf(JIA),
                reduceBody(List.of(removed), "年度复核：这个大类已经停产", tomorrow(), true)).ok().data();
        String changeId = created.get("changeId").asText();
        assertThat(created.get("type").asText()).isEqualTo("REDUCE");
        assertThat(created.get("origin").asText()).isEqualTo("OPERATOR");
        assertThat(created.get("status").asText()).isEqualTo("PENDING_REVIEW");
        assertThat(created.get("enterpriseId").asText()).isEqualTo(Long.toString(JIA));
        assertThat(created.get("enterpriseName").asText()).isEqualTo(JIA_NAME);
        assertThat(created.get("effectiveDate").asText()).isEqualTo(tomorrow());
        assertThat(created.get("submittedByName").asText()).isEqualTo("虚构用户31");
        assertThat(created.get("reviewable").asBoolean()).as("发起人自己不能复核").isFalse();
        assertThat(created.get("withdrawable").asBoolean()).isTrue();
        assertThat(texts(created.get("records"), "action")).containsExactly("SUBMIT");
        Row submitted = audited().get(0);
        assertThat(submitted.event().targetEnterpriseId()).as("平台的人动企业的数据要填被操作的企业").isEqualTo(JIA);
        assertThat(submitted.actor().name()).isEqualTo(FIRST);
        assertThat(notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);

        JsonNode pending = categoryOf(buyerScopeOf(JIA_NAME), removed);
        assertThat(pending.get("state").asText()).isEqualTo("PENDING_REMOVAL");
        assertThat(pending.get("pendingChangeId").asText()).isEqualTo(changeId);

        JsonNode other = client.get(SECOND, change(changeId)).ok().data();
        assertThat(other.get("reviewable").asBoolean()).isTrue();
        assertThat(other.get("withdrawable").asBoolean()).as("不是发起人不能撤回").isFalse();
        client.post(FIRST, change(changeId) + "/review", Map.of("approve", true)).as("发起人自己复核")
                .denied(409, 3921);
        client.post(SECOND, change(changeId) + "/review",
                Map.of("approve", true, "effectiveDate", LocalDate.now().minusDays(1).toString()))
                .as("生效日早于今天").denied(400, 3920);
        assertThat(statusOf(changeId)).isEqualTo("PENDING_REVIEW");

        String later = LocalDate.now().plusDays(3).toString();
        JsonNode approved = client.post(SECOND, change(changeId) + "/review",
                Map.of("approve", true, "effectiveDate", later, "note", "同意")).ok().data();
        assertThat(approved.get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(approved.get("effectiveDate").asText()).isEqualTo(later);
        assertThat(approved.get("reviewerName").asText()).isEqualTo("虚构用户36");
        assertThat(texts(approved.get("records"), "action")).containsExactly("SUBMIT", "REVIEW_APPROVE");
        assertThat(notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS)).as("通知厂家已复核").hasSize(1);
        assertThat(scopeQueries.categoryCodesOfEnterprise(JIA)).as("没到生效日，可见范围不变")
                .containsExactlyInAnyOrderElementsOf(codes);
        assertThat(ScopeEvents.RECEIVED).isEmpty();
        client.post(SECOND, change(changeId) + "/review", Map.of("approve", true)).as("已经复核过")
                .denied(409, 3911);
        client.post(FIRST, change(changeId) + "/withdraw", null).as("复核以后不能撤回").denied(409, 3911);

        assertThat(executor.executeIfDue(Long.parseLong(changeId))).as("没到生效日不执行").isFalse();
        admin.update("UPDATE scope_change SET effective_date = CURRENT_DATE WHERE change_id = ?",
                Long.parseLong(changeId));
        assertThat(executor.executeIfDue(Long.parseLong(changeId))).isTrue();

        JsonNode executed = client.get(FIRST, change(changeId)).ok().data();
        assertThat(executed.get("status").asText()).isEqualTo("EXECUTED");
        assertThat(executed.has("executedAt")).isTrue();
        assertThat(texts(executed.get("records"), "action")).containsExactly("SUBMIT", "REVIEW_APPROVE", "EXECUTE");
        assertThat(scopeQueries.categoryCodesOfEnterprise(JIA)).as("执行以后可见范围里没有这个大类了")
                .containsExactly(codes.get(0));
        assertThat(ScopeEvents.RECEIVED).hasSize(1);
        VisibleScopeChanged event = ScopeEvents.RECEIVED.get(0);
        assertThat(event.enterpriseId()).isEqualTo(JIA);
        assertThat(event.changeId()).isEqualTo(Long.parseLong(changeId));
        assertThat(event.type()).isEqualTo(ScopeChangeType.REDUCE);
        assertThat(event.reduced()).isTrue();
        assertThat(notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS)).as("再通知厂家已生效").hasSize(2);
        JsonNode scope = buyerScopeOf(JIA_NAME);
        assertThat(texts(scope.get("categories"), "categoryCode")).containsExactly(codes.get(0));
        assertThat(scope.get("pendingChanges").asInt()).isZero();
    }

    @Test
    void 复核通过时生效日就是今天_当场执行() {
        List<String> codes = qualified(JIA);
        String changeId = initiated(JIA, codes.get(0));

        JsonNode approved = client.post(SECOND, change(changeId) + "/review",
                Map.of("approve", true, "effectiveDate", LocalDate.now().toString())).ok().data();

        assertThat(approved.get("status").asText()).isEqualTo("EXECUTED");
        assertThat(texts(approved.get("records"), "action")).containsExactly("SUBMIT", "REVIEW_APPROVE", "EXECUTE");
        assertThat(scopeQueries.categoryCodesOfEnterprise(JIA)).containsExactly(codes.get(1));
        assertThat(ScopeEvents.RECEIVED).hasSize(1);
    }

    @Test
    void 复核驳回要写原因_驳回以后大类放开_可以重新发起() {
        String code = qualified(JIA).get(0);
        String changeId = initiated(JIA, code);

        client.post(SECOND, change(changeId) + "/review", Map.of("approve", false)).as("没写原因").denied(400, 3922);
        client.post(SECOND, change(changeId) + "/review", Map.of("approve", false, "note", "   ")).as("原因是空白")
                .denied(400, 3922);
        client.post(SECOND, change(changeId) + "/review", Map.of("note", "x")).as("没说通过还是驳回")
                .denied(400, 2002);
        JsonNode rejected = client.post(SECOND, change(changeId) + "/review",
                Map.of("approve", false, "note", "依据不足")).ok().data();

        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("reviewNote").asText()).isEqualTo("依据不足");
        assertThat(texts(rejected.get("records"), "action")).containsExactly("SUBMIT", "REVIEW_REJECT");
        assertThat(categoryOf(buyerScopeOf(JIA_NAME), code).get("state").asText()).isEqualTo("EFFECTIVE");
        assertThat(notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS)).as("驳回不通知厂家已复核").isEmpty();
        initiated(JIA, code);
    }

    @Test
    void 撤回_只有发起的运营本人能撤_厂家发起的运营撤不了() {
        List<String> codes = qualified(JIA);
        String changeId = initiated(JIA, codes.get(0));

        client.post(SECOND, change(changeId) + "/withdraw", null).as("不是发起人").denied(409, 3919);
        JsonNode withdrawn = client.post(FIRST, change(changeId) + "/withdraw", null).ok().data();
        assertThat(withdrawn.get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(texts(withdrawn.get("records"), "action")).containsExactly("SUBMIT", "WITHDRAW");
        client.post(FIRST, change(changeId) + "/withdraw", null).as("已撤回的").denied(409, 3911);

        ChangeView byMill = asMill(JIA, () -> scopeChanges.submitReduce(List.of(codes.get(0)), "停产", true));
        String millChange = Long.toString(byMill.change().changeId());
        JsonNode detail = client.get(FIRST, change(millChange)).ok().data();
        assertThat(detail.get("origin").asText()).isEqualTo("MILL");
        assertThat(detail.get("reviewable").asBoolean()).isTrue();
        assertThat(detail.get("withdrawable").asBoolean()).isFalse();
        client.post(FIRST, change(millChange) + "/withdraw", null).as("厂家发起的由厂家撤回").denied(409, 3919);
        assertThat(statusOf(millChange)).isEqualTo("PENDING_REVIEW");
    }

    @Test
    void 发起减少_各种不行的() {
        List<String> codes = qualified(JIA);
        String code = codes.get(0);
        String path = reduceOf(JIA);

        client.post(FIRST, path, reduceBody(List.of(code), null, tomorrow(), true)).as("没带原因").denied(400, 2002);
        client.post(FIRST, path, reduceBody(List.of(code), "  ", tomorrow(), true)).as("原因是空白").denied(400, 3924);
        client.post(FIRST, path, reduceBody(List.of(code), "原因", null, true)).as("没带生效日").denied(400, 2002);
        client.post(FIRST, path, reduceBody(List.of(code), "原因", LocalDate.now().minusDays(1).toString(), true))
                .as("生效日早于今天").denied(400, 3920);
        client.post(FIRST, path, reduceBody(List.of(code), "原因", "明天", true)).as("生效日不是日期")
                .denied(400, 2003);
        client.post(FIRST, path, reduceBody(List.of(code), "原因", tomorrow(), false)).as("没有确认受影响的内容")
                .denied(400, 3915);
        client.post(FIRST, path, reduceBody(List.of(), "原因", tomorrow(), true)).as("没选大类").denied(400, 2002);
        client.post(FIRST, path, reduceBody(List.of("NOT_REGISTERED"), "原因", tomorrow(), true))
                .as("不是这家企业有效的大类").denied(400, 3913);
        client.post(FIRST, path, reduceBody(codes, "原因", tomorrow(), true)).as("减完一个不剩").denied(409, 3914);
        client.post(FIRST, path + "-preview", reduceBody(codes, null, null, null)).as("预览也一样")
                .denied(409, 3914);
        client.post(FIRST, reduceOf(NOBODY), reduceBody(List.of(code), "原因", tomorrow(), true))
                .as("这家企业没有厂家资格").denied(404, 3918);
        client.post(FIRST, SCOPE + "/enterprises/abc/reduce", reduceBody(List.of(code), "原因", tomorrow(), true))
                .as("企业标识不对").denied(400, 2003);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM scope_change WHERE enterprise_id IN "
                + IN_ENTERPRISES, Integer.class)).isZero();

        initiated(JIA, code);
        client.post(SECOND, path, reduceBody(List.of(code), "原因", tomorrow(), true)).as("已经有一张没办完的")
                .denied(409, 3916);
    }

    // ---------------------------------------------------------------- 厂家申请增加

    @Test
    void 厂家申请增加_资格审核通过以后进待复核_复核通过到生效日登记_可见范围多一个大类() {
        List<String> codes = qualified(JIA);
        CategoryOption wanted = steelCategories().get(2);
        try {
            ChangeView submitted = asMill(JIA, () -> scopeChanges.submitAdd(
                    List.of(new AddCategory(wanted.code(), List.of(wanted.products().get(0).productId()))),
                    List.of(new AddMaterial(upload(), 7, wanted.code())), "新产线投产", true));
            String changeId = Long.toString(submitted.change().changeId());
            String applicationId = Long.toString(submitted.change().applicationId());

            JsonNode waiting = client.get(FIRST, change(changeId)).ok().data();
            assertThat(waiting.get("type").asText()).isEqualTo("ADD");
            assertThat(waiting.get("status").asText()).isEqualTo("PENDING_QUALIFICATION");
            assertThat(waiting.get("applicationId").asText()).isEqualTo(applicationId);
            assertThat(waiting.get("reviewable").asBoolean()).as("资格审核出结论以前不能复核").isFalse();
            client.post(SECOND, change(changeId) + "/review", Map.of("approve", true)).as("还在待资格审核")
                    .denied(409, 3911);
            assertThat(categoryOf(buyerScopeOf(JIA_NAME), wanted.code()).get("state").asText())
                    .isEqualTo("APPLYING");

            passQualification(applicationId, null);

            JsonNode pending = client.get(SECOND, change(changeId)).ok().data();
            assertThat(pending.get("status").asText()).isEqualTo("PENDING_REVIEW");
            assertThat(pending.get("reviewable").asBoolean()).isTrue();
            assertThat(texts(pending.get("records"), "action")).containsExactly("SUBMIT", "QUALIFICATION_PASS");
            assertThat(scopeQueries.categoryCodesOfEnterprise(JIA)).as("资格审核通过还不算登记")
                    .containsExactlyInAnyOrderElementsOf(codes);

            JsonNode executed = client.post(SECOND, change(changeId) + "/review", Map.of("approve", true)).ok()
                    .data();
            assertThat(executed.get("status").asText()).as("增加的没有另定生效日，当天生效").isEqualTo("EXECUTED");
            assertThat(executed.get("effectiveDate").asText()).isEqualTo(LocalDate.now().toString());
            assertThat(scopeQueries.categoryCodesOfEnterprise(JIA))
                    .containsExactlyInAnyOrder(codes.get(0), codes.get(1), wanted.code());
            assertThat(ScopeEvents.RECEIVED).hasSize(1);
            assertThat(ScopeEvents.RECEIVED.get(0).type()).isEqualTo(ScopeChangeType.ADD);
            assertThat(ScopeEvents.RECEIVED.get(0).reduced()).isFalse();
            JsonNode added = categoryOf(buyerScopeOf(JIA_NAME), wanted.code());
            assertThat(added.get("state").asText()).isEqualTo("EFFECTIVE");
        } finally {
            deleteRows();
        }
    }

    // ---------------------------------------------------------------- 列表、详情、记录

    @Test
    void 变更单列表_按类型状态名称筛_一页一页取_详情和记录() {
        List<String> jia = qualified(JIA);
        List<String> yi = qualified(YI);
        String first = initiated(JIA, jia.get(0));
        String second = initiated(YI, yi.get(0));
        client.post(SECOND, change(second) + "/review", Map.of("approve", false, "note", "依据不足")).ok();
        String third = initiated(YI, yi.get(1));

        JsonNode all = client.get(FIRST, CHANGES + "?keyword=接口测试范围&pageSize=100").ok().data();
        assertThat(fieldNames(all)).containsExactly("items", "nextCursor");
        assertThat(all.get("nextCursor").isNull()).as("一页装得下，没有下一页").isTrue();
        assertThat(texts(all.get("items"), "changeId")).as("新的在前").containsExactly(third, second, first);
        JsonNode item = all.get("items").get(0);
        assertThat(item.has("records")).as("列表里不带操作记录").isFalse();
        assertThat(texts(item.get("categories"), "categoryCode")).containsExactly(yi.get(1));

        assertThat(texts(client.get(FIRST, CHANGES + "?keyword=接口测试范围&status=PENDING_REVIEW").ok().data()
                .get("items"), "changeId")).containsExactly(third, first);
        assertThat(texts(client.get(FIRST, CHANGES + "?keyword=接口测试范围&status=REJECTED&type=REDUCE").ok().data()
                .get("items"), "changeId")).containsExactly(second);
        assertThat(client.get(FIRST, CHANGES + "?keyword=接口测试范围&type=ADD").ok().data().get("items")).isEmpty();
        assertThat(texts(client.get(FIRST, CHANGES + "?keyword=接口测试范围甲").ok().data().get("items"),
                "changeId")).containsExactly(first);

        JsonNode one = client.get(FIRST, CHANGES + "?keyword=接口测试范围&pageSize=1").ok().data();
        assertThat(texts(one.get("items"), "changeId")).containsExactly(third);
        JsonNode rest = client.get(FIRST, CHANGES + "?keyword=接口测试范围&pageSize=2&cursor="
                + one.get("nextCursor").asText()).ok().data();
        assertThat(texts(rest.get("items"), "changeId")).containsExactly(second, first);
        assertThat(rest.get("nextCursor").isNull()).as("取完了，照契约给 null").isTrue();

        client.get(FIRST, CHANGES + "?status=NO_SUCH").denied(400, 2003);
        client.get(FIRST, CHANGES + "?type=NO_SUCH").denied(400, 2003);
        client.get(FIRST, CHANGES + "?pageSize=0").denied(400, 2003);
        client.get(FIRST, CHANGES + "?pageSize=101").denied(400, 2003);
        client.get(FIRST, CHANGES + "?cursor=not-a-cursor").denied(400, 2003);
        client.get(FIRST, change("963000000000000001")).denied(404, 3910);
        client.get(FIRST, change("abc")).denied(400, 2003);

        JsonNode records = client.get(FIRST, RECORDS + "?pageSize=4").ok().data();
        assertThat(texts(records.get("items"), "changeId")).as("操作记录新的在前，这四条都是刚才做的")
                .containsExactly(third, second, second, first);
        assertThat(texts(records.get("items"), "action")).containsExactly("SUBMIT", "REVIEW_REJECT", "SUBMIT",
                "SUBMIT");
        assertThat(fieldNames(records.get("items").get(1))).containsExactly("recordId", "changeId", "changeNo",
                "buyerName", "enterpriseName", "action", "toStatus", "operatorName", "note", "createdAt");
        client.get(FIRST, RECORDS + "?pageSize=101").denied(400, 2003);
    }

    // ---------------------------------------------------------------- 可见范围、指标卡、监控

    @Test
    void 各购买主体的可见范围_带大类的来源和有效期_一页最多五十个() {
        List<String> codes = qualified(JIA);

        JsonNode scope = buyerScopeOf(JIA_NAME);

        assertThat(fieldNames(scope)).containsExactly("buyerId", "buyerName", "buyerType", "memberCount",
                "categories", "poolEnterprises", "pendingChanges");
        assertThat(scope.get("buyerType").asText()).isEqualTo("SINGLE");
        assertThat(scope.get("memberCount").asInt()).isEqualTo(1);
        assertThat(scope.get("poolEnterprises").isNull()).as("数据池还没有来源").isTrue();
        assertThat(texts(scope.get("categories"), "categoryCode")).containsExactlyInAnyOrderElementsOf(codes);
        JsonNode category = categoryOf(scope, codes.get(0));
        assertThat(category.get("sourceEnterpriseId").asText()).isEqualTo(Long.toString(JIA));
        assertThat(category.get("sourceKind").asText()).isEqualTo("SELF");
        assertThat(category.get("state").asText()).isEqualTo("EFFECTIVE");
        assertThat(category.get("validTo").asText()).isEqualTo(LocalDate.now().plusYears(1).toString());
        assertThat(category.get("categoryPool").isNull()).isTrue();

        assertThat(client.get(FIRST, BUYERS + "?pageSize=1").ok().data().get("items")).hasSize(1);
        client.get(FIRST, BUYERS + "?pageSize=51").denied(400, 2003);
        client.get(FIRST, BUYERS + "?pageSize=0").denied(400, 2003);
        client.get(FIRST, BUYERS + "?cursor=not-a-cursor").denied(400, 2003);
    }

    @Test
    void 指标卡和三项监控() {
        JsonNode before = client.get(FIRST, OVERVIEW).ok().data();
        assertThat(fieldNames(before)).containsExactly("pendingQualification", "pendingReview", "pendingEffective",
                "outOfScopeRequests", "outOfScopeEnterprises", "frequentChangeEnterprises", "lowPoolAvailable",
                "lowPoolBuyers");
        assertThat(before.get("lowPoolAvailable").asBoolean()).as("数据池还没有来源").isFalse();
        assertThat(before.get("lowPoolBuyers").isNull()).isTrue();

        List<String> codes = qualified(JIA);
        initiated(JIA, codes.get(0));
        admin.update("INSERT INTO scope_out_request_daily (stat_date, enterprise_id, account_key, category_code, "
                + "entry, enterprise_name, account_label, request_count, last_at, created_at, updated_at) VALUES "
                + "(CURRENT_DATE, ?, 'U:96302033', 'IT_SCOPE_OUT', 'EXPORT', '接口测试范围丙', '接口测试的分析员', 4, "
                + "NOW(3), NOW(3), NOW(3)), "
                + "(DATE_SUB(CURRENT_DATE, INTERVAL 1 DAY), ?, 'U:96302033', 'IT_SCOPE_OUT', 'EXPORT', "
                + "'接口测试范围丙', '接口测试的分析员', 3, NOW(3), NOW(3), NOW(3)), "
                + "(DATE_SUB(CURRENT_DATE, INTERVAL 30 DAY), ?, 'U:96302033', 'IT_SCOPE_OUT', 'EXPORT', "
                + "'接口测试范围丙', '接口测试的分析员', 100, NOW(3), NOW(3), NOW(3))", BING, BING, BING);
        executedChange(9_630_203_001L, BING, "ADD", "IT_SCOPE_FREQ", LocalDate.now().minusDays(20));
        executedChange(9_630_203_002L, BING, "REDUCE", "IT_SCOPE_FREQ", LocalDate.now().minusDays(2));

        JsonNode after = client.get(SECOND, OVERVIEW).ok().data();
        assertThat(after.get("pendingReview").asInt() - before.get("pendingReview").asInt()).isEqualTo(1);
        assertThat(after.get("outOfScopeRequests").asInt() - before.get("outOfScopeRequests").asInt())
                .as("窗口外的 100 次不算").isEqualTo(7);
        assertThat(after.get("outOfScopeEnterprises").asInt() - before.get("outOfScopeEnterprises").asInt())
                .isEqualTo(1);
        assertThat(after.get("frequentChangeEnterprises").asInt() - before.get("frequentChangeEnterprises").asInt())
                .isEqualTo(1);

        JsonNode out = client.get(AUDITOR, OUT_OF_SCOPE).ok().data();
        assertThat(fieldNames(out)).containsExactly("windowDays", "items");
        assertThat(out.get("windowDays").asInt()).isEqualTo(7);
        JsonNode mine = null;
        for (JsonNode candidate : out.get("items")) {
            if (candidate.get("enterpriseId").asText().equals(Long.toString(BING))) {
                mine = candidate;
            }
        }
        assertThat(mine).as("范围外请求里有这家").isNotNull();
        assertThat(fieldNames(mine)).containsExactly("enterpriseId", "enterpriseName", "account", "categoryCode",
                "categoryName", "entry", "count", "lastAt");
        assertThat(mine.get("count").asInt()).isEqualTo(7);
        assertThat(mine.get("account").asText()).isEqualTo("接口测试的分析员");
        assertThat(mine.get("entry").asText()).as("入口给的是叫法，照契约").isEqualTo("导出");

        JsonNode frequent = client.get(FIRST, FREQUENT).ok().data();
        assertThat(fieldNames(frequent)).containsExactly("windowDays", "threshold", "items");
        assertThat(frequent.get("windowDays").asInt()).isEqualTo(90);
        assertThat(frequent.get("threshold").asInt()).isEqualTo(2);
        JsonNode found = null;
        for (JsonNode candidate : frequent.get("items")) {
            if (candidate.get("enterpriseId").asText().equals(Long.toString(BING))) {
                found = candidate;
            }
        }
        assertThat(found).as("反复增减里有这家").isNotNull();
        assertThat(found.get("categoryCode").asText()).isEqualTo("IT_SCOPE_FREQ");
        assertThat(texts(found.get("steps"), "type")).containsExactly("ADD", "REDUCE");
        assertThat(texts(found.get("steps"), "executedOn")).containsExactly(
                LocalDate.now().minusDays(20).toString(), LocalDate.now().minusDays(2).toString());

        JsonNode low = client.get(FIRST, LOW_POOLS).ok().data();
        assertThat(fieldNames(low)).containsExactly("available", "items");
        assertThat(low.get("available").asBoolean()).as("数据池还没有来源，如实说没有，不编数").isFalse();
        assertThat(low.get("items")).isEmpty();
    }
}
