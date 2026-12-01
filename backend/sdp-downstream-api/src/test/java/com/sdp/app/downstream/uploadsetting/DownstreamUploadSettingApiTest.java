package com.sdp.app.downstream.uploadsetting;

import static com.sdp.app.downstream.uploadsetting.UploadSettingApiClient.fieldNames;
import static com.sdp.app.downstream.uploadsetting.UploadSettingApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.access.AccessApp;
import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.setting.UploadGrainScheduler;
import com.sdp.access.setting.UploadGrainService;
import com.sdp.app.downstream.DownstreamApiApplication;
import com.sdp.app.downstream.uploadsetting.UploadSettingApiClient.Reply;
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
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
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
 * 下游经销端“上传设置”页的四个粒度接口（看粒度、提交切换、撤销、切换记录），在真的应用上走真的 HTTP：
 * 真的启动类和 application.yml、替身登录、业务库里正式的表（迁移 V230 建的粒度切换表）、这个应用自己的数据库账号
 * （用的就是 T-M2-03 加的那一条表级授权）。审计和通知是放在内存里的替身。
 *
 * <p>企业只能从登录态来，替身登录的账号又固定在两家种子企业上（dn_ 开头的在 9200011，dual_ 开头的在 9200021），
 * 所以这个测试写的应用、粒度切换是这两家企业的。种子企业没有接入应用，来源系统由这个测试自己造（标识 9640500001 起）。
 * 每个测试开头和全部结束时把自己造的应用、这两家在粒度切换表里的行删干净，跑完不留数据，种子数据（企业、成员）不动。
 * 应用的账号对这些表没有删除的权限，造应用、删除、摆出“已经到了生效业务日期”的局面用测试环境的管理员账号。
 *
 * <p>应用里的时钟是真的，所以日期都从“今天”算；到生效业务日期自动生效的定时任务不在这个应用里跑（见最后一个测试），
 * 它的规则在 sdp-access 的 UploadGrainServiceIT 里用可以拨的时钟测。
 */
