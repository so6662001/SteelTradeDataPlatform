package com.sdp.app.downstream.priceupload;

import static com.sdp.app.downstream.priceupload.PriceUploadApiClient.fieldNames;
import static com.sdp.app.downstream.priceupload.PriceUploadApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.price.PriceUploadService;
import com.sdp.access.setting.UploadSettingPrice;
import com.sdp.access.setting.UploadSettingPriceLookup;
import com.sdp.app.downstream.DownstreamApiApplication;
import com.sdp.app.downstream.priceupload.PriceUploadApiClient.Reply;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.listing.PriceUploadLookup;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;

/**
 * 下游经销端“上传设置”页的九个价格上传接口，在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、
 * 业务库里正式的表（迁移 V260、V261、V262 建的三张表）、这个应用自己的数据库账号（用的就是 T-M2-05 加的那三条表级授权）、
 * 真的主数据（范围里的大类、品牌问种子主数据）、真的企业模块（是不是只经营非钢材问准入申请）。审计和通知是放在内存里的替身。
 *
 * <p>企业只能从登录态来，替身登录的账号又固定在两家种子企业上（dn_ 开头的在 9200011，dual_ 开头的在 9200021），
 * 所以这个测试写的设置是这两家企业的。每个测试开头和全部结束时把这两家在三张表里的行、这个测试写的准入申请删干净，
 * 跑完不留数据，种子数据（企业、成员、品类、品牌）不动。应用的账号对这三张表没有删除的权限，删除用测试环境的管理员账号。
 *
 * <p>应用里没有配清除请求的消息主题（等 T-M2-06、T-M2-11 定），所以提交的清除请求停在“已登记”；
 * 消息真的发出去、状态推到“已交出去”在 sdp-access 的 PricePurgeDispatchIT 里用真实的消息队列测。
 * 应用里的时钟是真的，所以时间只核对“是今天、带东八区的偏移”。
 */
