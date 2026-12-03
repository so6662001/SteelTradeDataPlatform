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
import com.sdp.testsupport.seed.SeedScripts;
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

    /** 品牌字典里照原型抄的一个启用的品牌（V127 的初始数据）和标准值“无品牌”。 */
    private static final String BRAND = "730001";
    private static final String NO_BRAND = "730000";
    /** 测试自己写进品牌字典的一个停用的品牌，标识在 S 线专用的一段里；测试里写、测试里删。 */
    private static final long DISABLED_BRAND = 9_600_401L;
    /**
     * 大类重合提示的测试给种子的购买主体 9300002 临时挂的一家关联企业、它的资格和归并关系，
     * 标识在 S 线专用的一段里（9600421 起）；测试里写、测试里删。
     */
    private static final long GROUP_MEMBER = 9_600_421L;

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
        admin.update("DELETE FROM md_brand WHERE brand_id = ?", DISABLED_BRAND);
        admin.update("DELETE FROM buyer_member WHERE enterprise_id = ?", GROUP_MEMBER);
        admin.update("DELETE FROM qualification_category WHERE enterprise_id = ?", GROUP_MEMBER);
        admin.update("DELETE FROM mill_qualification WHERE enterprise_id = ?", GROUP_MEMBER);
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
        // providesPrice 跟着价格上传开关走（T-M2-05 接上了来源）：这家企业没有开过价格上传，是 false
        assertThat(fieldNames(pending)).containsExactly("version", "state", "region", "categories", "brands",
                "steelScaleBand", "coverage", "providesPrice", "confirmedAt");
        assertThat(pending.get("providesPrice").asBoolean()).isFalse();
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

    // ---------------------------------------------------------------- 代理品牌、大类重合提示

    @Test
    void 代理品牌_可选项来自品牌字典_只有启用的_没有无品牌_选了的带名称返回_不存在停用无品牌都不能选() {
        admin.update("INSERT INTO md_brand (brand_id, mill_id, name, standard_value, status, row_version, created_by, "
                + "created_at, updated_by, updated_at) VALUES (?, NULL, '接口测试停用的品牌', 0, 'DISABLED', 1, 0, "
                + "NOW(3), 0, NOW(3))", DISABLED_BRAND);
        List<String> enabled = admin.queryForList("SELECT CAST(brand_id AS CHAR) FROM md_brand "
                + "WHERE status = 'ENABLED' AND standard_value = 0 ORDER BY brand_id", String.class);

        JsonNode brands = client.get("dn_admin", OPTIONS).ok().data().get("brands");

        assertThat(texts(brands, "brandCode")).as("就是品牌字典里启用的品牌，按品牌标识").containsExactlyElementsOf(enabled)
                .contains(BRAND).doesNotContain(NO_BRAND, Long.toString(DISABLED_BRAND));
        assertThat(fieldNames(brands.get(0))).containsExactly("brandCode", "name");
        for (JsonNode brand : brands) {
            assertThat(brand.get("name").asText()).isEqualTo(admin.queryForObject(
                    "SELECT name FROM md_brand WHERE brand_id = ?", String.class, brand.get("brandCode").asLong()));
        }

        admitted();
        for (String wrong : List.of(NO_BRAND, Long.toString(DISABLED_BRAND), "999999999", "BR_01", "0730001")) {
            Map<String, Object> body = applyBody("REAL_NAME", null);
            Map<String, Object> profile = profile("320500");
            profile.put("brandCodes", List.of(BRAND, wrong));
            body.put("profile", profile);
            client.post("dn_admin", APPLY, body).denied(400, 3781);
        }
        assertNothingWritten();

        Map<String, Object> body = applyBody("REAL_NAME", null);
        Map<String, Object> profile = profile("320500");
        profile.put("brandCodes", List.of(BRAND));
        body.put("profile", profile);
        JsonNode mine = client.post("dn_admin", APPLY, body).ok().data();
        String name = admin.queryForObject("SELECT name FROM md_brand WHERE brand_id = ?", String.class,
                Long.parseLong(BRAND));
        assertThat(mine.get("pendingProfile").get("brands").toString())
                .isEqualTo("[{\"brandCode\":\"" + BRAND + "\",\"name\":\"" + name + "\"}]");
        assertThat(client.get("dn_admin", LISTING).ok().data().get("pendingProfile").get("brands").toString())
                .as("再看一次还是带名称").contains(name);
    }

    @Test
    void 可以指定的厂家_申报了经营大类以后带大类重合提示_集团取并集_不带出厂家的资格() {
        SeedScripts.ensure(SeedScripts.MILL_QUALIFICATION, sql -> admin.update(sql));
        admitted();
        JsonNode before = client.get("dn_admin", TARGET_OPTIONS + "?pageSize=100").ok().data().get("items");
        assertThat(before).isNotEmpty().allSatisfy(item -> assertThat(fieldNames(item))
                .as("还没有画像，说不上重合不重合").containsExactly("buyerId", "name"));

        // 申报的经营大类是建筑钢材
        client.post("dn_admin", APPLY, applyBody("REAL_NAME", null)).ok();

        Map<String, Boolean> overlap = overlaps();
        assertThat(overlap).as("每个可以指定的厂家都有提示").hasSameSizeAs(before);
        assertThat(overlap).containsEntry("9300001", true)   // 种子：已通过，建筑钢材、热轧板卷
                .containsEntry("9300002", false)              // 种子：已通过，只有配套辅材
                .containsEntry("9300003", false)              // 种子：没有申请过资格
                .containsEntry("9300004", false)              // 种子：待初审
                .containsEntry("9300005", false)              // 种子：已驳回
                .containsEntry("9300021", false);             // 种子：已通过，只有管材

        // 9300002 的集团里多了一家有建筑钢材资格的关联企业：并集里有了，重合
        admin.update("INSERT INTO mill_qualification (qualification_id, enterprise_id, enterprise_name, status, "
                + "status_version, has_steel, has_non_steel, valid_from, valid_to, current_application_id, "
                + "status_changed_at, created_at, updated_at) VALUES (?, ?, '接口测试集团成员', 'APPROVED', 1, 1, 0, "
                + "'2026-01-01', '2099-12-31', ?, NOW(3), NOW(3), NOW(3))", GROUP_MEMBER + 1, GROUP_MEMBER,
                GROUP_MEMBER + 2);
        admin.update("INSERT INTO qualification_category (qualification_id, category_code, enterprise_id, steel, "
                + "product_ids, status, valid_from, valid_to, source_application_id, created_at, updated_at) "
                + "VALUES (?, 'CONSTRUCTION_STEEL', ?, 1, '700101', 'ACTIVE', '2026-01-01', '2099-12-31', ?, NOW(3), "
                + "NOW(3))", GROUP_MEMBER + 1, GROUP_MEMBER, GROUP_MEMBER + 2);
        admin.update("INSERT INTO buyer_member (member_id, buyer_id, enterprise_id, member_role, basis, note, status, "
                + "open_marker, registered_by, registered_at, updated_at) VALUES (?, 9300002, ?, 'AFFILIATED_MILL', "
                + "'EQUITY', 'T-M1-11 接口测试', 'PENDING_REVIEW', 1, 9100031, NOW(3), NOW(3))", GROUP_MEMBER + 3,
                GROUP_MEMBER);
        assertThat(overlaps()).as("归并还在待复核，不算成员").containsEntry("9300002", false);
        admin.update("UPDATE buyer_member SET status = 'ACTIVE', reviewed_by = 9100036, reviewed_at = NOW(3) "
                + "WHERE member_id = ?", GROUP_MEMBER + 3);
        assertThat(overlaps()).containsEntry("9300002", true).containsEntry("9300001", true)
                .containsEntry("9300021", false);
        admin.update("UPDATE mill_qualification SET status = 'SUSPENDED' WHERE enterprise_id = ?", GROUP_MEMBER);
        assertThat(overlaps()).as("关联企业的资格暂停了，不算").containsEntry("9300002", false);

        JsonNode items = client.get("dn_admin", TARGET_OPTIONS + "?pageSize=100").ok().data().get("items");
        assertThat(items).allSatisfy(item -> assertThat(fieldNames(item))
                .as("只有“有没有重合”，没有厂家的资格大类、状态、成员").containsExactly("buyerId", "name",
                        "categoryOverlap"));
        assertThat(client.get("dn_data", TARGET_OPTIONS + "?pageSize=100").ok().data().get("items").toString())
                .as("数据管理员看到的一样").isEqualTo(items.toString());
    }

    private Map<String, Boolean> overlaps() {
        Map<String, Boolean> overlap = new LinkedHashMap<>();
        client.get("dn_admin", TARGET_OPTIONS + "?pageSize=100").ok().data().get("items").forEach(
                item -> overlap.put(item.get("buyerId").asText(), item.get("categoryOverlap").asBoolean()));
        return overlap;
    }
}
