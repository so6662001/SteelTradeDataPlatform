package com.sdp.app.biz.listing;

import static com.sdp.app.biz.listing.ListingApiClient.fieldNames;
import static com.sdp.app.biz.listing.ListingApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.listing.ListingApiClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.listing.CategoryShare;
import com.sdp.enterprise.listing.DeclarationCheckService;
import com.sdp.enterprise.listing.ListingCoverage;
import com.sdp.enterprise.listing.ListingMode;
import com.sdp.enterprise.listing.ListingService;
import com.sdp.enterprise.listing.MonthlyShares;
import com.sdp.enterprise.listing.ProfileSubmission;
import com.sdp.enterprise.listing.SteelScaleBand;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 运营的上架审核六个接口和申报核对三个接口，在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、
 * 业务库里正式的表。审计和通知是放在内存里的替身。所在地问的是真的行政区划字典；经营大类用照原型抄的清单。
 *
 * <p>数据是这个测试自己写进正式表的三家企业，企业标识在测试专用段的 9525901 到 9525903，名称都以“接口测试上架”开头：
 * 企业档案、板块状态、通过了的准入申请直接写进表里，上架申请和申报核对的结果用模块里的服务做出来
 * （以这家企业的企业管理员的身份调 {@link ListingService#apply}；核对调内部入口 {@link DeclarationCheckService#check}）。
 * 每个测试开头清一遍再写，全部结束再清一遍。列表里可能有别的测试留下的企业，所以看列表只断言自己的那几家在不在。
 * 状态机、规则的各个分支在模块的测试（ListingReviewIT、DeclarationCheckServiceIT）里测，这里测的是接口这一层。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "sdp.enterprise.admission.category-source=prototype",
                "sdp.ports.enterprise-certification.provider=stub",
                "sdp.ports.enterprise-certification.stub.enterprises[0].enterprise-id=9600311",
                "sdp.ports.enterprise-certification.stub.enterprises[0].name=接口测试上架以后才认证的厂家有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[0].credit-code=91T000000009600311"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminListingApiTest {

    private static final String LISTINGS = "/api/biz/admin/listings";
    private static final String CHECKS = "/api/biz/admin/declaration-checks";

    /** 申请了实名上架，等待审核。 */
    private static final long PENDING = 9_525_901L;
    /** 申请了只对指定厂家可见，等待审核。 */
    private static final long DESIGNATED = 9_525_902L;
    /** 没有上架记录，也没有核对结果。 */
    private static final long NOTHING = 9_525_903L;

    private static final List<Long> ENTERPRISES = List.of(PENDING, DESIGNATED, NOTHING);

    /** 上架以后才取得上游身份的厂家（S 线专用段里的企业标识）。它的档案、购买主体、别人在它那里的匿名编号测试里写、测试里删。 */
    private static final long LATER_MILL = 9_600_311L;

    private static final List<String> LISTING_TABLES = List.of("listing", "listing_target",
            "listing_anonymous_code", "listing_profile_version", "listing_category_declaration",
            "listing_change_log", "listing_declaration_check");

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate jdbc;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notifications;

    @Autowired
    private ListingService listingService;

    @Autowired
    private DeclarationCheckService checkService;

    @Autowired
    private EnterpriseProfileService profiles;

    private ListingApiClient client;

    @BeforeAll
    void connect() {
        client = new ListingApiClient(port);
    }

    @BeforeEach
    void prepare() {
        deleteRows();
        for (long enterpriseId : ENTERPRISES) {
            jdbc.update("INSERT INTO enterprise (enterprise_id, name, credit_code, upstream_identity, "
                    + "downstream_identity, enterprise_type, joined_at, certified_at, cert_synced_at, "
                    + "profile_version, created_at, updated_at) VALUES (?, ?, ?, 0, 1, 'TRADER', NOW(3), NOW(3), "
                    + "NOW(3), 1, NOW(3), NOW(3))", enterpriseId, nameOf(enterpriseId),
                    "91T00000000" + enterpriseId);
            jdbc.update("INSERT INTO enterprise_downstream_status (enterprise_id, status, status_version, "
                    + "status_changed_at, created_at, updated_at) VALUES (?, 'NORMAL', 1, NOW(3), NOW(3), NOW(3))",
                    enterpriseId);
            jdbc.update("INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, "
                    + "status_version, business_form, non_steel_only, source, certified_at_submit, submit_seq, "
                    + "submitted_by, submitted_by_name, first_submitted_at, submitted_at, conclusion, reviewed_by, "
                    + "reviewed_at, created_at, updated_at) VALUES (?, ?, ?, 'APPROVED', 1, 'TRADER', 0, "
                    + "'SELF_REGISTERED', 1, 1, 1, '联系人', NOW(3), NOW(3), 'APPROVE', 9100101, NOW(3), NOW(3), "
                    + "NOW(3))", applicationId(enterpriseId), enterpriseId, nameOf(enterpriseId));
            jdbc.update("INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, "
                    + "is_main, created_at) VALUES (?, 1, 'CONSTRUCTION_STEEL', 1, NOW(3))",
                    applicationId(enterpriseId));
        }
        apply(PENDING, ListingMode.REAL_NAME, null);
        apply(DESIGNATED, ListingMode.DESIGNATED, List.of(9_300_001L));
        audit.clear();
        notifications.clear();
    }

    @AfterAll
    void deleteRows() {
        jdbc.update("DELETE FROM listing_anonymous_code WHERE buyer_id IN "
                + "(SELECT buyer_id FROM buyer WHERE principal_enterprise_id = ?)", LATER_MILL);
        jdbc.update("DELETE FROM buyer WHERE principal_enterprise_id = ?", LATER_MILL);
        jdbc.update("DELETE FROM enterprise WHERE enterprise_id = ?", LATER_MILL);
        for (long enterpriseId : ENTERPRISES) {
            for (String table : LISTING_TABLES) {
                jdbc.update("DELETE FROM " + table + " WHERE enterprise_id = ?", enterpriseId);
            }
            jdbc.update("DELETE FROM downstream_admission_category WHERE application_id = ?",
                    applicationId(enterpriseId));
            for (String table : List.of("downstream_admission", "enterprise_downstream_status", "enterprise")) {
                jdbc.update("DELETE FROM " + table + " WHERE enterprise_id = ?", enterpriseId);
            }
        }
    }

    // ---------------------------------------------------------------- 辅助

    private static String nameOf(long enterpriseId) {
        return "接口测试上架" + enterpriseId + "钢贸有限公司";
    }

    private static long applicationId(long enterpriseId) {
        return enterpriseId + 9_525_000_000L;
    }

    /** 以这家企业的企业管理员的身份申请上架：画像在苏州，只有建筑钢材。 */
    private void apply(long enterpriseId, ListingMode mode, List<Long> targets) {
        RequestContext.setCurrentUser(new CurrentUser(enterpriseId * 10 + 1, enterpriseId, PortalSide.DOWNSTREAM,
                Set.of(Role.DN_ADMIN.code()), "dn-admin-" + enterpriseId, "接口测试的企业管理员"));
        try {
            listingService.apply(mode, targets, new ProfileSubmission("320500",
                    List.of(new DeclaredCategory("CONSTRUCTION_STEEL", true)), List.of(),
                    SteelScaleBand.FROM_5_TO_20, null, ListingCoverage.FULL), true, true);
        } finally {
            RequestContext.clear();
        }
    }

    private JsonNode approve(long enterpriseId) {
        return client.post("op_operator", LISTINGS + "/" + enterpriseId + "/review",
                Map.of("conclusion", "APPROVE")).ok().data();
    }

    /** 连续三个月上传的数据里，没有申报的中厚板占四成：对不上。 */
    private void mismatched(long enterpriseId) {
        List<MonthlyShares> months = new ArrayList<>();
        YearMonth last = YearMonth.now().minusMonths(1);
        for (int back = 2; back >= 0; back--) {
            months.add(new MonthlyShares(last.minusMonths(back), List.of(
                    new CategoryShare("CONSTRUCTION_STEEL", BigDecimal.valueOf(60)),
                    new CategoryShare("MEDIUM_PLATE", BigDecimal.valueOf(40)))));
        }
        assertThat(checkService.check(enterpriseId, months)).as("核对出了不符").isPresent();
    }

    private long count(String table, long enterpriseId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE enterprise_id = ?", Long.class,
                enterpriseId);
    }

    private String statusOf(long enterpriseId) {
        return jdbc.queryForObject("SELECT status FROM listing WHERE enterprise_id = ?", String.class, enterpriseId);
    }

    private List<Reply> callAll(String account) {
        String one = LISTINGS + "/" + PENDING;
        String check = CHECKS + "/" + PENDING;
        return List.of(client.get(account, LISTINGS), client.get(account, one), client.get(account, one + "/changes"),
                client.get(account, one + "/anonymous-codes"),
                client.post(account, one + "/review", Map.of("conclusion", "APPROVE")),
                client.post(account, one + "/delist", Map.of("reason", "测试")),
                client.get(account, CHECKS),
                client.post(account, check + "/remind", Map.of("channels", List.of("SITE_MESSAGE"))),
                client.post(account, check + "/explain", Map.of("outcome", "EXPLAINED", "note", "测试")));
    }

    // ---------------------------------------------------------------- 列表和详情

    @Test
    void 列表_按状态看_有自己写的两家待审核的_带所在地和主营大类_参数不对是2003() {
        JsonNode page = client.get("op_operator", LISTINGS + "?status=PENDING&pageSize=100").ok().data();

        JsonNode mine = null;
        for (JsonNode item : page.get("items")) {
            if (item.get("enterpriseId").asText().equals(Long.toString(PENDING))) {
                mine = item;
            }
        }
        assertThat(mine).as("待审核的列表里有 %s", PENDING).isNotNull();
        assertThat(fieldNames(mine)).containsExactly("enterpriseId", "enterpriseName", "status", "mode",
                "requestedMode", "region", "mainCategoryName", "statusChangedAt", "appliedAt");
        assertThat(mine.get("enterpriseName").asText()).isEqualTo(nameOf(PENDING));
        assertThat(mine.get("requestedMode").asText()).isEqualTo("REAL_NAME");
        assertThat(mine.get("region").get("cityName").asText()).isEqualTo("苏州市");
        assertThat(mine.get("region").get("area").asText()).isEqualTo("华东");
        assertThat(texts(page.get("items"), "enterpriseId")).contains(Long.toString(DESIGNATED))
                .doesNotContain(Long.toString(NOTHING));
        assertThat(texts(page.get("items"), "status")).containsOnly("PENDING");

        assertThat(texts(client.get("op_super", LISTINGS + "?status=LISTED&pageSize=100").ok().data().get("items"),
                "enterpriseId")).doesNotContain(Long.toString(PENDING));
        client.get("op_operator", LISTINGS + "?status=WHATEVER").denied(400, 2003);
        client.get("op_operator", LISTINGS + "?pageSize=101").denied(400, 2003);
        client.get("op_operator", LISTINGS + "?cursor=not-a-cursor").denied(400, 2003);
    }

    @Test
    void 详情_待审核的能审核不能下架_名单带厂家名称_没有上架记录是3770_标识不对是2003() {
        JsonNode detail = client.get("op_operator", LISTINGS + "/" + DESIGNATED).ok().data();

        assertThat(fieldNames(detail)).containsExactly("enterpriseId", "enterpriseName", "status", "mode",
                "requestedMode", "statusChangedAt", "canReview", "canDelist", "targets", "pendingProfile",
                "retiringCategories", "appliedAt");
        assertThat(detail.get("canReview").asBoolean()).isTrue();
        assertThat(detail.get("canDelist").asBoolean()).isFalse();
        assertThat(detail.get("targets").toString())
                .isEqualTo("[{\"buyerId\":\"9300001\",\"name\":\"虚构甲钢铁有限公司\"}]");
        assertThat(detail.get("pendingProfile").get("state").asText()).isEqualTo("PENDING");
        assertThat(detail.get("appliedAt").asText()).endsWith("+08:00");

        client.get("op_operator", LISTINGS + "/" + NOTHING).denied(404, 3770);
        client.get("op_operator", LISTINGS + "/abc").denied(400, 2003);
        client.get("op_operator", LISTINGS + "/0/changes").denied(400, 2003);
        client.get("op_operator", LISTINGS + "/" + NOTHING + "/anonymous-codes").denied(404, 3770);
    }

    // ---------------------------------------------------------------- 审核

    @Test
    void 审核通过_变成已上架_画像生效_生成匿名编号_通知企业_留痕_变更记录里有运营的姓名() {
        JsonNode detail = approve(PENDING);

        assertThat(detail.get("status").asText()).isEqualTo("LISTED");
        assertThat(detail.get("mode").asText()).isEqualTo("REAL_NAME");
        assertThat(detail.has("requestedMode")).isFalse();
        assertThat(detail.has("pendingProfile")).isFalse();
        assertThat(detail.get("profile").get("state").asText()).isEqualTo("EFFECTIVE");
        assertThat(detail.get("canReview").asBoolean()).isFalse();
        assertThat(detail.get("canDelist").asBoolean()).isTrue();
        assertThat(statusOf(PENDING)).isEqualTo("LISTED");
        assertThat(audit.of(AuditAction.LISTING_REVIEW)).filteredOn(line -> line.outcome() == AuditOutcome.SUCCESS)
                .hasSize(1).allSatisfy(line -> assertThat(line.actor().name()).isEqualTo("op_operator"));
        assertThat(notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT)).hasSize(1);

        long activeBuyers = jdbc.queryForObject("SELECT COUNT(*) FROM buyer WHERE status = 'ACTIVE'", Long.class);
        assertThat(count("listing_anonymous_code", PENDING)).as("每个有效的购买主体一个匿名编号")
                .isEqualTo(activeBuyers);
        JsonNode codes = client.get("op_operator", LISTINGS + "/" + PENDING + "/anonymous-codes?pageSize=100")
                .ok().data().get("items");
        assertThat(codes.size()).isEqualTo((int) Math.min(activeBuyers, 100));
        assertThat(fieldNames(codes.get(0))).containsExactly("buyerId", "buyerName", "code");
        assertThat(texts(codes, "code")).allMatch(code -> code.matches("[A-Z][0-9]{4}"));
        assertThat(audit.of(AuditAction.DATA_QUERY)).as("看实名和匿名编号的对应关系要留痕").isNotEmpty();

        JsonNode changes = client.get("op_operator", LISTINGS + "/" + PENDING + "/changes").ok().data().get("items");
        assertThat(texts(changes, "actorType")).contains("OPERATOR", "ENTERPRISE");
        assertThat(changes.get(0).get("actorType").asText()).isEqualTo("OPERATOR");
        assertThat(changes.get(0).has("actorName")).as("运营看的变更记录里显示运营的姓名").isTrue();

        client.post("op_operator", LISTINGS + "/" + PENDING + "/review", Map.of("conclusion", "APPROVE"))
                .denied(409, 3771);
    }

    @Test
    void 审核不通过_要写原因_回到未上架_原因给企业看_参数不对的被拒绝() {
        String review = LISTINGS + "/" + PENDING + "/review";
        client.post("op_operator", review, Map.of("conclusion", "REJECT")).denied(400, 3782);
        client.post("op_operator", review, Map.of("conclusion", "REJECT", "note", "  ")).denied(400, 3782);
        client.post("op_operator", review, Map.of("note", "没有结论")).denied(400, 2002);
        client.post("op_operator", review, Map.of("conclusion", "MAYBE")).denied(400, 2003);
        client.post("op_operator", review, Map.of("conclusion", "REJECT", "note", "长".repeat(501)))
                .denied(400, 2003);
        client.post("op_operator", LISTINGS + "/" + NOTHING + "/review", Map.of("conclusion", "APPROVE"))
                .denied(404, 3770);
        assertThat(statusOf(PENDING)).isEqualTo("PENDING");
        assertThat(notifications.published()).isEmpty();

        JsonNode detail = client.post("op_super", review, Map.of("conclusion", "REJECT", "note", "画像和实际不符"))
                .ok().data();

        assertThat(detail.get("status").asText()).isEqualTo("NOT_LISTED");
        assertThat(detail.get("reviewNote").asText()).isEqualTo("画像和实际不符");
        assertThat(count("listing_anonymous_code", PENDING)).isZero();
        assertThat(notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT)).hasSize(1);
    }

    @Test
    void 运营下架_只有已上架的能下架_要写原因_下架以后是已下架_不发通知() {
        String delist = LISTINGS + "/" + PENDING + "/delist";
        client.post("op_operator", delist, Map.of("reason", "还没上架")).denied(409, 3771);
        approve(PENDING);
        notifications.clear();
        client.post("op_operator", delist, Map.of("reason", " ")).denied(400, 3782);
        client.post("op_operator", delist, Map.of()).denied(400, 2002);
        assertThat(statusOf(PENDING)).isEqualTo("LISTED");

        JsonNode detail = client.post("op_operator", delist, Map.of("reason", "连续三个月没有上传数据")).ok().data();

        assertThat(detail.get("status").asText()).isEqualTo("DELISTED");
        assertThat(detail.get("delistReason").asText()).isEqualTo("OPERATOR");
        assertThat(detail.get("delistNote").asText()).isEqualTo("连续三个月没有上传数据");
        assertThat(detail.get("canDelist").asBoolean()).isFalse();
        assertThat(notifications.published()).as("PRD 08 第 8 节没有运营下架的通知事件").isEmpty();
        assertThat(audit.of(AuditAction.LISTING_REVIEW)).filteredOn(line -> line.outcome() == AuditOutcome.SUCCESS)
                .hasSize(2);
    }

    // ---------------------------------------------------------------- 申报核对

    @Test
    void 申报核对_清单里有对不上的企业_提醒可以多选方式_记录说明以后结束跟进_不能再提醒() {
        approve(PENDING);
        mismatched(PENDING);
        audit.clear();
        notifications.clear();

        JsonNode item = null;
        for (JsonNode found : client.get("op_master", CHECKS + "?status=FOLLOW_UP&pageSize=100").ok().data()
                .get("items")) {
            if (found.get("enterpriseId").asText().equals(Long.toString(PENDING))) {
                item = found;
            }
        }
        assertThat(item).as("待跟进的清单里有 %s", PENDING).isNotNull();
        assertThat(fieldNames(item)).containsExactly("enterpriseId", "enterpriseName", "cityName", "months",
                "declared", "distribution", "undeclaredUploaded", "declaredNoData", "status", "remindCount",
                "checkedAt");
        assertThat(item.get("cityName").asText()).isEqualTo("苏州市");
        assertThat(item.get("months").asInt()).isEqualTo(3);
        assertThat(item.get("undeclaredUploaded").asBoolean()).isTrue();
        assertThat(item.get("declaredNoData").asBoolean()).isFalse();
        assertThat(item.get("declared").toString()).contains("\"categoryCode\":\"CONSTRUCTION_STEEL\"")
                .contains("\"noData\":false");
        assertThat(texts(item.get("distribution"), "categoryCode")).containsExactly("CONSTRUCTION_STEEL",
                "MEDIUM_PLATE");
        assertThat(texts(item.get("distribution"), "declared")).containsExactly("true", "false");
        assertThat(item.get("distribution").get(1).get("sharePercent").decimalValue())
                .isEqualByComparingTo("40");

        String remind = CHECKS + "/" + PENDING + "/remind";
        client.post("op_operator", remind, Map.of("channels", List.of())).denied(400, 2002);
        client.post("op_operator", remind, Map.of("message", "没有方式")).denied(400, 2002);
        client.post("op_operator", remind, Map.of("channels", List.of("FAX"))).denied(400, 2003);
        client.post("op_operator", CHECKS + "/" + NOTHING + "/remind", Map.of("channels", List.of("SMS")))
                .denied(404, 3784);
        assertThat(notifications.published()).isEmpty();

        JsonNode reminded = client.post("op_operator", remind,
                Map.of("channels", List.of("SITE_MESSAGE", "PHONE"), "message", "请核对经营大类")).ok().data();

        assertThat(reminded.get("status").asText()).isEqualTo("REMINDED");
        assertThat(reminded.get("remindCount").asInt()).isEqualTo(1);
        assertThat(texts(reminded.get("lastRemindChannels"), null)).containsExactly("SITE_MESSAGE", "PHONE");
        assertThat(reminded.get("lastRemindedAt").asText()).endsWith("+08:00");
        assertThat(reminded.get("note").asText()).isEqualTo("请核对经营大类");
        assertThat(notifications.of(NotifyEvent.DN_CATEGORY_DECLARATION_MISMATCH)).hasSize(1);
        assertThat(audit.of(AuditAction.DECLARATION_CHECK_FOLLOW_UP))
                .filteredOn(line -> line.outcome() == AuditOutcome.SUCCESS).hasSize(1);

        String explain = CHECKS + "/" + PENDING + "/explain";
        client.post("op_operator", explain, Map.of("outcome", "EXPLAINED")).denied(400, 2002);
        client.post("op_operator", explain, Map.of("outcome", "EXPLAINED", "note", " ")).denied(400, 3786);
        JsonNode explained = client.post("op_super", explain,
                Map.of("outcome", "EXPLAINED", "note", "中厚板是代客户采购的，不是自营")).ok().data();
        assertThat(explained.get("status").asText()).isEqualTo("EXPLAINED");
        assertThat(explained.get("note").asText()).isEqualTo("中厚板是代客户采购的，不是自营");

        client.post("op_operator", remind, Map.of("channels", List.of("SMS"))).denied(409, 3787);
        client.post("op_operator", explain, Map.of("outcome", "CORRECTED", "note", "再记一次")).denied(409, 3787);
    }

    // ---------------------------------------------------------------- 权限

    @Test
    void 没登录的九个接口都是401() {
        for (Reply reply : callAll(null)) {
            reply.denied(401, 1101);
        }
        assertThat(statusOf(PENDING)).isEqualTo("PENDING");
    }

    @ParameterizedTest
    @ValueSource(strings = {"up_admin", "dn_admin", "op_finance", "op_auditor"})
    void 上游下游的人和没有这两项权限的平台角色九个接口都是403(String account) {
        for (Reply reply : callAll(account)) {
            reply.denied(403, 1102);
        }
        assertThat(statusOf(PENDING)).isEqualTo("PENDING");
    }

    @ParameterizedTest
    @ValueSource(strings = {"op_master", "op_quality"})
    void 主数据管理员和数据质量专员只能看申报核对的清单(String account) {
        approve(PENDING);
        mismatched(PENDING);

        List<Reply> replies = callAll(account);

        for (int i = 0; i < replies.size(); i++) {
            if (i == 6) {
                replies.get(i).ok();
            } else {
                replies.get(i).denied(403, 1102);
            }
        }
        assertThat(statusOf(PENDING)).isEqualTo("LISTED");
        assertThat(jdbc.queryForObject("SELECT status FROM listing_declaration_check WHERE enterprise_id = ?",
                String.class, PENDING)).isEqualTo("FOLLOW_UP");
    }

    // ---------------------------------------------------------------- 画像里的代理品牌

    @Test
    void 运营看画像_代理品牌带品牌字典里的名称() {
        String name = jdbc.queryForObject("SELECT name FROM md_brand WHERE brand_id = 730001", String.class);
        RequestContext.setCurrentUser(new CurrentUser(NOTHING * 10 + 1, NOTHING, PortalSide.DOWNSTREAM,
                Set.of(Role.DN_ADMIN.code()), "dn-admin-" + NOTHING, "接口测试的企业管理员"));
        try {
            listingService.apply(ListingMode.REAL_NAME, null, new ProfileSubmission("320500",
                    List.of(new DeclaredCategory("CONSTRUCTION_STEEL", true)), List.of("730001"),
                    SteelScaleBand.FROM_5_TO_20, null, ListingCoverage.FULL), true, true);
        } finally {
            RequestContext.clear();
        }

        JsonNode detail = client.get("op_operator", LISTINGS + "/" + NOTHING).ok().data();

        assertThat(detail.get("pendingProfile").get("brands").toString())
                .isEqualTo("[{\"brandCode\":\"730001\",\"name\":\"" + name + "\"}]");
    }

    // ---------------------------------------------------------------- 后来才有效的购买主体

    @Test
    void 匿名编号_上架以后才取得上游身份的厂家_它的购买主体一生效就给已上架的企业补上_已有的编号不变() {
        approve(PENDING);
        Map<Long, String> before = codesOf(PENDING);
        assertThat(before).as("审核通过时每个有效的购买主体一个").isNotEmpty();
        assertThat(codesOf(DESIGNATED)).as("还在待审核的企业没有编号").isEmpty();

        RequestContext.setCurrentUser(new CurrentUser(9_100_031L, null, PortalSide.PLATFORM,
                Set.of(Role.OP_OPERATOR.code()), "op_operator", "接口测试的运营"));
        try {
            profiles.grantUpstreamIdentity(LATER_MILL, null);
        } finally {
            RequestContext.clear();
        }

        Long buyerId = jdbc.queryForObject("SELECT buyer_id FROM buyer WHERE principal_enterprise_id = ? "
                + "AND status = 'ACTIVE'", Long.class, LATER_MILL);
        Map<Long, String> after = codesOf(PENDING);
        assertThat(after).as("新的购买主体那里补了一个，原来的一个没变").hasSize(before.size() + 1)
                .containsAllEntriesOf(before).containsKey(buyerId);
        assertThat(after.get(buyerId)).matches("[A-Z][0-9]{4}");
        assertThat(codesOf(DESIGNATED)).as("没有通过审核的不补").isEmpty();

        JsonNode codes = client.get("op_operator", LISTINGS + "/" + PENDING + "/anonymous-codes?pageSize=100")
                .ok().data();
        List<String> buyers = new ArrayList<>();
        codes.get("items").forEach(item -> buyers.add(item.get("buyerId").asText()));
        assertThat(buyers).as("运营看这家企业的匿名编号，新的购买主体在里面").contains(Long.toString(buyerId));
    }

    private Map<Long, String> codesOf(long enterpriseId) {
        Map<Long, String> codes = new java.util.LinkedHashMap<>();
        jdbc.query("SELECT buyer_id, code_suffix FROM listing_anonymous_code WHERE enterprise_id = ? ORDER BY buyer_id",
                rs -> {
                    codes.put(rs.getLong(1), rs.getString(2));
                }, enterpriseId);
        return codes;
    }
}