@SpringBootTest(classes = DownstreamApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DownstreamPriceUploadApiTest {

    private static final String PRICE = "/api/downstream/upload-settings/price";
    private static final String OPEN = PRICE + "/open";
    private static final String CLOSE = PRICE + "/close";
    private static final String USAGE = PRICE + "/usage";
    private static final String SCOPE = PRICE + "/scope";
    private static final String DEFAULTS = PRICE + "/defaults";
    private static final String CHANGES = PRICE + "/changes";
    private static final String PURGES = PRICE + "/purges";

    /** dn_ 开头的四个账号所在的企业。 */
    private static final long GENG = 9_200_011L;
    /** dual_ 开头的账号所在的企业。 */
    private static final long XIN = 9_200_021L;
    /** 这个测试写的准入申请的标识，在 7B 线的测试专用段里。 */
    private static final long GENG_APPLICATION = 9_660_000_011L;

    private static final String ADMIN = "dn_admin";
    private static final String DATA = "dn_data";
    private static final String INTEGRATOR = "dn_integrator";
    private static final String READONLY = "dn_readonly";
    private static final String OTHER_ENTERPRISE = "dual_admin";

    /** 种子主数据里的品牌“东岳”、标准值“无品牌”的品牌标识。 */
    private static final String BRAND_DONGYUE = "730001";
    private static final String NO_BRAND = "730000";

    private static final List<String> VIEW_FIELDS_NEVER_OPENED = List.of("status", "enabled", "scope", "defaults",
            "applicable", "selfUsageAvailable", "canOperate");
    private static final List<String> VIEW_FIELDS_OPEN = List.of("status", "enabled", "usage", "scope", "defaults",
            "termsConfirmedAt", "openedAt", "openedByName", "applicable", "selfUsageAvailable", "canOperate");
    private static final List<String> VIEW_FIELDS_CLOSED = List.of("status", "enabled", "scope", "defaults",
            "termsConfirmedAt", "openedAt", "openedByName", "closedAt", "applicable", "selfUsageAvailable",
            "canOperate");

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notify;

    @Autowired
    private UploadSettingPriceLookup settingLookup;

    @Autowired
    private PriceUploadLookup listingLookup;

    private JdbcTemplate admin;
    private PriceUploadApiClient client;
    private LocalDate today;

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
        client = new PriceUploadApiClient(port);
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
        notify.clear();
        today = LocalDate.now(AccessTime.ZONE);
    }

    @AfterAll
    void deleteRows() {
        admin.update("DELETE FROM price_upload_setting WHERE enterprise_id IN (?, ?)", GENG, XIN);
        admin.update("DELETE FROM price_upload_change_log WHERE enterprise_id IN (?, ?) LIMIT 1000", GENG, XIN);
        admin.update("DELETE FROM price_purge_request WHERE enterprise_id IN (?, ?) LIMIT 1000", GENG, XIN);
        admin.update("DELETE FROM downstream_admission_category WHERE application_id = ?", GENG_APPLICATION);
        admin.update("DELETE FROM downstream_admission WHERE application_id = ?", GENG_APPLICATION);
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

    private static Map<String, Object> scope(List<String> categories, List<String> products, List<String> mills,
            List<String> warehouses) {
        return body("categories", categories, "products", products, "mills", mills, "warehouses", warehouses);
    }

    private static Map<String, Object> unrestricted() {
        return scope(List.of(), List.of(), List.of(), List.of());
    }

    private Reply open(String account) {
        return client.post(account, OPEN, body("termsConfirmed", true, "usage", "SHARE"));
    }

    private JsonNode view(String account) {
        return client.get(account, PRICE).ok();
    }

    private String status(long enterpriseId) {
        List<String> found = admin.queryForList("SELECT status FROM price_upload_setting WHERE enterprise_id = ?",
                String.class, enterpriseId);
        return found.isEmpty() ? null : found.get(0);
    }

    private List<String> changeTypes(long enterpriseId) {
        return admin.queryForList("SELECT change_type FROM price_upload_change_log WHERE enterprise_id = ? "
                + "ORDER BY change_id", String.class, enterpriseId);
    }

    private List<String> purgeRows(long enterpriseId) {
        return admin.queryForList("SELECT CONCAT(range_type, ' ', IFNULL(before_date, '-'), ' ', status) FROM "
                + "price_purge_request WHERE enterprise_id = ? ORDER BY request_id", String.class, enterpriseId);
    }

    private long rowsOf(long enterpriseId) {
        return (status(enterpriseId) == null ? 0 : 1) + changeTypes(enterpriseId).size()
                + purgeRows(enterpriseId).size();
    }

    private List<InMemoryAuditLogger.Row> audited() {
        return audit.rows().stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS)
                .filter(row -> row.event().action() == AuditAction.UPLOAD_SETTING_CHANGE).toList();
    }

    private List<String> notifiedItems() {
        return notify.of(NotifyEvent.DN_PRICE_SETTING_CHANGED).stream()
                .map(request -> request.variables().get("item")).toList();
    }

    private void assertToday(JsonNode time) {
        OffsetDateTime parsed = OffsetDateTime.parse(time.asText());
        assertThat(parsed.getOffset().getTotalSeconds()).as("时间带东八区的偏移").isEqualTo(8 * 3600);
        assertThat(parsed.toLocalDate()).isEqualTo(today);
    }

    // ---------------------------------------------------------------- 看现在的设置

    @Test
    void 默认关闭_从来没有设过的企业_范围不限_默认口径_字段和契约一致_不往表里写() {
        JsonNode view = view(ADMIN);

        assertThat(fieldNames(view)).as("没有开启过：没有用途、确认时间、开启时间、关闭时间")
                .containsExactlyElementsOf(VIEW_FIELDS_NEVER_OPENED);
        assertThat(view.get("status").asText()).isEqualTo("OFF");
        assertThat(view.get("enabled").asBoolean()).isFalse();
        assertThat(fieldNames(view.get("scope"))).containsExactly("categories", "products", "mills", "warehouses");
        view.get("scope").forEach(values -> assertThat(values).isEmpty());
        assertThat(fieldNames(view.get("defaults"))).containsExactly("taxIncluded", "priceTerm", "weightMode");
        assertThat(view.get("defaults").get("taxIncluded").asBoolean()).isTrue();
        assertThat(view.get("defaults").get("priceTerm").asText()).isEqualTo("EX_WAREHOUSE");
        assertThat(view.get("defaults").get("weightMode").asText()).isEqualTo("THEORETICAL");
        assertThat(view.get("applicable").asBoolean()).isTrue();
        assertThat(view.get("selfUsageAvailable").asBoolean()).as("仅自查与对标本版不开放").isFalse();
        assertThat(view.get("canOperate").asBoolean()).isTrue();
        assertThat(client.get(ADMIN, CHANGES).ok().get("items")).isEmpty();
        assertThat(client.get(ADMIN, PURGES).ok().get("items")).isEmpty();
        assertThat(rowsOf(GENG)).as("看一眼不往表里写").isZero();
        assertThat(audited()).isEmpty();

        // 给开放接口的“上传设置查询”和挂牌画像的“是否提供价格数据”：没有开过就是没开
        assertThat(settingLookup.priceOf(GENG, AccessEnv.PROD, null)).isEqualTo(UploadSettingPrice.OFF);
        assertThat(listingLookup.providesPrice(GENG)).isEqualTo(Optional.of(false));
    }

    // ---------------------------------------------------------------- 开启

    @Test
    void 开启_确认条款_带范围和口径_返回开启以后的设置_留痕_通知_变更记录_两个查询都跟着变() {
        JsonNode opened = client.post(ADMIN, OPEN, body("termsConfirmed", true, "usage", "SHARE", "scope",
                scope(List.of("PIPE", "MEDIUM_PLATE"), List.of("700501"), List.of(BRAND_DONGYUE, NO_BRAND),
                        List.of("WH02", "WH01")),
                "defaults", body("taxIncluded", false, "priceTerm", "DELIVERED", "weightMode", "SCALE"))).ok();

        assertThat(fieldNames(opened)).as("不给企业标识、用户标识；开着的时候没有 closedAt")
                .containsExactlyElementsOf(VIEW_FIELDS_OPEN);
        assertThat(opened.get("status").asText()).isEqualTo("ON_SHARE");
        assertThat(opened.get("enabled").asBoolean()).isTrue();
        assertThat(opened.get("usage").asText()).isEqualTo("SHARE");
        assertThat(texts(opened.get("scope").get("categories"), null)).as("取值去重、排好序")
                .containsExactly("MEDIUM_PLATE", "PIPE");
        assertThat(texts(opened.get("scope").get("products"), null)).containsExactly("700501");
        assertThat(texts(opened.get("scope").get("mills"), null)).containsExactly(NO_BRAND, BRAND_DONGYUE);
        assertThat(texts(opened.get("scope").get("warehouses"), null)).containsExactly("WH01", "WH02");
        assertThat(opened.get("defaults").get("taxIncluded").asBoolean()).isFalse();
        assertThat(opened.get("defaults").get("priceTerm").asText()).isEqualTo("DELIVERED");
        assertThat(opened.get("defaults").get("weightMode").asText()).isEqualTo("SCALE");
        assertToday(opened.get("termsConfirmedAt"));
        assertToday(opened.get("openedAt"));
        assertThat(opened.get("openedByName").asText()).isEqualTo("虚构用户11");
        assertThat(view(ADMIN)).as("再看一遍和开启返回的一样").isEqualTo(opened);
        assertThat(status(GENG)).isEqualTo("ON_SHARE");

        // 变更记录：一条“开关”
        JsonNode log = client.get(ADMIN, CHANGES).ok();
        assertThat(fieldNames(log)).as("只有一页，没有 nextCursor").containsExactly("items");
        assertThat(log.get("items")).hasSize(1);
        JsonNode first = log.get("items").get(0);
        assertThat(fieldNames(first)).containsExactly("changeId", "type", "summary", "changedAt", "operatorName");
        assertThat(first.get("changeId").asText()).matches("[1-9][0-9]*");
        assertThat(first.get("type").asText()).isEqualTo("SWITCH");
        assertThat(first.get("summary").asText()).isEqualTo("开启价格上传（参与对上游的聚合披露）");
        assertThat(first.get("operatorName").asText()).isEqualTo("虚构用户11");
        assertToday(first.get("changedAt"));

        // 留痕：一条“上传设置变更”，操作人是登录的人，对象是这家企业的价格上传设置
        assertThat(audited()).hasSize(1);
        InMemoryAuditLogger.Row row = audited().get(0);
        assertThat(row.actor().userId()).isEqualTo(9_100_011L);
        assertThat(row.actor().enterpriseId()).isEqualTo(GENG);
        assertThat(row.event().objectType()).isEqualTo(PriceUploadService.OBJECT_SETTING);
        assertThat(row.event().objectId()).isEqualTo(String.valueOf(GENG));

        // 通知：发给本企业的“价格开关、范围、用途已变更”，变更的是开关
        List<NotificationRequest> notified = notify.of(NotifyEvent.DN_PRICE_SETTING_CHANGED);
        assertThat(notified).hasSize(1);
        assertThat(notified.get(0).enterpriseId()).isEqualTo(GENG);
        assertThat(notified.get(0).variables()).containsEntry("item", "开关");

        // 给开放接口的“上传设置查询”：开着，范围和口径默认值跟着；挂牌画像的“是否提供价格数据”：是
        UploadSettingPrice price = settingLookup.priceOf(GENG, AccessEnv.SANDBOX, "ERP-A");
        assertThat(price.enabled()).as("企业一级的设置，不分环境、不分来源系统").isTrue();
        assertThat(price.scope().categories()).containsExactly("MEDIUM_PLATE", "PIPE");
        assertThat(price.scope().warehouses()).containsExactly("WH01", "WH02");
        assertThat(price.defaults()).isEqualTo(new UploadSettingPrice.Defaults(false, "DELIVERED", "磅计"));
        assertThat(listingLookup.providesPrice(GENG)).isEqualTo(Optional.of(true));
        assertThat(listingLookup.providesPrice(XIN)).as("别的企业不受影响").isEqualTo(Optional.of(false));
        assertThat(view(OTHER_ENTERPRISE).get("status").asText()).isEqualTo("OFF");
    }

    @Test
    void 开启_没有确认条款3972_仅自查与对标暂未开放3973_已经开启再开启3970_都不改设置() {
        client.post(ADMIN, OPEN, body("termsConfirmed", false, "usage", "SHARE")).denied(400, 3972);
        client.post(ADMIN, OPEN, body("termsConfirmed", true, "usage", "SELF")).denied(409, 3973);
        assertThat(rowsOf(GENG)).isZero();
        assertThat(notify.published()).isEmpty();

        open(ADMIN).ok();
        open(ADMIN).denied(409, 3970);
        client.post(ADMIN, USAGE, body("usage", "SELF")).denied(409, 3973);
        client.post(ADMIN, USAGE, body("usage", "SHARE")).denied(409, 3970);
        assertThat(status(GENG)).isEqualTo("ON_SHARE");
        assertThat(changeTypes(GENG)).containsExactly("SWITCH");
        assertThat(notifiedItems()).containsExactly("开关");
    }

    @Test
    void 开启_请求格式不对_统一按参数错误拒绝() {
        client.post(ADMIN, OPEN, body("usage", "SHARE")).denied(400, 2002);
        client.post(ADMIN, OPEN, body("termsConfirmed", true)).denied(400, 2002);
        client.post(ADMIN, OPEN, body("termsConfirmed", true, "usage", "PUBLIC")).denied(400, 2003);
        client.post(ADMIN, OPEN, body("termsConfirmed", true, "usage", "SHARE", "scope",
                body("categories", List.of("PIPE")))).denied(400, 2002);
        client.post(ADMIN, OPEN, body("termsConfirmed", true, "usage", "SHARE", "defaults",
                body("taxIncluded", true, "priceTerm", "FOB", "weightMode", "SCALE"))).denied(400, 2003);
        client.post(ADMIN, OPEN, "{不是 JSON").denied(400, 2004);
        assertThat(rowsOf(GENG)).isZero();
    }

    // ---------------------------------------------------------------- 范围、口径默认值

    @Test
    void 改范围_大类品牌问主数据_非钢材大类和字典里没有的拒绝3975_写法不对3975_和现在一样3976_成功的留记录和通知() {
        client.put(ADMIN, SCOPE, scope(List.of("PIPE"), List.of(), List.of(), List.of())).denied(409, 3974);
        open(ADMIN).ok();
        notify.clear();
        audit.clear();

        client.put(ADMIN, SCOPE, scope(List.of("NOT_A_CATEGORY"), List.of(), List.of(), List.of())).denied(400, 3975);
        client.put(ADMIN, SCOPE, scope(List.of("AUX_MATERIAL"), List.of(), List.of(), List.of()))
                .denied(400, 3975);
        client.put(ADMIN, SCOPE, scope(List.of("pipe"), List.of(), List.of(), List.of())).denied(400, 3975);
        client.put(ADMIN, SCOPE, scope(List.of(), List.of(), List.of("739999"), List.of())).denied(400, 3975);
        client.put(ADMIN, SCOPE, scope(List.of(), List.of("螺纹钢"), List.of(), List.of())).denied(400, 3975);
        client.put(ADMIN, SCOPE, scope(List.of(), List.of(), List.of("0730001"), List.of())).denied(400, 3975);
        client.put(ADMIN, SCOPE, unrestricted()).denied(400, 3976);
        client.put(ADMIN, SCOPE, body("categories", List.of("PIPE"))).denied(400, 2002);
        assertThat(changeTypes(GENG)).containsExactly("SWITCH");
        assertThat(notify.published()).isEmpty();

        JsonNode changed = client.put(ADMIN, SCOPE, scope(List.of("PIPE"), List.of("700501", "999999999"),
                List.of(BRAND_DONGYUE), List.of("仓-01"))).ok();
        assertThat(fieldNames(changed)).containsExactlyElementsOf(VIEW_FIELDS_OPEN);
        assertThat(texts(changed.get("scope").get("categories"), null)).containsExactly("PIPE");
        assertThat(texts(changed.get("scope").get("products"), null)).as("品名只核对写法，字典里有没有不查")
                .containsExactly("700501", "999999999");
        assertThat(texts(changed.get("scope").get("warehouses"), null)).containsExactly("仓-01");
        client.put(ADMIN, SCOPE, scope(List.of("PIPE"), List.of("999999999", "700501"), List.of(BRAND_DONGYUE),
                List.of("仓-01"))).denied(400, 3976);

        JsonNode latest = client.get(ADMIN, CHANGES).ok().get("items").get(0);
        assertThat(fieldNames(latest)).as("改范围的记录带着改成了什么")
                .containsExactly("changeId", "type", "summary", "scope", "changedAt", "operatorName");
        assertThat(latest.get("type").asText()).isEqualTo("SCOPE");
        assertThat(latest.get("summary").asText()).isEqualTo("上传范围改为：大类 1 个、品名 2 个、品牌 1 个、仓库 1 个");
        assertThat(latest.get("scope")).isEqualTo(changed.get("scope"));
        assertThat(audited()).hasSize(1);
        assertThat(notifiedItems()).containsExactly("范围");
        assertThat(settingLookup.priceOf(GENG, AccessEnv.PROD, null).scope().mills()).containsExactly(BRAND_DONGYUE);
    }

    @Test
    void 改口径默认值_没开3974_和现在一样3976_成功的留记录_不发通知() {
        Map<String, Object> delivered = body("taxIncluded", false, "priceTerm", "DELIVERED", "weightMode", "SCALE");
        client.put(ADMIN, DEFAULTS, delivered).denied(409, 3974);
        open(ADMIN).ok();
        notify.clear();

        client.put(ADMIN, DEFAULTS, body("taxIncluded", true, "priceTerm", "EX_WAREHOUSE", "weightMode",
                "THEORETICAL")).denied(400, 3976);
        client.put(ADMIN, DEFAULTS, body("taxIncluded", true, "priceTerm", "EX_WAREHOUSE")).denied(400, 2002);
        client.put(ADMIN, DEFAULTS, body("taxIncluded", true, "priceTerm", "EX_WAREHOUSE", "weightMode", "理计"))
                .denied(400, 2003);

        JsonNode changed = client.put(ADMIN, DEFAULTS, delivered).ok();
        assertThat(changed.get("defaults").get("priceTerm").asText()).isEqualTo("DELIVERED");
        JsonNode latest = client.get(ADMIN, CHANGES).ok().get("items").get(0);
        assertThat(fieldNames(latest)).containsExactly("changeId", "type", "summary", "defaults", "changedAt",
                "operatorName");
        assertThat(latest.get("type").asText()).isEqualTo("DEFAULTS");
        assertThat(latest.get("summary").asText()).isEqualTo("口径默认值改为：不含税、送到价、磅计");
        assertThat(latest.get("defaults")).isEqualTo(changed.get("defaults"));
        assertThat(notify.published()).as("通知只有开关、范围、用途三种").isEmpty();
    }

    // ---------------------------------------------------------------- 关闭、清除

    @Test
    void 关闭_同时清除已上传的价格_设置变成关闭_范围留着_登记一个清除请求_留痕_通知() {
        client.post(ADMIN, CLOSE, body()).denied(409, 3970);
        client.post(ADMIN, OPEN, body("termsConfirmed", true, "usage", "SHARE", "scope",
                scope(List.of("PIPE"), List.of(), List.of(), List.of()))).ok();
        notify.clear();
        audit.clear();

        JsonNode closed = client.post(ADMIN, CLOSE, body("purgeUploaded", true)).ok();

        assertThat(fieldNames(closed)).containsExactly("setting", "purge");
        JsonNode setting = closed.get("setting");
        assertThat(fieldNames(setting)).as("关着的时候没有用途，有关闭时间").containsExactlyElementsOf(VIEW_FIELDS_CLOSED);
        assertThat(setting.get("status").asText()).isEqualTo("OFF");
        assertThat(setting.get("enabled").asBoolean()).isFalse();
        assertThat(texts(setting.get("scope").get("categories"), null)).as("范围留着，再开启时带出来")
                .containsExactly("PIPE");
        assertToday(setting.get("closedAt"));
        JsonNode purge = closed.get("purge");
        assertThat(fieldNames(purge)).as("没有清了多少行；应用没有配清除的消息主题，请求停在已登记")
                .containsExactly("requestId", "range", "status", "requestedAt", "requestedByName");
        assertThat(purge.get("requestId").asText()).matches("[1-9][0-9]*");
        assertThat(purge.get("range").asText()).isEqualTo("ALL");
        assertThat(purge.get("status").asText()).isEqualTo("REQUESTED");
        assertThat(purge.get("requestedByName").asText()).isEqualTo("虚构用户11");
        assertToday(purge.get("requestedAt"));

        assertThat(status(GENG)).isEqualTo("OFF");
        assertThat(changeTypes(GENG)).as("关闭并清除是一次变更，一条记录").containsExactly("SWITCH", "SWITCH");
        assertThat(purgeRows(GENG)).containsExactly("ALL - REQUESTED");
        assertThat(client.get(ADMIN, PURGES).ok().get("items").get(0)).isEqualTo(purge);
        assertThat(texts(client.get(ADMIN, CHANGES).ok().get("items"), "summary")).containsExactly(
                "关闭价格上传，并清除已上传的价格与金额（全部）", "开启价格上传（参与对上游的聚合披露）");
        assertThat(audited()).extracting(row -> row.event().objectType())
                .containsExactly(PriceUploadService.OBJECT_SETTING);
        assertThat(notifiedItems()).containsExactly("开关");
        assertThat(settingLookup.priceOf(GENG, AccessEnv.PROD, null)).isEqualTo(UploadSettingPrice.OFF);
        assertThat(listingLookup.providesPrice(GENG)).isEqualTo(Optional.of(false));

        // 再开启：范围带出来
        assertThat(texts(open(ADMIN).ok().get("scope").get("categories"), null)).containsExactly("PIPE");
    }

    @Test
    void 关闭_不选清除_已上传的价格保留_没有清除请求() {
        open(ADMIN).ok();

        JsonNode closed = client.post(ADMIN, CLOSE, body("purgeUploaded", false)).ok();

        assertThat(fieldNames(closed)).containsExactly("setting");
        assertThat(purgeRows(GENG)).isEmpty();
        assertThat(changeTypes(GENG)).containsExactly("SWITCH", "SWITCH");
        assertThat(client.get(ADMIN, PURGES).ok().get("items")).isEmpty();
    }

    @Test
    void 提交清除_开着关着都可以_指定日期之前的要带日期且不晚于今天3978_只登记不返回行数() {
        JsonNode all = client.post(ADMIN, PURGES, body("range", "ALL")).ok();
        assertThat(all.get("status").asText()).isEqualTo("REQUESTED");
        assertThat(status(GENG)).as("关着的时候提交清除不建设置行").isNull();

        client.post(ADMIN, PURGES, body("range", "BEFORE_DATE")).denied(400, 3978);
        client.post(ADMIN, PURGES, body("range", "BEFORE_DATE", "beforeDate", today.plusDays(1).toString()))
                .denied(400, 3978);
        client.post(ADMIN, PURGES, body("range", "ALL", "beforeDate", today.toString())).denied(400, 3978);
        client.post(ADMIN, PURGES, body()).denied(400, 2002);
        client.post(ADMIN, PURGES, body("range", "LAST_MONTH")).denied(400, 2003);
        client.post(ADMIN, PURGES, body("range", "BEFORE_DATE", "beforeDate", "2026/11/01")).denied(400, 2003);

        open(ADMIN).ok();
        JsonNode before = client.post(ADMIN, PURGES, body("range", "BEFORE_DATE", "beforeDate", "2026-11-01")).ok();
        assertThat(fieldNames(before)).containsExactly("requestId", "range", "beforeDate", "status", "requestedAt",
                "requestedByName");
        assertThat(before.get("beforeDate").asText()).isEqualTo("2026-11-01");
        assertThat(status(GENG)).as("提交清除不改开关").isEqualTo("ON_SHARE");

        assertThat(purgeRows(GENG)).containsExactly("ALL - REQUESTED", "BEFORE_DATE 2026-11-01 REQUESTED");
        assertThat(texts(client.get(ADMIN, PURGES).ok().get("items"), "range")).as("新的在前")
                .containsExactly("BEFORE_DATE", "ALL");
        assertThat(texts(client.get(ADMIN, CHANGES).ok().get("items"), "summary")).contains(
                "清除已上传的价格与金额（业务日期早于 2026-11-01 的）");
        assertThat(notify.of(NotifyEvent.DN_PRICE_SETTING_CHANGED)).as("提交清除不发通知，只有开启那一条").hasSize(1);
    }

    // ---------------------------------------------------------------- 列表翻页

    @Test
    void 变更记录和清除请求_一页一页翻_新的在前_不重不漏_参数不对拒绝() {
        open(ADMIN).ok();
        client.put(ADMIN, SCOPE, scope(List.of("PIPE"), List.of(), List.of(), List.of())).ok();
        client.put(ADMIN, SCOPE, scope(List.of("PIPE", "SECTION_STEEL"), List.of(), List.of(), List.of())).ok();
        client.post(ADMIN, PURGES, body("range", "ALL")).ok();
        client.post(ADMIN, PURGES, body("range", "BEFORE_DATE", "beforeDate", "2026-10-01")).ok();
        client.post(ADMIN, PURGES, body("range", "ALL")).ok();

        JsonNode first = client.get(ADMIN, CHANGES + "?pageSize=4").ok();
        assertThat(fieldNames(first)).containsExactly("items", "nextCursor");
        assertThat(texts(first.get("items"), "type")).containsExactly("PURGE", "PURGE", "PURGE", "SCOPE");
        JsonNode second = client.get(ADMIN, CHANGES + "?pageSize=4&cursor=" + first.get("nextCursor").asText()).ok();
        assertThat(fieldNames(second)).containsExactly("items");
        assertThat(texts(second.get("items"), "type")).containsExactly("SCOPE", "SWITCH");

        JsonNode purges = client.get(ADMIN, PURGES + "?pageSize=2").ok();
        assertThat(texts(purges.get("items"), "range")).containsExactly("ALL", "BEFORE_DATE");
        assertThat(texts(client.get(ADMIN, PURGES + "?pageSize=2&cursor=" + purges.get("nextCursor").asText()).ok()
                .get("items"), "range")).containsExactly("ALL");

        for (String list : List.of(CHANGES, PURGES)) {
            client.get(ADMIN, list + "?pageSize=0").denied(400, 2003);
            client.get(ADMIN, list + "?pageSize=101").denied(400, 2003);
            client.get(ADMIN, list + "?cursor=xyz").denied(400, 2003);
        }
    }

    // ---------------------------------------------------------------- 权限、企业隔离、非钢材企业

    @Test
    void 没有登录的一律1101() {
        client.get(null, PRICE).denied(401, 1101);
        client.get(null, CHANGES).denied(401, 1101);
        client.get(null, PURGES).denied(401, 1101);
        open(null).denied(401, 1101);
        client.post(null, CLOSE, body()).denied(401, 1101);
        client.post(null, PURGES, body("range", "ALL")).denied(401, 1101);
        assertThat(rowsOf(GENG)).isZero();
    }

    @Test
    void 数据管理员_接口对接员_只读成员_九个接口都没有权限1102_设置没有被改() {
        open(ADMIN).ok();
        for (String account : List.of(DATA, INTEGRATOR, READONLY)) {
            client.get(account, PRICE).denied(403, 1102);
            client.get(account, CHANGES).denied(403, 1102);
            client.get(account, PURGES).denied(403, 1102);
            open(account).denied(403, 1102);
            client.post(account, CLOSE, body("purgeUploaded", true)).denied(403, 1102);
            client.post(account, USAGE, body("usage", "SHARE")).denied(403, 1102);
            client.put(account, SCOPE, scope(List.of("PIPE"), List.of(), List.of(), List.of())).denied(403, 1102);
            client.put(account, DEFAULTS, body("taxIncluded", false, "priceTerm", "DELIVERED", "weightMode",
                    "SCALE")).denied(403, 1102);
            client.post(account, PURGES, body("range", "ALL")).denied(403, 1102);
        }
        assertThat(status(GENG)).isEqualTo("ON_SHARE");
        assertThat(changeTypes(GENG)).containsExactly("SWITCH");
        assertThat(purgeRows(GENG)).isEmpty();
    }

    @Test
    void 两家企业各管各的_看不到也改不到对方的() {
        open(ADMIN).ok();
        client.post(ADMIN, PURGES, body("range", "ALL")).ok();

        assertThat(view(OTHER_ENTERPRISE).get("status").asText()).isEqualTo("OFF");
        assertThat(client.get(OTHER_ENTERPRISE, CHANGES).ok().get("items")).isEmpty();
        assertThat(client.get(OTHER_ENTERPRISE, PURGES).ok().get("items")).isEmpty();
        client.post(OTHER_ENTERPRISE, CLOSE, body()).denied(409, 3970);
        client.put(OTHER_ENTERPRISE, SCOPE, scope(List.of("PIPE"), List.of(), List.of(), List.of()))
                .denied(409, 3974);

        open(OTHER_ENTERPRISE).ok();
        client.post(OTHER_ENTERPRISE, CLOSE, body()).ok();
        assertThat(status(GENG)).as("别的企业关闭不影响这一家").isEqualTo("ON_SHARE");
        assertThat(status(XIN)).isEqualTo("OFF");
        assertThat(changeTypes(XIN)).containsExactly("SWITCH", "SWITCH");
        assertThat(purgeRows(XIN)).isEmpty();
        assertThat(notify.of(NotifyEvent.DN_PRICE_SETTING_CHANGED)).extracting(NotificationRequest::enterpriseId)
                .containsExactly(GENG, XIN, XIN);
    }

    @Test
    void 只经营非钢材的企业_没有价格上传这一块_六个修改接口都拒绝3979_别的企业不受影响() {
        gengAdmitted(true);

        JsonNode view = view(ADMIN);
        assertThat(view.get("applicable").asBoolean()).isFalse();
        assertThat(view.get("status").asText()).isEqualTo("OFF");
        open(ADMIN).denied(409, 3979);
        client.post(ADMIN, CLOSE, body()).denied(409, 3979);
        client.post(ADMIN, USAGE, body("usage", "SHARE")).denied(409, 3979);
        client.put(ADMIN, SCOPE, scope(List.of("PIPE"), List.of(), List.of(), List.of())).denied(409, 3979);
        client.put(ADMIN, DEFAULTS, body("taxIncluded", false, "priceTerm", "DELIVERED", "weightMode", "SCALE"))
                .denied(409, 3979);
        client.post(ADMIN, PURGES, body("range", "ALL")).denied(409, 3979);
        assertThat(rowsOf(GENG)).isZero();
        assertThat(notify.published()).isEmpty();

        assertThat(view(OTHER_ENTERPRISE).get("applicable").asBoolean()).isTrue();
        open(OTHER_ENTERPRISE).ok();
    }

    @Test
    void 经营钢材的企业_准入通过以后照常能开() {
        gengAdmitted(false);

        assertThat(view(ADMIN).get("applicable").asBoolean()).isTrue();
        assertThat(open(ADMIN).ok().get("status").asText()).isEqualTo("ON_SHARE");
    }
}
