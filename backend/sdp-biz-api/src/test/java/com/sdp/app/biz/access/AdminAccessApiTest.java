package com.sdp.app.biz.access;

import static com.sdp.app.biz.access.AdminAccessHttpClient.fieldNames;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.access.AccessAppOpsService;
import com.sdp.access.AccessAppService;
import com.sdp.access.AccessRotationFinisher;
import com.sdp.access.AccessRotationScheduler;
import com.sdp.access.AccessTime;
import com.sdp.access.SdpAccessAutoConfiguration;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.access.AdminAccessHttpClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 运营后台“接入应用与密钥状态”的三个接口（看、停用、重新启用），在真的应用上走真的 HTTP：真的启动类和 application.yml、
 * 替身登录、业务库里正式的表。审计是放在内存里的替身。
 *
 * <p>数据是这个测试自己写进正式表的：两家企业（标识 9615401、9615402，在 V 线的测试专用段里）的五个应用和它们的密钥、
 * 一条调用日志。这个模块不依赖企业档案，所以不用写企业表。每个用例开头把 9615400 至 9615499 这一段清掉重写，
 * 全部跑完再清一遍，不动别的行，也不依赖种子数据。业务后台不能创建应用，所以应用是直接写进表里的。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminAccessApiTest {

    private static final String ENTERPRISES = "/api/biz/admin/enterprises/";

    /** 平台运营（用户标识 9100031）和超级管理员：只有这两个角色进得来。 */
    private static final String OPERATOR = "op_operator";
    private static final long OPERATOR_USER = 9_100_031L;
    private static final String SUPER = "op_super";

    private static final long FIRST = 9_615_400L;
    private static final long LAST = 9_615_499L;
    /** 有四个应用的企业。 */
    private static final long JIA = 9_615_401L;
    /** 有一个应用的企业。 */
    private static final long YI = 9_615_402L;
    /** 这一段里没有应用的企业。 */
    private static final long NOBODY = 9_615_499L;

    /** 甲：正式环境，启用，密钥正常。 */
    private static final long HQ = 9_615_401_001L;
    /** 甲：正式环境，轮换中，新密钥十天后到期。 */
    private static final long WX = 9_615_401_002L;
    /** 甲：沙箱环境，企业自己停用的。 */
    private static final long SANDBOX = 9_615_401_003L;
    /** 甲：正式环境，平台停用的。 */
    private static final long SH = 9_615_401_004L;
    /** 乙：正式环境，启用，密钥昨天过了有效期。 */
    private static final long YI_APP = 9_615_402_001L;

    private static final Map<String, Object> REASON = Map.of("reason", "企业反馈密钥可能泄露，先停用");

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate jdbc;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private ApplicationContext context;

    private AdminAccessHttpClient client;
    private LocalDate today;

    // ---------------------------------------------------------------- 数据

    @BeforeEach
    void resetRows() {
        if (client == null) {
            client = new AdminAccessHttpClient(port);
        }
        deleteRows();
        today = LocalDate.now(AccessTime.ZONE);
        app(HQ, JIA, "PROD", "hy3a8f26c1d07e45", "总部 ERP 上传", "SRC-HQ", "ENABLED", null, null);
        secret(HQ * 10 + 1, HQ, JIA, "PROD", 1, "ACTIVE", "7f3a", today.plusDays(200), null);
        app(WX, JIA, "PROD", "hy9d41b7e2a65c08", "无锡分公司上传", "SRC-WX", "ROTATING", today.plusDays(3), null);
        secret(WX * 10 + 1, WX, JIA, "PROD", 1, "RETIRING", "11aa", today.plusDays(10), today.plusDays(3));
        secret(WX * 10 + 2, WX, JIA, "PROD", 2, "ACTIVE", "c2e9", today.plusDays(10), null);
        app(SANDBOX, JIA, "SANDBOX", "sbx5c07e19ab3d264", "总部 ERP 联调", "SRC-HQ", "DISABLED", null, "ENTERPRISE");
        secret(SANDBOX * 10 + 1, SANDBOX, JIA, "SANDBOX", 1, "ACTIVE", "0b6d", today.plusDays(300), null);
        app(SH, JIA, "PROD", "hy77aa01bb02cc03", "上海分公司上传", "SRC-SH", "DISABLED", null, "OPERATOR");
        secret(SH * 10 + 1, SH, JIA, "PROD", 1, "ACTIVE", "5d5d", today.plusDays(300), null);
        app(YI_APP, YI, "PROD", "hy0102030405060f", "主 ERP 上传", "SRC-ERP", "ENABLED", null, null);
        secret(YI_APP * 10 + 1, YI_APP, YI, "PROD", 1, "ACTIVE", "9e9e", today.minusDays(2), null);
        jdbc.update("INSERT INTO access_call_log (enterprise_id, env, call_date, call_id, app_id, source_system, "
                + "called_at, api, batch_no, row_count, http_status, result_code, result_message, success, "
                + "hint_codes, duration_ms, request_id, created_at) VALUES (?, 'PROD', ?, ?, ?, 'SRC-HQ', ?, "
                + "'POST /sales/batch', 'B-HQ-1', 75, 202, 0, '已受理', 1, '', 186, 'req-1', NOW(3))",
                JIA, today.minusDays(1), JIA * 1000 + 1, HQ, today.minusDays(1).atTime(23, 52, 5));
        audit.clear();
    }

    @AfterAll
    void deleteRows() {
        LocalDate now = LocalDate.now(AccessTime.ZONE);
        jdbc.update("DELETE FROM access_call_log WHERE enterprise_id BETWEEN ? AND ? AND call_date >= ? "
                + "AND call_date <= ?", FIRST, LAST, now.minusDays(40), now.plusDays(1));
        jdbc.update("DELETE FROM access_app_secret WHERE enterprise_id BETWEEN ? AND ?", FIRST, LAST);
        jdbc.update("DELETE FROM access_app WHERE enterprise_id BETWEEN ? AND ?", FIRST, LAST);
    }

    private void app(long appId, long enterpriseId, String env, String appKey, String name, String source,
            String status, LocalDate parallelUntil, String disabledBy) {
        jdbc.update("INSERT INTO access_app (app_id, enterprise_id, env, app_key, app_name, source_system, "
                + "source_system_name, status, ip_whitelist_enabled, ip_whitelist, rotation_ends_at, disabled_by, "
                + "app_version, created_by, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, "
                + "'58.210.36.18', ?, ?, 1, 96154011, NOW(3), NOW(3))",
                appId, enterpriseId, env, appKey, name, source, source + " 的系统", status,
                parallelUntil == null ? null : parallelUntil.plusDays(1).atStartOfDay(), disabledBy);
    }

    /** 密文随便放几个字节：运营侧的三个接口都不解密。 */
    private void secret(long secretId, long appId, long enterpriseId, String env, int seq, String status,
            String tail, LocalDate expiresOn, LocalDate retireOn) {
        jdbc.update("INSERT INTO access_app_secret (secret_id, app_id, enterprise_id, env, secret_seq, status, "
                + "secret_cipher, master_key_id, secret_tail, expires_at, retire_at, created_by, created_at, "
                + "updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, 'local', ?, ?, ?, 96154011, NOW(3), NOW(3))",
                secretId, appId, enterpriseId, env, seq, status, new byte[] {1, 2, 3, 4}, tail,
                expiresOn.plusDays(1).atStartOfDay(), retireOn == null ? null : retireOn.plusDays(1).atStartOfDay());
    }

    private String apps(long enterpriseId) {
        return ENTERPRISES + enterpriseId + "/access-apps";
    }

    private String app(long enterpriseId, long appId, String action) {
        return apps(enterpriseId) + "/" + appId + "/" + action;
    }

    private String statusOf(long appId) {
        Map<String, Object> row = jdbc.queryForMap("SELECT status, disabled_by, app_version FROM access_app "
                + "WHERE app_id = ?", appId);
        return row.get("status") + "/" + (row.get("disabled_by") == null ? "-" : row.get("disabled_by")) + "/"
                + row.get("app_version");
    }

    private JsonNode itemOf(JsonNode list, long appId) {
        for (JsonNode item : list.get("items")) {
            if (item.get("appId").asText().equals(Long.toString(appId))) {
                return item;
            }
        }
        throw new AssertionError("列表里没有应用 " + appId);
    }

    private Row lastSuccess(AuditAction action) {
        List<Row> found = audit.of(action).stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS).toList();
        assertThat(found).as("%s 成功的留痕", action).isNotEmpty();
        return found.get(found.size() - 1);
    }

    private void assertNothingChanged() {
        assertThat(statusOf(HQ)).isEqualTo("ENABLED/-/1");
        assertThat(statusOf(SH)).isEqualTo("DISABLED/OPERATOR/1");
        assertThat(audit.of(AuditAction.KEY_DISABLE)).isEmpty();
        assertThat(audit.of(AuditAction.KEY_ENABLE)).isEmpty();
    }

    // ---------------------------------------------------------------- 看

    @Test
    void 看一家企业的应用_两个环境都有_字段和契约一样_没有密钥_应用标识打了码() {
        Reply reply = client.get(OPERATOR, apps(JIA));
        JsonNode list = reply.ok();

        List<String> order = new ArrayList<>();
        list.get("items").forEach(item -> order.add(item.get("env").asText() + " " + item.get("sourceSystem").asText()));
        assertThat(order).as("正式环境的在前，各自按来源系统编码排")
                .containsExactly("PROD SRC-HQ", "PROD SRC-SH", "PROD SRC-WX", "SANDBOX SRC-HQ");

        JsonNode hq = itemOf(list, HQ);
        assertThat(fieldNames(hq)).containsExactly("appId", "env", "name", "sourceSystem", "sourceSystemName",
                "appKeyMasked", "status", "canEnable", "secretState", "secretExpiresOn", "lastCalledAt");
        assertThat(hq.get("appId").isTextual()).as("标识是字符串").isTrue();
        assertThat(hq.get("name").asText()).isEqualTo("总部 ERP 上传");
        assertThat(hq.get("appKeyMasked").asText()).isEqualTo("hy3a••••7e45");
        assertThat(hq.get("status").asText()).isEqualTo("ENABLED");
        assertThat(hq.get("secretState").asText()).isEqualTo("NORMAL");
        assertThat(hq.get("secretExpiresOn").asText()).isEqualTo(today.plusDays(200).toString());
        assertThat(hq.get("canEnable").asBoolean()).isFalse();
        assertThat(hq.get("lastCalledAt").asText())
                .isEqualTo(today.minusDays(1) + "T23:52:05+08:00");

        JsonNode wx = itemOf(list, WX);
        assertThat(wx.get("status").asText()).isEqualTo("ROTATING");
        assertThat(wx.get("secretState").asText()).as("新密钥十天后到期").isEqualTo("EXPIRING_SOON");
        assertThat(wx.get("parallelUntil").asText()).isEqualTo(today.plusDays(3).toString());
        assertThat(wx.has("lastCalledAt")).isFalse();

        JsonNode sandbox = itemOf(list, SANDBOX);
        assertThat(sandbox.get("secretState").asText()).isEqualTo("DISABLED");
        assertThat(sandbox.get("disabledBy").asText()).isEqualTo("ENTERPRISE");
        assertThat(sandbox.get("canEnable").asBoolean()).as("企业自己停用的，平台不能启用").isFalse();

        JsonNode sh = itemOf(list, SH);
        assertThat(sh.get("disabledBy").asText()).isEqualTo("OPERATOR");
        assertThat(sh.get("canEnable").asBoolean()).isTrue();

        // 密钥的任何部分、完整的应用标识、白名单的内容都不出现
        assertThat(reply.raw()).doesNotContain("7f3a", "c2e9", "0b6d", "hy3a8f26c1d07e45", "58.210.36.18",
                "secretTail", "whitelist");

        Row query = lastSuccess(AuditAction.DATA_QUERY);
        assertThat(query.event().targetEnterpriseId()).as("查看也留痕，填被查看的企业").isEqualTo(JIA);
        assertThat(query.actor().userId()).isEqualTo(OPERATOR_USER);
    }

    @Test
    void 密钥过了有效期而应用没停用的_显示已过有效期_没有应用的企业是空清单_超级管理员也能看() {
        JsonNode yi = itemOf(client.get(SUPER, apps(YI)).ok(), YI_APP);
        assertThat(yi.get("secretState").asText()).isEqualTo("EXPIRED");
        assertThat(yi.get("status").asText()).isEqualTo("ENABLED");

        assertThat(client.get(OPERATOR, apps(NOBODY)).ok().get("items")).isEmpty();
        client.get(OPERATOR, ENTERPRISES + "abc/access-apps").denied(400, 2003);
    }

    // ---------------------------------------------------------------- 停用、重新启用

    @Test
    void 停用再重新启用_留痕上有原因_操作人和被操作的企业() {
        JsonNode disabled = client.post(OPERATOR, app(JIA, HQ, "disable"), REASON).ok();
        assertThat(disabled.get("status").asText()).isEqualTo("DISABLED");
        assertThat(disabled.get("disabledBy").asText()).isEqualTo("OPERATOR");
        assertThat(disabled.get("secretState").asText()).isEqualTo("DISABLED");
        assertThat(disabled.get("canEnable").asBoolean()).isTrue();
        assertThat(statusOf(HQ)).isEqualTo("DISABLED/OPERATOR/2");

        Row row = lastSuccess(AuditAction.KEY_DISABLE);
        assertThat(row.actor().userId()).isEqualTo(OPERATOR_USER);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(JIA);
        assertThat(row.event().reason()).isEqualTo("企业反馈密钥可能泄露，先停用");
        assertThat(row.event().objectId()).isEqualTo(Long.toString(HQ));

        JsonNode enabled = client.post(SUPER, app(JIA, HQ, "enable"), Map.of("reason", "企业已更换密钥保管人")).ok();
        assertThat(enabled.get("status").asText()).isEqualTo("ENABLED");
        assertThat(enabled.has("disabledBy")).isFalse();
        assertThat(enabled.get("secretState").asText()).isEqualTo("NORMAL");
        assertThat(statusOf(HQ)).isEqualTo("ENABLED/-/3");
        assertThat(lastSuccess(AuditAction.KEY_ENABLE).event().targetEnterpriseId()).isEqualTo(JIA);
    }

    @Test
    void 轮换中停用_并行期里的旧密钥当场作废_密文清掉() {
        JsonNode disabled = client.post(OPERATOR, app(JIA, WX, "disable"), REASON).ok();

        assertThat(disabled.get("status").asText()).isEqualTo("DISABLED");
        assertThat(disabled.has("parallelUntil")).isFalse();
        assertThat(jdbc.queryForList("SELECT CONCAT(status, '/', IF(secret_cipher IS NULL, 'cleared', 'kept')) "
                + "FROM access_app_secret WHERE app_id = ? ORDER BY secret_seq", String.class, WX))
                .containsExactly("RETIRED/cleared", "ACTIVE/kept");
    }

    @Test
    void 原因没写_状态不对_不是这家企业的应用_都被拒绝_什么都没改() {
        client.post(OPERATOR, app(JIA, HQ, "disable"), Map.of("reason", "  ")).denied(400, 3853);
        client.post(OPERATOR, app(JIA, HQ, "disable"), "{}").denied(400, 3853);
        client.post(OPERATOR, app(JIA, HQ, "disable"), Map.of("reason", "长".repeat(201))).denied(400, 3853);
        client.post(OPERATOR, app(JIA, SH, "enable"), Map.of("reason", "")).denied(400, 3853);
        client.post(OPERATOR, app(JIA, HQ, "disable"), "{不是 JSON").denied(400, 2004);

        client.post(OPERATOR, app(JIA, HQ, "enable"), REASON).denied(409, 3841);
        client.post(OPERATOR, app(JIA, SH, "disable"), REASON).denied(409, 3841);
        client.post(OPERATOR, app(JIA, SANDBOX, "enable"), REASON).denied(409, 3855);

        // 应用是乙的，路径上写的是甲：按没有这个应用处理
        client.post(OPERATOR, app(JIA, YI_APP, "disable"), REASON).denied(404, 3840);
        client.post(OPERATOR, app(YI, HQ, "disable"), REASON).denied(404, 3840);
        client.post(OPERATOR, app(JIA, 9_615_401_999L, "enable"), REASON).denied(404, 3840);
        client.post(OPERATOR, apps(JIA) + "/abc/disable", REASON).denied(400, 2003);
        client.post(OPERATOR, ENTERPRISES + "0/access-apps/" + HQ + "/disable", REASON).denied(400, 2003);

        assertNothingChanged();
        assertThat(statusOf(SANDBOX)).isEqualTo("DISABLED/ENTERPRISE/1");
        assertThat(statusOf(YI_APP)).isEqualTo("ENABLED/-/1");
    }

    // ---------------------------------------------------------------- 权限：正反两面

    @Test
    void 没有登录_三个接口都是1101_什么都没改() {
        client.get(null, apps(JIA)).denied(401, 1101);
        client.post(null, app(JIA, HQ, "disable"), REASON).denied(401, 1101);
        client.post(null, app(JIA, SH, "enable"), REASON).denied(401, 1101);
        assertNothingChanged();
    }

    @ParameterizedTest
    @ValueSource(strings = {"op_master", "op_quality", "op_finance", "op_auditor", "up_admin", "dn_admin",
            "dn_integrator", "dual_admin", "no_identity"})
    void 别的平台角色和企业的人_三个接口都是1102_什么都没改(String account) {
        Reply list = client.get(account, apps(JIA));
        list.denied(403, 1102);
        assertThat(list.raw()).doesNotContain("总部 ERP 上传");
        client.post(account, app(JIA, HQ, "disable"), REASON).denied(403, 1102);
        client.post(account, app(JIA, SH, "enable"), REASON).denied(403, 1102);
        assertNothingChanged();
        assertThat(audit.of(AuditAction.DATA_QUERY).stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS))
                .isEmpty();
    }

    // ---------------------------------------------------------------- 这个应用里装了什么

    @Test
    void 业务后台只有看和停用启用_没有创建和轮换的服务_并行期到时的检查在这里跑() {
        assertThat(context.getBeansOfType(AccessAppOpsService.class)).hasSize(1);
        assertThat(context.getBeansOfType(AccessAppService.class)).as("平台不能替企业创建应用、轮换密钥").isEmpty();
        assertThat(context.getEnvironment().getProperty(SdpAccessAutoConfiguration.FINISH_INTERVAL)).isEqualTo("5m");
        assertThat(context.getBeansOfType(AccessRotationScheduler.class).values())
                .hasSize(1).allSatisfy(scheduler -> assertThat(scheduler.isRunning()).isTrue());
    }

    @Test
    void 并行期到了的应用_到时间执行的入口把它改回启用_旧密钥失效() {
        // 把乙的应用改成并行期昨天就结束了的轮换中
        jdbc.update("UPDATE access_app SET status = 'ROTATING', rotation_ends_at = ? WHERE app_id = ?",
                LocalDateTime.now(AccessTime.ZONE).minusDays(1), YI_APP);
        jdbc.update("UPDATE access_app_secret SET status = 'RETIRING', retire_at = ? WHERE secret_id = ?",
                LocalDateTime.now(AccessTime.ZONE).minusDays(1), YI_APP * 10 + 1);
        jdbc.update("INSERT INTO access_app_secret (secret_id, app_id, enterprise_id, env, secret_seq, status, "
                + "secret_cipher, master_key_id, secret_tail, expires_at, created_by, created_at, updated_at) "
                + "VALUES (?, ?, ?, 'PROD', 2, 'ACTIVE', ?, 'local', 'beef', ?, 96154011, NOW(3), NOW(3))",
                YI_APP * 10 + 2, YI_APP, YI, new byte[] {5, 6, 7}, today.plusDays(365).atStartOfDay());

        context.getBean(AccessRotationFinisher.class).finishDue(200);

        assertThat(statusOf(YI_APP)).isEqualTo("ENABLED/-/2");
        assertThat(jdbc.queryForList("SELECT CONCAT(status, '/', IF(secret_cipher IS NULL, 'cleared', 'kept')) "
                + "FROM access_app_secret WHERE app_id = ? ORDER BY secret_seq", String.class, YI_APP))
                .containsExactly("RETIRED/cleared", "ACTIVE/kept");
        Row row = lastSuccess(AuditAction.KEY_ROTATE);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(YI);
        assertThat(row.actor().userId()).as("系统任务做的，没有操作人").isNull();
        assertThat(row.actor().enterpriseId()).isEqualTo(YI);
    }
}