@SpringBootTest(classes = DownstreamApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DownstreamUploadSettingApiTest {

    private static final String GRAIN = "/api/downstream/upload-settings/grain";
    private static final String SWITCHES = GRAIN + "/switches";

    /** dn_ 开头的四个账号所在的企业。 */
    private static final long GENG = 9_200_011L;
    /** dual_ 开头的账号所在的企业。 */
    private static final long XIN = 9_200_021L;
    /** 这个测试造的应用的标识，从这个数起。 */
    private static final long FIRST_APP = 9_640_500_001L;
    private static final long LAST_APP = 9_640_500_009L;
    /** 这个测试直接写进表里的切换的标识，从这个数起。 */
    private static final long FIRST_SWITCH = 9_640_500_101L;

    private static final String ADMIN = "dn_admin";
    private static final String DATA = "dn_data";
    private static final String INTEGRATOR = "dn_integrator";
    private static final String READONLY = "dn_readonly";
    private static final String OTHER_ENTERPRISE = "dual_admin";

    private static final String HQ = "UPS-HQ";
    private static final String WX = "UPS-WX";
    private static final LocalDateTime REGISTERED = LocalDateTime.of(2026, 9, 21, 9, 5);

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notify;

    @Autowired
    private ParamReader params;

    @Autowired
    private ApplicationContext context;

    private JdbcTemplate admin;
    private UploadSettingApiClient client;
    private LocalDate today;

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
        client = new UploadSettingApiClient(port);
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
        notify.clear();
        today = LocalDate.now(AccessTime.ZONE);
        // 耿：正式环境两个来源系统、沙箱环境一个；辛：正式环境一个
        registerSource(FIRST_APP, GENG, AccessEnv.PROD, HQ, "总部 ERP", REGISTERED);
        registerSource(FIRST_APP + 1, GENG, AccessEnv.PROD, WX, "无锡分公司进销存", REGISTERED.plusDays(1));
        registerSource(FIRST_APP + 2, GENG, AccessEnv.SANDBOX, HQ, "总部 ERP", REGISTERED.plusDays(2));
        registerSource(FIRST_APP + 3, XIN, AccessEnv.PROD, HQ, "辛的 ERP", REGISTERED.plusDays(3));
    }

    @AfterAll
    void deleteRows() {
        admin.update("DELETE FROM upload_grain_switch WHERE enterprise_id IN (?, ?)", GENG, XIN);
        admin.update("DELETE FROM access_app WHERE app_id BETWEEN ? AND ?", FIRST_APP, LAST_APP);
    }

    // ---------------------------------------------------------------- 辅助

    private void registerSource(long appId, long enterpriseId, AccessEnv env, String sourceSystem, String name,
            LocalDateTime createdAt) {
        new JdbcAccessAppStore(admin).insert(new AccessApp(appId, enterpriseId, env,
                env.appKeyPrefix() + "ups" + appId, name + "上传", sourceSystem, name, AccessAppStatus.ENABLED, false,
                List.of(), null, null, 1, createdAt, createdAt), 1L);
    }

    /** 直接往表里写一条切换，摆出接口造不出来的局面（已经到了生效业务日期的、上个月提交的）。 */
    private long insertSwitch(int seq, long enterpriseId, String env, String source, String from, String to,
            LocalDate effective, String status, LocalDateTime submittedAt) {
        long switchId = FIRST_SWITCH + seq;
        admin.update("INSERT INTO upload_grain_switch (switch_id, enterprise_id, env, source_system, from_grain, "
                + "to_grain, effective_date, status, pending_marker, submitted_by, submitted_by_name, submitted_at, "
                + "cancelled_by, cancelled_by_name, cancelled_at, activated_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 9100011, '虚构用户11', ?, ?, ?, ?, ?, ?)",
                switchId, enterpriseId, env, source, from, to, effective, status,
                status.equals("PENDING") ? 1 : null, submittedAt,
                status.equals("CANCELLED") ? 9_100_011L : null, status.equals("CANCELLED") ? "虚构用户11" : null,
                status.equals("CANCELLED") ? submittedAt.plusHours(1) : null,
                status.equals("ACTIVE") ? effective.atStartOfDay() : null, submittedAt);
        return switchId;
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private static Map<String, Object> switchBody(String env, String source, String toGrain, LocalDate effective) {
        return body("env", env, "sourceSystem", source, "toGrain", toGrain, "effectiveDate", effective.toString());
    }

    private Reply submit(String account, String env, String source, String toGrain, LocalDate effective) {
        return client.post(account, SWITCHES, switchBody(env, source, toGrain, effective));
    }

    private JsonNode grains(String account, String env) {
        return client.get(account, GRAIN + "?env=" + env).ok();
    }

    private JsonNode sourceOf(JsonNode list, String source) {
        for (JsonNode item : list.get("items")) {
            if (item.get("sourceSystem").asText().equals(source)) {
                return item;
            }
        }
        throw new AssertionError("没有来源系统 " + source + "：" + list);
    }

    private List<String> rows(long enterpriseId) {
        return admin.queryForList("SELECT CONCAT(env, ' ', source_system, ' ', from_grain, '>', to_grain, ' ', "
                + "effective_date, ' ', status) FROM upload_grain_switch WHERE enterprise_id = ? ORDER BY switch_id",
                String.class, enterpriseId);
    }

    private List<InMemoryAuditLogger.Row> changes() {
        return audit.rows().stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS)
                .filter(row -> row.event().action() == AuditAction.UPLOAD_SETTING_CHANGE).toList();
    }

    // ---------------------------------------------------------------- 看粒度

    @Test
    void 看粒度_没有切换过的来源系统都是行级_字段和契约一致_两个环境分开_别的企业的看不到() {
        JsonNode prod = grains(DATA, "PROD");
        assertThat(fieldNames(prod)).containsExactly("env", "earliestEffectiveDate", "maxSwitchesPerMonth", "items");
        assertThat(prod.get("env").asText()).isEqualTo("PROD");
        assertThat(prod.get("earliestEffectiveDate").asText()).isEqualTo(today.plusDays(1).toString());
        assertThat(prod.get("maxSwitchesPerMonth").asInt())
                .isEqualTo(params.snapshot().intValue(PlatformParams.INGEST_GRANULARITY_SWITCH_PER_MONTH))
                .isEqualTo(1);
        assertThat(texts(prod.get("items"), "sourceSystem")).containsExactly(HQ, WX);
        JsonNode hq = prod.get("items").get(0);
        assertThat(fieldNames(hq)).as("没有待生效的切换时没有 pendingSwitch").containsExactly("sourceSystem",
                "sourceSystemName", "grain", "grainEffectiveFrom", "switchesThisMonth", "canSwitch");
        assertThat(hq.get("sourceSystemName").asText()).isEqualTo("总部 ERP");
        assertThat(hq.get("grain").asText()).isEqualTo("LINE");
        assertThat(hq.get("grainEffectiveFrom").asText()).isEqualTo("2026-09-21");
        assertThat(hq.get("switchesThisMonth").asInt()).isZero();
        assertThat(hq.get("canSwitch").asBoolean()).isTrue();
        assertThat(prod.get("items").get(1).get("grainEffectiveFrom").asText()).isEqualTo("2026-09-22");

        assertThat(texts(grains(INTEGRATOR, "SANDBOX").get("items"), "sourceSystem")).containsExactly(HQ);
        JsonNode other = grains(OTHER_ENTERPRISE, "PROD");
        assertThat(texts(other.get("items"), "sourceSystemName")).containsExactly("辛的 ERP");
        assertThat(grains(OTHER_ENTERPRISE, "SANDBOX").get("items")).isEmpty();
        assertThat(rows(GENG)).as("看一眼不往表里写").isEmpty();
        assertThat(changes()).isEmpty();
    }

    // ---------------------------------------------------------------- 提交、撤销

    @Test
    void 提交切换_返回待生效_页面上看得到_留痕_只动这一个来源系统这一个环境_别的企业看不到() {
        JsonNode submitted = submit(ADMIN, "PROD", HQ, "DAILY_SUMMARY", today.plusDays(1)).ok();
        assertThat(fieldNames(submitted)).as("没撤销的没有撤销时间、撤销人；不给企业标识、用户标识").containsExactly("switchId",
                "env", "sourceSystem", "fromGrain", "toGrain", "effectiveDate", "status", "cancellable", "submittedAt",
                "submittedByName");
        String switchId = submitted.get("switchId").asText();
        assertThat(switchId).matches("[1-9][0-9]*");
        assertThat(submitted.get("env").asText()).isEqualTo("PROD");
        assertThat(submitted.get("sourceSystem").asText()).isEqualTo(HQ);
        assertThat(submitted.get("fromGrain").asText()).isEqualTo("LINE");
        assertThat(submitted.get("toGrain").asText()).isEqualTo("DAILY_SUMMARY");
        assertThat(submitted.get("effectiveDate").asText()).isEqualTo(today.plusDays(1).toString());
        assertThat(submitted.get("status").asText()).isEqualTo("PENDING");
        assertThat(submitted.get("cancellable").asBoolean()).isTrue();
        assertThat(submitted.get("submittedByName").asText()).isEqualTo("虚构用户11");
        OffsetDateTime submittedAt = OffsetDateTime.parse(submitted.get("submittedAt").asText());
        assertThat(submittedAt.getOffset().getTotalSeconds()).as("时间带东八区的偏移").isEqualTo(8 * 3600);
        assertThat(submittedAt.toLocalDate()).isEqualTo(today);
        assertThat(rows(GENG)).containsExactly("PROD " + HQ + " LINE>DAILY_SUMMARY " + today.plusDays(1) + " PENDING");

        // 今天还是行级；页面上带着这条待生效的切换，本月次数是 1，不能再提交
        JsonNode prod = grains(INTEGRATOR, "PROD");
        JsonNode hq = sourceOf(prod, HQ);
        assertThat(hq.get("grain").asText()).isEqualTo("LINE");
        assertThat(hq.get("grainEffectiveFrom").asText()).isEqualTo("2026-09-21");
        assertThat(hq.get("pendingSwitch")).isEqualTo(submitted);
        assertThat(hq.get("switchesThisMonth").asInt()).isEqualTo(1);
        assertThat(hq.get("canSwitch").asBoolean()).isFalse();
        // 另一个来源系统、沙箱环境、别的企业都没动
        JsonNode wx = sourceOf(prod, WX);
        assertThat(wx.has("pendingSwitch")).isFalse();
        assertThat(wx.get("switchesThisMonth").asInt()).isZero();
        assertThat(wx.get("canSwitch").asBoolean()).isTrue();
        assertThat(sourceOf(grains(DATA, "SANDBOX"), HQ).has("pendingSwitch")).isFalse();
        assertThat(sourceOf(grains(OTHER_ENTERPRISE, "PROD"), HQ).has("pendingSwitch")).isFalse();
        assertThat(client.get(OTHER_ENTERPRISE, SWITCHES + "?env=PROD").ok().get("items")).isEmpty();

        // 留痕：一条“上传设置变更”，操作人是登录的人，记着改成了什么
        assertThat(changes()).hasSize(1);
        InMemoryAuditLogger.Row row = changes().get(0);
        assertThat(row.actor().userId()).isEqualTo(9_100_011L);
        assertThat(row.actor().enterpriseId()).isEqualTo(GENG);
        assertThat(row.event().objectType()).isEqualTo(UploadGrainService.OBJECT_SWITCH);
        assertThat(row.event().objectId()).isEqualTo(switchId);
        assertThat(notify.published()).as("提交不发通知").isEmpty();
    }

    @Test
    void 撤销_变成已取消_可以看到谁什么时候撤销的_留痕_再撤销被拒绝() {
        String switchId = submit(ADMIN, "PROD", HQ, "DAILY_SUMMARY", today.plusDays(3)).ok().get("switchId").asText();
        audit.clear();

        JsonNode cancelled = client.post(ADMIN, SWITCHES + "/" + switchId + "/cancel", null).ok();
        assertThat(fieldNames(cancelled)).containsExactly("switchId", "env", "sourceSystem", "fromGrain", "toGrain",
                "effectiveDate", "status", "cancellable", "submittedAt", "submittedByName", "cancelledAt",
                "cancelledByName");
        assertThat(cancelled.get("switchId").asText()).isEqualTo(switchId);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancellable").asBoolean()).isFalse();
        assertThat(cancelled.get("cancelledByName").asText()).isEqualTo("虚构用户11");
        assertThat(OffsetDateTime.parse(cancelled.get("cancelledAt").asText()).toLocalDate()).isEqualTo(today);
        assertThat(rows(GENG)).containsExactly("PROD " + HQ + " LINE>DAILY_SUMMARY " + today.plusDays(3) + " CANCELLED");
        assertThat(changes()).hasSize(1);
        assertThat(changes().get(0).event().objectId()).isEqualTo(switchId);

        // 页面上不再有待生效的；撤销了的也算本月的次数，所以这个月不能再提交
        JsonNode hq = sourceOf(grains(ADMIN, "PROD"), HQ);
        assertThat(hq.has("pendingSwitch")).isFalse();
        assertThat(hq.get("grain").asText()).isEqualTo("LINE");
        assertThat(hq.get("switchesThisMonth").asInt()).isEqualTo(1);
        assertThat(hq.get("canSwitch").asBoolean()).isFalse();

        // 已取消的不能再撤销：SM-10 里没有这条转换
        client.post(ADMIN, SWITCHES + "/" + switchId + "/cancel", null).denied(409, 3942);
        assertThat(changes()).hasSize(1);
    }

    @Test
    void 提交被拒绝的各种情况_各有各的错误码_什么都没写进去() {
        submit(ADMIN, "PROD", HQ, "DAILY_SUMMARY", today).denied(400, 3944);
        submit(ADMIN, "PROD", HQ, "DAILY_SUMMARY", today.minusDays(1)).denied(400, 3944);
        submit(ADMIN, "PROD", "UPS-NONE", "DAILY_SUMMARY", today.plusDays(1)).denied(404, 3940);
        // 沙箱环境里没有登记过无锡这个来源系统
        submit(ADMIN, "SANDBOX", WX, "DAILY_SUMMARY", today.plusDays(1)).denied(404, 3940);
        // 别的企业的来源系统编码一样也不相干：辛没有 UPS-WX
        submit(OTHER_ENTERPRISE, "PROD", WX, "DAILY_SUMMARY", today.plusDays(1)).denied(404, 3940);
        // 本来就是行级
        submit(ADMIN, "PROD", HQ, "LINE", today.plusDays(1)).denied(400, 3945);

        Map<String, Object> noDate = switchBody("PROD", HQ, "DAILY_SUMMARY", today.plusDays(1));
        noDate.remove("effectiveDate");
        client.post(ADMIN, SWITCHES, noDate).denied(400, 2002);
        Map<String, Object> noSource = switchBody("PROD", HQ, "DAILY_SUMMARY", today.plusDays(1));
        noSource.remove("sourceSystem");
        client.post(ADMIN, SWITCHES, noSource).denied(400, 2002);
        client.post(ADMIN, SWITCHES, body("env", "PROD", "sourceSystem", HQ, "toGrain", "WEEKLY", "effectiveDate",
                today.plusDays(1).toString())).denied(400, 2003);
        client.post(ADMIN, SWITCHES, body("env", "TEST", "sourceSystem", HQ, "toGrain", "LINE", "effectiveDate",
                today.plusDays(1).toString())).denied(400, 2003);
        client.post(ADMIN, SWITCHES, body("env", "PROD", "sourceSystem", HQ, "toGrain", "DAILY_SUMMARY",
                "effectiveDate", "明天")).denied(400, 2003);
        client.post(ADMIN, SWITCHES, "{不是 JSON").denied(400, 2004);
        client.get(ADMIN, GRAIN).denied(400, 2002);
        client.get(ADMIN, GRAIN + "?env=TEST").denied(400, 2003);

        assertThat(rows(GENG)).isEmpty();
        assertThat(rows(XIN)).isEmpty();
        assertThat(changes()).isEmpty();
    }

    @Test
    void 同一个来源系统同时只有一条待生效_每个自然月的次数有上限_上个月提交的不算() {
        // 上个月提交、已经生效的一次：不占这个月的次数
        insertSwitch(1, GENG, "PROD", HQ, "LINE", "DAILY_SUMMARY", today.minusDays(40), "ACTIVE",
                today.withDayOfMonth(1).atStartOfDay().minusSeconds(1));
        JsonNode before = sourceOf(grains(ADMIN, "PROD"), HQ);
        assertThat(before.get("grain").asText()).isEqualTo("DAILY_SUMMARY");
        assertThat(before.get("grainEffectiveFrom").asText()).isEqualTo(today.minusDays(40).toString());
        assertThat(before.get("switchesThisMonth").asInt()).isZero();
        assertThat(before.get("canSwitch").asBoolean()).isTrue();

        String first = submit(ADMIN, "PROD", HQ, "LINE", today.plusDays(2)).ok().get("switchId").asText();
        // 已经有一条待生效的
        submit(ADMIN, "PROD", HQ, "LINE", today.plusDays(5)).denied(409, 3946);
        // 撤销以后再提交：这个月的一次已经用掉了（撤销的也算）
        client.post(ADMIN, SWITCHES + "/" + first + "/cancel", null).ok();
        submit(ADMIN, "PROD", HQ, "LINE", today.plusDays(5)).denied(409, 3947);
        // 另一个来源系统、另一个环境各算各的
        submit(ADMIN, "PROD", WX, "DAILY_SUMMARY", today.plusDays(1)).ok();
        submit(ADMIN, "SANDBOX", HQ, "DAILY_SUMMARY", today.plusDays(1)).ok();

        assertThat(rows(GENG)).hasSize(4).filteredOn(row -> row.endsWith("PENDING")).hasSize(2);
    }

    @Test
    void 撤销被拒绝的各种情况_别的企业的按不存在_到了生效业务日期的不能撤销_已生效的不能撤销() {
        String own = submit(ADMIN, "PROD", HQ, "DAILY_SUMMARY", today.plusDays(1)).ok().get("switchId").asText();
        audit.clear();

        // 别的企业拿着这个标识：和不存在一样
        client.post(OTHER_ENTERPRISE, SWITCHES + "/" + own + "/cancel", null).denied(404, 3941);
        client.post(ADMIN, SWITCHES + "/9640500999/cancel", null).denied(404, 3941);
        client.post(ADMIN, SWITCHES + "/abc/cancel", null).denied(400, 2003);
        client.post(ADMIN, SWITCHES + "/0/cancel", null).denied(400, 2003);

        // 生效业务日期就是今天、定时任务还没来得及标成已生效的：新粒度已经在用了，不能撤销
        long due = insertSwitch(2, GENG, "PROD", WX, "LINE", "DAILY_SUMMARY", today, "PENDING",
                today.minusDays(1).atTime(9, 0));
        client.post(ADMIN, SWITCHES + "/" + due + "/cancel", null).denied(409, 3948);
        // 已生效的：SM-10 里没有“已生效到已取消”
        long active = insertSwitch(3, GENG, "SANDBOX", HQ, "LINE", "DAILY_SUMMARY", today.minusDays(3), "ACTIVE",
                today.minusDays(5).atTime(9, 0));
        client.post(ADMIN, SWITCHES + "/" + active + "/cancel", null).denied(409, 3942);

        assertThat(rows(GENG)).extracting(row -> row.substring(row.lastIndexOf(' ') + 1))
                .as("直接写进去的两条标识小，排在前面").containsExactly("PENDING", "ACTIVE", "PENDING");
        assertThat(changes()).isEmpty();

        // 到了生效业务日期的那条：页面上已经按新粒度显示，不再当成待生效的；任务标成已生效以前这个来源系统提交不了新的
        JsonNode wx = sourceOf(grains(DATA, "PROD"), WX);
        assertThat(wx.get("grain").asText()).isEqualTo("DAILY_SUMMARY");
        assertThat(wx.get("grainEffectiveFrom").asText()).isEqualTo(today.toString());
        assertThat(wx.has("pendingSwitch")).isFalse();
        assertThat(wx.get("canSwitch").asBoolean()).isFalse();
        submit(ADMIN, "PROD", WX, "LINE", today.plusDays(1)).denied(409, 3946);
    }

    // ---------------------------------------------------------------- 切换记录

    @Test
    void 切换记录_新提交的在前_一页一页翻不重不漏_可以只看一个来源系统_只有本企业这个环境的() {
        LocalDateTime lastMonth = today.minusDays(60).atTime(10, 0);
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String source = i % 2 == 0 ? HQ : WX;
            String status = i == 4 ? "CANCELLED" : "ACTIVE";
            expected.add(0, String.valueOf(insertSwitch(10 + i, GENG, "PROD", source, i % 4 < 2 ? "LINE"
                    : "DAILY_SUMMARY", i % 4 < 2 ? "DAILY_SUMMARY" : "LINE", today.minusDays(50 - i), status,
                    lastMonth.plusDays(i))));
        }
        insertSwitch(20, GENG, "SANDBOX", HQ, "LINE", "DAILY_SUMMARY", today.minusDays(9), "ACTIVE", lastMonth);
        insertSwitch(21, XIN, "PROD", HQ, "LINE", "DAILY_SUMMARY", today.minusDays(9), "ACTIVE", lastMonth);

        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = client.get(DATA, SWITCHES + "?env=PROD&pageSize=2"
                    + (cursor == null ? "" : "&cursor=" + cursor)).ok();
            assertThat(page.get("items").size()).isLessThanOrEqualTo(2);
            seen.addAll(texts(page.get("items"), "switchId"));
            cursor = page.has("nextCursor") ? page.get("nextCursor").asText() : null;
            pages++;
        } while (cursor != null);
        assertThat(seen).containsExactlyElementsOf(expected);
        assertThat(pages).isEqualTo(3);

        JsonNode all = client.get(INTEGRATOR, SWITCHES + "?env=PROD").ok();
        assertThat(fieldNames(all)).as("没有下一页时没有 nextCursor").containsExactly("items");
        JsonNode cancelled = all.get("items").get(0);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancellable").asBoolean()).isFalse();
        assertThat(cancelled.get("cancelledByName").asText()).isEqualTo("虚构用户11");
        assertThat(all.get("items").get(1).get("status").asText()).isEqualTo("ACTIVE");
        assertThat(all.get("items").get(1).has("cancelledAt")).isFalse();

        assertThat(texts(client.get(DATA, SWITCHES + "?env=PROD&sourceSystem=" + WX).ok().get("items"),
                "sourceSystem")).containsExactly(WX, WX);
        assertThat(client.get(DATA, SWITCHES + "?env=PROD&sourceSystem=UPS-NONE").ok().get("items")).isEmpty();
        assertThat(client.get(DATA, SWITCHES + "?env=SANDBOX").ok().get("items")).hasSize(1);
        assertThat(texts(client.get(OTHER_ENTERPRISE, SWITCHES + "?env=PROD").ok().get("items"), "switchId"))
                .containsExactly(String.valueOf(FIRST_SWITCH + 21));

        client.get(DATA, SWITCHES + "?env=PROD&pageSize=0").denied(400, 2003);
        client.get(DATA, SWITCHES + "?env=PROD&pageSize=101").denied(400, 2003);
        client.get(DATA, SWITCHES + "?env=PROD&cursor=xyz").denied(400, 2003);
        client.get(DATA, SWITCHES).denied(400, 2002);
    }

    // ---------------------------------------------------------------- 身份和权限

    @Test
    void 没登录_四个接口都是_401() {
        client.get(null, GRAIN + "?env=PROD").denied(401, 1101);
        client.get(null, SWITCHES + "?env=PROD").denied(401, 1101);
        client.post(null, SWITCHES, switchBody("PROD", HQ, "DAILY_SUMMARY", today.plusDays(1))).denied(401, 1101);
        client.post(null, SWITCHES + "/1/cancel", null).denied(401, 1101);
        assertThat(rows(GENG)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {DATA, INTEGRATOR})
    void 数据管理员和接口对接员_能看不能改(String account) {
        String switchId = submit(ADMIN, "PROD", HQ, "DAILY_SUMMARY", today.plusDays(1)).ok().get("switchId").asText();
        audit.clear();

        assertThat(sourceOf(grains(account, "PROD"), HQ).get("pendingSwitch").get("switchId").asText())
                .isEqualTo(switchId);
        assertThat(texts(client.get(account, SWITCHES + "?env=PROD").ok().get("items"), "switchId"))
                .containsExactly(switchId);
        submit(account, "PROD", WX, "DAILY_SUMMARY", today.plusDays(1)).denied(403, 1102);
        client.post(account, SWITCHES + "/" + switchId + "/cancel", null).denied(403, 1102);

        assertThat(rows(GENG)).containsExactly("PROD " + HQ + " LINE>DAILY_SUMMARY " + today.plusDays(1) + " PENDING");
        assertThat(changes()).isEmpty();
    }

    @Test
    void 只读成员_四个接口都进不来() {
        String switchId = submit(ADMIN, "PROD", HQ, "DAILY_SUMMARY", today.plusDays(1)).ok().get("switchId").asText();

        client.get(READONLY, GRAIN + "?env=PROD").denied(403, 1102);
        client.get(READONLY, SWITCHES + "?env=PROD").denied(403, 1102);
        submit(READONLY, "PROD", WX, "DAILY_SUMMARY", today.plusDays(1)).denied(403, 1102);
        client.post(READONLY, SWITCHES + "/" + switchId + "/cancel", null).denied(403, 1102);
        assertThat(rows(GENG)).hasSize(1).allMatch(row -> row.endsWith("PENDING"));
    }

    // ---------------------------------------------------------------- 装配

    @Test
    void 这个应用里不跑到期生效的定时任务_它只在业务后台跑() {
        assertThat(context.getBeanNamesForType(UploadGrainScheduler.class)).isEmpty();
        assertThat(context.getBeanNamesForType(UploadGrainService.class)).hasSize(1);
    }
}
