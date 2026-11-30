package com.sdp.app.downstream.listing;

import static com.sdp.app.downstream.listing.ListingApiClient.fieldNames;
import static com.sdp.app.downstream.listing.ListingApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.downstream.DownstreamApiApplication;
import com.sdp.app.downstream.listing.ListingApiClient.Reply;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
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
 * 下游经销端上架的八个接口，在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、业务库里正式的表、
 * 这个应用自己的数据库账号（所以表级授权不够的话这里会失败）。审计和通知是放在内存里的替身。
 * 所在地问的是真的行政区划字典；经营大类用照原型抄的清单（和准入的接口测试一样）。
 *
 * <p>企业只能从登录态来，替身登录的账号固定在两家种子企业上（dn_ 开头的在 9200011），所以这个测试写的准入申请和
 * 上架各表的行是 9200011 的。这家企业在这些表里本来没有行；每个测试开头和全部结束时删干净，跑完不留数据。
 * 应用的账号对这些表没有删除的权限，删除用测试环境的管理员账号。状态机、规则的各个分支在模块的测试
 * （ListingServiceIT）里测，这里测的是接口这一层：权限、参数、返回的样子、企业取登录态、授权够不够。
 */
@SpringBootTest(classes = DownstreamApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "sdp.enterprise.admission.category-source=prototype")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DownstreamListingApiTest {

    private static final String LISTING = "/api/downstream/listing";
    private static final String OPTIONS = "/api/downstream/listing/options";
    private static final String REGIONS = "/api/downstream/listing/regions";
    private static final String TARGET_OPTIONS = "/api/downstream/listing/target-options";
    private static final String APPLY = "/api/downstream/listing/apply";
    private static final String MODE = "/api/downstream/listing/mode";
    private static final String PROFILE = "/api/downstream/listing/profile";
    private static final String CHANGES = "/api/downstream/listing/changes";

    /** dn_ 开头的四个账号所在的企业。 */
    private static final long GENG = 9_200_011L;
    private static final long APPLICATION_ID = 9_525_000_011L;

    private static final List<String> LISTING_TABLES = List.of("listing", "listing_target",
            "listing_anonymous_code", "listing_profile_version", "listing_category_declaration",
            "listing_change_log", "listing_declaration_check");

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notifications;

    private JdbcTemplate admin;
    private ListingApiClient client;

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
        client = new ListingApiClient(port);
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
        notifications.clear();
    }

    @AfterAll
    void deleteRows() {
        for (String table : LISTING_TABLES) {
            admin.update("DELETE FROM " + table + " WHERE enterprise_id = ?", GENG);
        }
        admin.update("DELETE FROM downstream_admission_category WHERE application_id = ?", APPLICATION_ID);
        admin.update("DELETE FROM downstream_admission WHERE enterprise_id = ?", GENG);
    }

    // ---------------------------------------------------------------- 辅助

    /** 模拟准入已经通过：准入的提交和审核是另外的接口，这里直接写一份通过了的申请。 */
    private void admitted() {
        admin.update("INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, "
                + "status_version, business_form, non_steel_only, source, certified_at_submit, submit_seq, "
                + "submitted_by, submitted_by_name, first_submitted_at, submitted_at, conclusion, reviewed_by, "
                + "reviewed_at, created_at, updated_at) VALUES (?, ?, '虚构庚钢贸有限公司', 'APPROVED', 1, 'TRADER', 0, "
                + "'SELF_REGISTERED', 1, 1, 1, '联系人', NOW(3), NOW(3), 'APPROVE', 9100101, NOW(3), NOW(3), NOW(3))",
                APPLICATION_ID, GENG);
        admin.update("INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, is_main, "
                + "created_at) VALUES (?, 1, 'CONSTRUCTION_STEEL', 1, NOW(3))", APPLICATION_ID);
    }

    private static Map<String, Object> profile(String cityCode) {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("cityCode", cityCode);
        profile.put("categories", List.of(Map.of("categoryCode", "CONSTRUCTION_STEEL", "main", true)));
        profile.put("steelScaleBand", "FROM_5_TO_20");
        profile.put("coverage", "FULL");
        return profile;
    }

    private static Map<String, Object> applyBody(String mode, List<String> targets) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mode", mode);
        if (targets != null) {
            body.put("targetBuyerIds", targets);
        }
        body.put("profile", profile("320500"));
        body.put("acknowledged", true);
        body.put("confirmed", true);
        return body;
    }

    private long count(String table) {
        return admin.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE enterprise_id = ?", Long.class, GENG);
    }

    private void assertNothingWritten() {
        for (String table : LISTING_TABLES) {
            assertThat(count(table)).as(table).isZero();
        }
    }

    private List<Reply> callAll(String account) {
        return List.of(client.get(account, LISTING), client.get(account, OPTIONS), client.get(account, REGIONS),
                client.get(account, TARGET_OPTIONS), client.get(account, CHANGES),
                client.post(account, APPLY, applyBody("REAL_NAME", null)),
                client.post(account, MODE, Map.of("mode", "ANONYMOUS", "acknowledged", true)),
                client.post(account, PROFILE, Map.of("profile", profile("320500"), "confirmed", true)));
    }

    // ---------------------------------------------------------------- 查看

    @Test
    void 没选过上架方式_看到的是未上架_准入没通过不能申请_通过了才能() {
        JsonNode mine = client.get("dn_admin", LISTING).ok().data();
        assertThat(fieldNames(mine)).containsExactly("status", "mode", "canApply", "canChange", "targets",
                "retiringCategories");
        assertThat(mine.get("status").asText()).isEqualTo("NOT_LISTED");
        assertThat(mine.get("mode").asText()).isEqualTo("NONE");
        assertThat(mine.get("canApply").asBoolean()).isFalse();
        assertThat(mine.get("canChange").asBoolean()).isFalse();

        admitted();

        assertThat(client.get("dn_admin", LISTING).ok().data().get("canApply").asBoolean()).isTrue();
        assertThat(client.get("dn_data", LISTING).ok().data().get("canApply").asBoolean())
                .as("这个字段说的是企业现在的状态允不允许申请，和登录的人是什么角色无关").isTrue();
        assertNothingWritten();
    }

    @Test
    void 可选项_大类_两种规模档_上传覆盖范围_名单上限() {
        JsonNode options = client.get("dn_admin", OPTIONS).ok().data();

        assertThat(fieldNames(options)).containsExactly("categories", "steelScaleBands", "nonSteelScaleBands",
                "coverages", "brands", "maxTargets");
        assertThat(texts(options.get("categories"), "categoryCode")).contains("CONSTRUCTION_STEEL", "AUX_MATERIAL")
                .as("不在受理范围内的大类不能申报").doesNotContain("NS_CEMENT");
        assertThat(fieldNames(options.get("categories").get(0))).containsExactly("categoryCode", "name", "steel");
        assertThat(texts(options.get("steelScaleBands"), "band")).containsExactly("BELOW_5", "FROM_5_TO_20",
                "FROM_20_TO_50", "FROM_50_TO_100", "ABOVE_100");
        assertThat(texts(options.get("steelScaleBands"), "label")).first().isEqualTo("5 万吨以下");
        assertThat(texts(options.get("nonSteelScaleBands"), "label")).as("副本表里没有行时是默认的四档")
                .containsExactly("500 万元以下", "500–2000 万元", "2000 万–1 亿元", "1 亿元以上");
        assertThat(options.get("nonSteelScaleBands").get(3).has("upperWan")).as("最高一档没有上限").isFalse();
        assertThat(options.get("coverages").size()).isEqualTo(6);
        assertThat(options.get("maxTargets").asInt()).isEqualTo(200);
    }

    @Test
    void 所在地_问的是行政区划字典_省带大区_市不带() {
        JsonNode provinces = client.get("dn_admin", REGIONS).ok().data().get("items");
        Map<String, JsonNode> byCode = new LinkedHashMap<>();
        provinces.forEach(item -> byCode.put(item.get("regionCode").asText(), item));
        assertThat(byCode.get("320000").get("name").asText()).isEqualTo("江苏省");
        assertThat(byCode.get("320000").get("area").asText()).isEqualTo("华东");
        assertThat(byCode.keySet()).allMatch(code -> code.endsWith("0000"));

        JsonNode cities = client.get("dn_admin", REGIONS + "?provinceCode=320000").ok().data().get("items");
        assertThat(texts(cities, "regionCode")).contains("320100", "320500").allMatch(code -> code.startsWith("32"));
        assertThat(fieldNames(cities.get(0))).containsExactly("regionCode", "name");

        client.get("dn_admin", REGIONS + "?provinceCode=999999").denied(400, 3780);
        client.get("dn_admin", REGIONS + "?provinceCode=320500").denied(400, 3780);
    }

    @Test
    void 可以指定的厂家_分页_一页的大小超出范围是参数格式错误() {
        JsonNode first = client.get("dn_admin", TARGET_OPTIONS + "?pageSize=5").ok().data();
        assertThat(first.get("items").size()).isEqualTo(5);
        assertThat(fieldNames(first.get("items").get(0))).containsExactly("buyerId", "name");
        assertThat(first.get("items").get(0).get("buyerId").isTextual()).isTrue();
        String cursor = first.get("nextCursor").asText();

        JsonNode second = client.get("dn_admin", TARGET_OPTIONS + "?pageSize=5&cursor=" + cursor).ok().data();
        assertThat(texts(second.get("items"), "buyerId")).doesNotContainAnyElementsOf(
                texts(first.get("items"), "buyerId"));

        client.get("dn_admin", TARGET_OPTIONS + "?pageSize=101").denied(400, 2003);
        client.get("dn_admin", TARGET_OPTIONS + "?pageSize=0").denied(400, 2003);
        client.get("dn_admin", TARGET_OPTIONS + "?cursor=not-a-cursor").denied(400, 2003);
        client.get("dn_admin", CHANGES + "?pageSize=101").denied(400, 2003);
    }

    // ---------------------------------------------------------------- 申请上架

    @Test
    void 申请实名上架_进入待审核_企业和申请人取登录态_通知运营_留痕_变更记录里有这一笔() {
        admitted();

        JsonNode mine = client.post("dn_admin", APPLY, applyBody("REAL_NAME", null)).ok().data();

        assertThat(fieldNames(mine)).containsExactly("status", "mode", "requestedMode", "canApply", "canChange",
                "targets", "pendingProfile", "retiringCategories", "appliedAt");
        assertThat(mine.get("status").asText()).isEqualTo("PENDING");
        assertThat(mine.get("mode").asText()).isEqualTo("NONE");
        assertThat(mine.get("requestedMode").asText()).isEqualTo("REAL_NAME");
        assertThat(mine.get("canApply").asBoolean()).isFalse();
        JsonNode pending = mine.get("pendingProfile");
        assertThat(fieldNames(pending)).containsExactly("version", "state", "region", "categories", "brands",
                "steelScaleBand", "coverage", "confirmedAt");
        assertThat(pending.get("region").toString()).isEqualTo("{\"provinceCode\":\"320000\",\"provinceName\":"
                + "\"江苏省\",\"cityCode\":\"320500\",\"cityName\":\"苏州市\",\"area\":\"华东\"}");
        assertThat(pending.get("categories").get(0).get("main").asBoolean()).isTrue();
        assertThat(pending.get("confirmedAt").asText()).endsWith("+08:00");

        Map<String, Object> row = admin.queryForMap("SELECT * FROM listing WHERE enterprise_id = ?", GENG);
        assertThat(row).containsEntry("status", "PENDING").containsEntry("requested_mode", "REAL_NAME");
        assertThat(audit.of(AuditAction.LISTING_CHANGE)).filteredOn(line -> line.outcome() == AuditOutcome.SUCCESS)
                .hasSize(1).allSatisfy(line -> assertThat(line.actor().enterpriseId()).isEqualTo(GENG));
        assertThat(notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);

        JsonNode changes = client.get("dn_data", CHANGES).ok().data().get("items");
        assertThat(changes.size()).isGreaterThanOrEqualTo(1);
        assertThat(fieldNames(changes.get(0))).contains("changeId", "changeType", "summary", "occurredAt",
                "actorType");
        assertThat(texts(changes, "actorType")).containsOnly("ENTERPRISE");
        assertThat(changes.get(0).get("changeId").isTextual()).isTrue();

        client.post("dn_admin", APPLY, applyBody("ANONYMOUS", null)).denied(409, 3771);
        client.post("dn_admin", MODE, Map.of("mode", "ANONYMOUS", "acknowledged", true)).denied(409, 3771);
    }

    @Test
    void 申请只对指定厂家可见_名单里的厂家带名称返回_名单不对的被拒绝() {
        admitted();

        client.post("dn_admin", APPLY, applyBody("DESIGNATED", List.of("abc"))).denied(400, 2003);
        client.post("dn_admin", APPLY, applyBody("DESIGNATED", List.of("95259999"))).denied(400, 3775);
        client.post("dn_admin", APPLY, applyBody("DESIGNATED", null)).denied(400, 3775);
        assertNothingWritten();

        JsonNode mine = client.post("dn_admin", APPLY, applyBody("DESIGNATED", List.of("9300001", "9300002")))
                .ok().data();

        assertThat(mine.get("requestedMode").asText()).isEqualTo("DESIGNATED");
        assertThat(texts(mine.get("targets"), "buyerId")).containsExactlyInAnyOrder("9300001", "9300002");
        assertThat(texts(mine.get("targets"), "name")).contains("虚构甲钢铁有限公司");
        assertThat(count("listing_target")).isEqualTo(2);
        assertThat(count("listing_anonymous_code")).as("审核通过以前不生成匿名编号").isZero();
    }

    @Test
    void 申请被拒绝的几种情况_准入没通过_没有确认_所在地没选到市_缺字段() {
        client.post("dn_admin", APPLY, applyBody("REAL_NAME", null)).denied(409, 3773);
        admitted();

        Map<String, Object> unconfirmed = applyBody("REAL_NAME", null);
        unconfirmed.put("confirmed", false);
        client.post("dn_admin", APPLY, unconfirmed).denied(400, 3776);

        Map<String, Object> province = applyBody("REAL_NAME", null);
        province.put("profile", profile("320000"));
        client.post("dn_admin", APPLY, province).denied(400, 3780);

        Map<String, Object> noProfile = applyBody("REAL_NAME", null);
        noProfile.remove("profile");
        client.post("dn_admin", APPLY, noProfile).denied(400, 2002);
        client.post("dn_admin", APPLY, "{\"mode\":\"WHATEVER\"}").denied(400, 2003);
        client.post("dn_admin", MODE, Map.of("mode", "ANONYMOUS")).denied(400, 2002);
        client.post("dn_admin", PROFILE, Map.of("confirmed", true)).denied(400, 2002);

        assertNothingWritten();
        assertThat(notifications.published()).isEmpty();
    }

    @Test
    void 没上架时不能直接换成别的上架方式_要走申请_选不上架可以_记一笔() {
        admitted();

        client.post("dn_admin", MODE, Map.of("mode", "ANONYMOUS", "acknowledged", true)).denied(400, 3774);
        client.post("dn_admin", MODE, Map.of("mode", "NONE", "acknowledged", false)).denied(400, 3776);
        client.post("dn_admin", PROFILE, Map.of("profile", profile("320500"), "confirmed", true)).denied(409, 3771);
        assertNothingWritten();

        JsonNode mine = client.post("dn_admin", MODE, Map.of("mode", "NONE", "acknowledged", true)).ok().data();

        assertThat(mine.get("status").asText()).isEqualTo("NOT_LISTED");
        assertThat(mine.get("mode").asText()).isEqualTo("NONE");
        assertThat(mine.get("canApply").asBoolean()).as("选了不上架以后还可以再申请").isTrue();
        assertThat(count("listing")).isEqualTo(1);
        assertThat(count("listing_change_log")).isEqualTo(1);
        assertThat(texts(client.get("dn_admin", CHANGES).ok().data().get("items"), "actorName"))
                .as("企业自己的人显示姓名").hasSize(1).doesNotContainNull();
    }

    // ---------------------------------------------------------------- 权限

    @Test
    void 没登录的八个接口都是401() {
        for (Reply reply : callAll(null)) {
            reply.denied(401, 1101);
        }
        assertNothingWritten();
    }

    @ParameterizedTest
    @ValueSource(strings = {"up_admin", "up_readonly", "op_operator", "op_super", "dn_integrator", "dn_readonly"})
    void 上游和平台的人_接口对接员_只读成员八个接口都是403(String account) {
        admitted();

        for (Reply reply : callAll(account)) {
            reply.denied(403, 1102);
        }
        assertNothingWritten();
    }

    @Test
    void 数据管理员五个查看的接口能用_三个修改的接口是403() {
        admitted();

        List<Reply> replies = callAll("dn_data");

        for (Reply reply : replies.subList(0, 5)) {
            reply.ok();
        }
        for (Reply reply : replies.subList(5, 8)) {
            reply.denied(403, 1102);
        }
        assertNothingWritten();
    }
}
