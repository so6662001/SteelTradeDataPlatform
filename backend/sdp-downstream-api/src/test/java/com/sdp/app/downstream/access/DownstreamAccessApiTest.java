package com.sdp.app.downstream.access;

import static com.sdp.app.downstream.access.AccessApiClient.fieldNames;
import static com.sdp.app.downstream.access.AccessApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.access.AccessCallLogWriter;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessQuota;
import com.sdp.access.AccessQuotaLookup;
import com.sdp.access.AccessTime;
import com.sdp.access.persistence.biz.JdbcAccessCallLogStore;
import com.sdp.app.downstream.DownstreamApiApplication;
import com.sdp.app.downstream.access.AccessApiClient.Reply;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.params.ParamReader;
import com.sdp.enterprise.ops.IngestQuota;
import com.sdp.enterprise.ops.IngestQuotaDefaults;
import com.sdp.enterprise.ops.IngestQuotaReader;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 下游经销端“ERP 接口接入”的七个接口（按环境看应用、创建、轮换、白名单、停用、启用、调用日志），在真的应用上走真的 HTTP：
 * 真的启动类和 application.yml、替身登录、业务库里正式的表、这个应用自己的数据库账号（用的就是 T-M2-01 加的四条表级授权）。
 * 审计和通知是放在内存里的替身。
 *
 * <p>企业只能从登录态来，替身登录的账号又固定在两家种子企业上（dn_ 开头的在 9200011，dual_ 开头的在 9200021），
 * 所以这个测试写的应用、密钥、调用日志、准入申请、入驻步骤是这两家企业的。这两家在这些表里本来没有行；
 * 每个测试开头和全部结束时把这两家在这些表里的行删干净，跑完不留数据，种子数据（企业、成员）不动。
 * 应用的账号对这些表没有删除的权限，删除和造调用日志用测试环境的管理员账号。
 */
@SpringBootTest(classes = DownstreamApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class DownstreamAccessApiTest {

    private static final String APPS = "/api/downstream/access/apps";
    private static final String LOGS = "/api/downstream/access/call-logs";

    /** dn_ 开头的四个账号所在的企业。 */
    private static final long GENG = 9_200_011L;
    /** dual_ 开头的账号所在的企业。 */
    private static final long XIN = 9_200_021L;
    /** 这个测试写的准入申请的标识，在 V 线的测试专用段里。 */
    private static final long GENG_APPLICATION = 9_615_000_011L;
    private static final long XIN_APPLICATION = 9_615_000_021L;

    private static final String ADMIN = "dn_admin";
    private static final String DATA = "dn_data";
    private static final String INTEGRATOR = "dn_integrator";
    private static final String READONLY = "dn_readonly";
    private static final String OTHER_ENTERPRISE = "dual_admin";

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private ParamReader params;

    @Autowired
    private ApplicationContext context;

    private JdbcTemplate admin;
    private AccessCallLogWriter logWriter;
    private AccessApiClient client;

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ),
                env.tidbAdminAccount(), env.tidbPassword(env.tidbAdminAccount()));
        admin = new JdbcTemplate(dataSource);
        logWriter = new AccessCallLogWriter(new JdbcAccessCallLogStore(admin,
                new TransactionTemplate(new DataSourceTransactionManager(dataSource))), Clock.system(AccessTime.ZONE));
        client = new AccessApiClient(port);
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
    }

    @AfterAll
    void deleteRows() {
        LocalDate today = LocalDate.now(AccessTime.ZONE);
        admin.update("DELETE FROM access_call_log WHERE enterprise_id IN (?, ?) AND call_date >= ? AND call_date <= ?",
                GENG, XIN, today.minusDays(40), today.plusDays(1));
        admin.update("DELETE FROM access_app_secret WHERE enterprise_id IN (?, ?)", GENG, XIN);
        admin.update("DELETE FROM access_app WHERE enterprise_id IN (?, ?)", GENG, XIN);
        admin.update("DELETE FROM enterprise_onboarding_step WHERE enterprise_id IN (?, ?)", GENG, XIN);
        admin.update("DELETE FROM downstream_admission_category WHERE application_id IN (?, ?)", GENG_APPLICATION,
                XIN_APPLICATION);
        admin.update("DELETE FROM downstream_admission WHERE enterprise_id IN (?, ?)", GENG, XIN);
    }

    // ---------------------------------------------------------------- 辅助

    /** 模拟准入已经通过：准入的提交和审核是另外的接口，这里直接写一份通过了的申请。 */
    private void admitted(long enterpriseId, long applicationId, String name) {
        admin.update("INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, "
                + "status_version, business_form, non_steel_only, source, certified_at_submit, submit_seq, "
                + "submitted_by, submitted_by_name, first_submitted_at, submitted_at, conclusion, reviewed_by, "
                + "reviewed_at, created_at, updated_at) VALUES (?, ?, ?, 'APPROVED', 1, 'TRADER', 0, "
                + "'SELF_REGISTERED', 1, 1, 1, '联系人', NOW(3), NOW(3), 'APPROVE', 9100101, NOW(3), NOW(3), NOW(3))",
                applicationId, enterpriseId, name);
        admin.update("INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, is_main, "
                + "created_at) VALUES (?, 1, 'CONSTRUCTION_STEEL', 1, NOW(3))", applicationId);
    }

    private void gengAdmitted() {
        admitted(GENG, GENG_APPLICATION, "虚构庚钢贸有限公司");
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private static Map<String, Object> createBody(String env, String name, String source) {
        return body("env", env, "name", name, "sourceSystem", source, "sourceSystemName", "总部 ERP",
                "validityYears", 1);
    }

    /** 以接口对接员的身份建一个应用，返回创建的结果（data）。 */
    private JsonNode create(String env, String source) {
        return client.post(INTEGRATOR, APPS, createBody(env, "总部 ERP 上传", source)).ok();
    }

    private JsonNode list(String account, String env) {
        return client.get(account, APPS + "?env=" + env).ok();
    }

    private long count(String table, long enterpriseId) {
        return admin.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE enterprise_id = ?", Long.class,
                enterpriseId);
    }

    private List<AuditAction> auditActions() {
        return audit.rows().stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS)
                .map(row -> row.event().action()).filter(action -> action != AuditAction.LOGIN).toList();
    }

    private void writeLogs(long enterpriseId, AccessEnv env, long appId, String source, int count, int failEvery) {
        LocalDateTime now = AccessTime.now(Clock.system(AccessTime.ZONE));
        List<AccessCallRecord> records = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            boolean failed = failEvery > 0 && i % failEvery == 0;
            // 调用标识和真的一样，越晚的越大：同一天里的日志按它从大到小排
            long callId = enterpriseId * 1_000_000L + (env == AccessEnv.PROD ? 0 : 500_000) + count - i;
            records.add(new AccessCallRecord(callId, enterpriseId, env, appId, source, now.minusHours(i + 1L), "POST /sales/batch",
                    "B-" + source + "-" + i, 100 + i, failed ? 401 : 202, failed ? 1002 : 0,
                    failed ? "签名错误" : "已受理", failed ? List.of() : List.of("PRICE_DROPPED"), 20 + i,
                    "req-" + env + "-" + i));
        }
        logWriter.write(records);
    }

    // ---------------------------------------------------------------- 正常的一整条路

    @Test
    void 创建_轮换_白名单_停用_启用_一路走通_密钥只在创建和轮换时出现一次(CapturedOutput output) {
        gengAdmitted();

        JsonNode created = create("PROD", "SRC-HQ");
        JsonNode app = created.get("app");
        String appId = app.get("appId").asText();
        String secret = created.get("secret").asText();
        assertThat(fieldNames(created)).containsExactly("app", "secret");
        assertThat(secret).matches("sk_live_[0-9a-f]{32}");
        assertThat(app.get("appKey").asText()).matches("hy[0-9a-f]{14}");
        assertThat(app.get("env").asText()).isEqualTo("PROD");
        assertThat(app.get("status").asText()).isEqualTo("ENABLED");
        assertThat(app.get("secretPrefix").asText()).isEqualTo("sk_live_");
        assertThat(app.get("secretTail").asText()).isEqualTo(secret.substring(secret.length() - 4));
        LocalDate today = LocalDate.now(AccessTime.ZONE);
        assertThat(app.get("secretExpiresOn").asText()).isEqualTo(today.plusYears(1).toString());
        assertThat(app.get("whitelistEnabled").asBoolean()).isFalse();
        assertThat(app.has("parallelUntil")).isFalse();
        assertThat(app.has("lastCalledAt")).isFalse();
        assertThat(app.has("disabledBy")).isFalse();

        // 库里没有明文：密钥那一行的每一列都不是它，密文里也找不到它
        Map<String, Object> stored = admin.queryForMap("SELECT * FROM access_app_secret WHERE app_id = ?",
                Long.valueOf(appId));
        assertThat(stored.values()).doesNotContain(secret);
        assertThat(new String((byte[]) stored.get("secret_cipher"), StandardCharsets.ISO_8859_1))
                .doesNotContain(secret).doesNotContain(secret.substring(8));
        assertThat(stored.get("secret_tail")).isEqualTo(secret.substring(secret.length() - 4));

        // 入驻步骤“创建应用与密钥”跟着标成已完成
        assertThat(admin.queryForObject("SELECT status FROM enterprise_onboarding_step WHERE enterprise_id = ? "
                + "AND step_code = 'APP_KEY'", String.class, GENG)).isEqualTo("DONE");

        // 再看列表：只有开头和末四位，哪里都拿不到完整的密钥
        Reply listed = client.get(DATA, APPS + "?env=PROD");
        JsonNode page = listed.ok();
        assertThat(listed.raw()).doesNotContain(secret).doesNotContain(secret.substring(8));
        assertThat(fieldNames(page)).containsExactly("env", "secretPrefix", "quota", "defaultParallelDays",
                "minParallelDays", "maxParallelDays", "maxApps", "maxWhitelistEntries", "logRetentionDays", "items");
        assertThat(page.get("defaultParallelDays").asInt()).isEqualTo(7);
        assertThat(page.get("minParallelDays").asInt()).isEqualTo(1);
        assertThat(page.get("maxParallelDays").asInt()).isEqualTo(14);
        assertThat(page.get("quota").get("ratePerMinute").asInt()).isEqualTo(1200);
        assertThat(page.get("quota").get("batchMaxRows").asInt()).isEqualTo(1000);
        assertThat(texts(page.get("items"), "appId")).containsExactly(appId);
        assertThat(fieldNames(page.get("items").get(0))).doesNotContain("secret", "enterpriseId");

        // 轮换：新密钥只出现这一次，旧密钥并行到七天后的那一天结束
        JsonNode rotated = client.post(ADMIN, APPS + "/" + appId + "/rotate", body()).ok();
        String newSecret = rotated.get("secret").asText();
        assertThat(newSecret).matches("sk_live_[0-9a-f]{32}").isNotEqualTo(secret);
        assertThat(rotated.get("app").get("status").asText()).isEqualTo("ROTATING");
        assertThat(rotated.get("app").get("parallelUntil").asText()).isEqualTo(today.plusDays(7).toString());
        assertThat(rotated.get("app").get("secretTail").asText()).isEqualTo(newSecret.substring(newSecret.length() - 4));
        assertThat(admin.queryForList("SELECT status FROM access_app_secret WHERE app_id = ? ORDER BY secret_seq",
                String.class, Long.valueOf(appId))).containsExactly("RETIRING", "ACTIVE");

        // 白名单：返回规范写法
        JsonNode whitelisted = client.put(INTEGRATOR, APPS + "/" + appId + "/whitelist",
                body("enabled", true, "entries", List.of(" 58.210.36.18 ", "10.8.0.0/16", "58.210.36.18"))).ok();
        assertThat(whitelisted.get("whitelistEnabled").asBoolean()).isTrue();
        assertThat(texts(whitelisted.get("whitelist"), null)).containsExactly("58.210.36.18", "10.8.0.0/16");

        // 停用（从轮换中）：旧密钥当场作废；再启用回到启用
        JsonNode disabled = client.post(ADMIN, APPS + "/" + appId + "/disable", null).ok();
        assertThat(disabled.get("status").asText()).isEqualTo("DISABLED");
        assertThat(disabled.get("disabledBy").asText()).isEqualTo("ENTERPRISE");
        assertThat(disabled.has("parallelUntil")).isFalse();
        assertThat(admin.queryForList("SELECT status FROM access_app_secret WHERE app_id = ? ORDER BY secret_seq",
                String.class, Long.valueOf(appId))).containsExactly("RETIRED", "ACTIVE");
        JsonNode enabled = client.post(INTEGRATOR, APPS + "/" + appId + "/enable", null).ok();
        assertThat(enabled.get("status").asText()).isEqualTo("ENABLED");
        assertThat(enabled.has("disabledBy")).isFalse();

        // 留痕：五种密钥操作各一条，操作人是登录的人，里面没有明文；应用的日志里也没有
        assertThat(auditActions()).containsExactly(AuditAction.KEY_CREATE, AuditAction.KEY_ROTATE,
                AuditAction.KEY_WHITELIST_CHANGE, AuditAction.KEY_DISABLE, AuditAction.KEY_ENABLE);
        assertThat(audit.of(AuditAction.KEY_CREATE).get(0).actor().userId()).isEqualTo(9_100_013L);
        assertThat(audit.of(AuditAction.KEY_ROTATE).get(0).actor().userId()).isEqualTo(9_100_011L);
        assertThat(audit.text()).doesNotContain(secret).doesNotContain(newSecret)
                .doesNotContain(secret.substring(8)).doesNotContain(newSecret.substring(8));
        assertThat(output.getAll()).doesNotContain(secret).doesNotContain(newSecret)
                .doesNotContain(secret.substring(8)).doesNotContain(newSecret.substring(8));
    }

    @Test
    void 正式环境和沙箱环境分开_同一个来源系统各建一个_互相看不到_密钥的开头不一样() {
        gengAdmitted();
        JsonNode prod = create("PROD", "SRC-HQ");
        JsonNode sandbox = create("SANDBOX", "SRC-HQ");

        assertThat(prod.get("secret").asText()).startsWith("sk_live_");
        assertThat(sandbox.get("secret").asText()).startsWith("sk_test_");
        assertThat(sandbox.get("app").get("appKey").asText()).matches("sbx[0-9a-f]{14}");

        JsonNode prodList = list(INTEGRATOR, "PROD");
        JsonNode sandboxList = list(INTEGRATOR, "SANDBOX");
        assertThat(texts(prodList.get("items"), "appId")).containsExactly(prod.get("app").get("appId").asText());
        assertThat(texts(sandboxList.get("items"), "appId"))
                .containsExactly(sandbox.get("app").get("appId").asText());
        assertThat(prodList.get("secretPrefix").asText()).isEqualTo("sk_live_");
        assertThat(sandboxList.get("secretPrefix").asText()).isEqualTo("sk_test_");
        assertThat(admin.queryForList("SELECT env FROM access_app_secret WHERE enterprise_id = ? ORDER BY env",
                String.class, GENG)).containsExactly("PROD", "SANDBOX");
    }

    // ---------------------------------------------------------------- 校验失败

    @Test
    void 创建时填得不对_各有各的错误码_什么都没写进去() {
        gengAdmitted();

        client.post(INTEGRATOR, APPS, createBody("PROD", "  ", "SRC-HQ")).denied(400, 3844);
        client.post(INTEGRATOR, APPS, createBody("PROD", "一二三四五六七八九十一二三四五六七八九十一", "SRC-HQ"))
                .denied(400, 3844);
        client.post(INTEGRATOR, APPS, createBody("PROD", "总部 ERP 上传", "src-hq")).denied(400, 3845);
        Map<String, Object> noSourceName = createBody("PROD", "总部 ERP 上传", "SRC-HQ");
        noSourceName.put("sourceSystemName", " ");
        client.post(INTEGRATOR, APPS, noSourceName).denied(400, 3845);
        Map<String, Object> threeYears = createBody("PROD", "总部 ERP 上传", "SRC-HQ");
        threeYears.put("validityYears", 3);
        client.post(INTEGRATOR, APPS, threeYears).denied(400, 3848);
        Map<String, Object> noName = createBody("PROD", "总部 ERP 上传", "SRC-HQ");
        noName.remove("name");
        client.post(INTEGRATOR, APPS, noName).denied(400, 2002);
        client.post(INTEGRATOR, APPS, createBody("TEST", "总部 ERP 上传", "SRC-HQ")).denied(400, 2003);
        client.post(INTEGRATOR, APPS, "{不是 JSON").denied(400, 2004);
        client.get(INTEGRATOR, APPS).denied(400, 2002);
        client.get(INTEGRATOR, APPS + "?env=TEST").denied(400, 2003);

        assertThat(count("access_app", GENG)).isZero();
        assertThat(count("access_app_secret", GENG)).isZero();
        assertThat(count("enterprise_onboarding_step", GENG)).isZero();
    }

    @Test
    void 准入没有通过_正式环境和沙箱环境都不能创建应用() {
        client.post(INTEGRATOR, APPS, createBody("PROD", "总部 ERP 上传", "SRC-HQ")).denied(409, 3843);
        client.post(INTEGRATOR, APPS, createBody("SANDBOX", "总部 ERP 联调", "SRC-HQ")).denied(409, 3843);

        assertThat(count("access_app", GENG)).isZero();
        assertThat(count("access_app_secret", GENG)).isZero();
        assertThat(audit.of(AuditAction.KEY_CREATE)).isEmpty();
    }

    @Test
    void 同一个环境里一个来源系统只能有一个应用() {
        gengAdmitted();
        create("PROD", "SRC-HQ");

        client.post(ADMIN, APPS, createBody("PROD", "总部再建一个", "SRC-HQ")).denied(409, 3846);
        assertThat(count("access_app", GENG)).isEqualTo(1);
    }

    @Test
    void 操作应用时填得不对或者状态不对() {
        gengAdmitted();
        String appId = create("PROD", "SRC-HQ").get("app").get("appId").asText();
        String app = APPS + "/" + appId;

        // 标识的格式不对、没有这个应用
        client.post(INTEGRATOR, APPS + "/abc/rotate", body()).denied(400, 2003);
        client.post(INTEGRATOR, APPS + "/0/disable", null).denied(400, 2003);
        client.post(INTEGRATOR, APPS + "/9615999999/rotate", body()).denied(404, 3840);
        client.put(INTEGRATOR, APPS + "/9615999999/whitelist", body("enabled", false, "entries", List.of()))
                .denied(404, 3840);
        client.post(INTEGRATOR, APPS + "/9615999999/disable", null).denied(404, 3840);
        client.post(INTEGRATOR, APPS + "/9615999999/enable", null).denied(404, 3840);

        // 并行期的天数超出范围
        client.post(INTEGRATOR, app + "/rotate", body("parallelDays", 0)).denied(400, 3849);
        client.post(INTEGRATOR, app + "/rotate", body("parallelDays", 15)).denied(400, 3849);

        // 白名单
        client.put(INTEGRATOR, app + "/whitelist", body("enabled", true, "entries", List.of("58.210.36")))
                .denied(400, 3850);
        client.put(INTEGRATOR, app + "/whitelist", body("enabled", true, "entries", List.of("10.8.3.7/16")))
                .denied(400, 3850);
        client.put(INTEGRATOR, app + "/whitelist", body("enabled", true, "entries", List.of())).denied(400, 3852);
        List<String> tooMany = new ArrayList<>();
        for (int i = 1; i <= 21; i++) {
            tooMany.add("10.0.0." + i);
        }
        client.put(INTEGRATOR, app + "/whitelist", body("enabled", true, "entries", tooMany)).denied(400, 3851);
        client.put(INTEGRATOR, app + "/whitelist", body("enabled", true)).denied(400, 2002);

        // 状态不对：没停用的不能启用；轮换中的不能再轮换；停用的不能再停用、不能轮换
        client.post(INTEGRATOR, app + "/enable", null).denied(409, 3841);
        client.post(INTEGRATOR, app + "/rotate", body("parallelDays", 3)).ok();
        client.post(INTEGRATOR, app + "/rotate", body()).denied(409, 3841);
        client.post(INTEGRATOR, app + "/disable", null).ok();
        client.post(INTEGRATOR, app + "/disable", null).denied(409, 3841);
        client.post(INTEGRATOR, app + "/rotate", body()).denied(409, 3841);

        assertThat(admin.queryForObject("SELECT ip_whitelist_enabled FROM access_app WHERE app_id = ?", Integer.class,
                Long.valueOf(appId))).isZero();
    }

    // ---------------------------------------------------------------- 没登录、换角色、换企业

    @Test
    void 没有登录_七个接口都进不来() {
        client.get(null, APPS + "?env=PROD").denied(401, 1101);
        client.post(null, APPS, createBody("PROD", "总部 ERP 上传", "SRC-HQ")).denied(401, 1101);
        client.post(null, APPS + "/1/rotate", body()).denied(401, 1101);
        client.put(null, APPS + "/1/whitelist", body("enabled", false, "entries", List.of())).denied(401, 1101);
        client.post(null, APPS + "/1/disable", null).denied(401, 1101);
        client.post(null, APPS + "/1/enable", null).denied(401, 1101);
        client.get(null, LOGS + "?env=PROD").denied(401, 1101);
    }

    @Test
    void 数据管理员只能看_不能创建和操作() {
        gengAdmitted();
        String appId = create("PROD", "SRC-HQ").get("app").get("appId").asText();
        audit.clear();

        assertThat(list(DATA, "PROD").get("items")).hasSize(1);
        client.get(DATA, LOGS + "?env=PROD").ok();
        client.post(DATA, APPS, createBody("PROD", "无锡分公司上传", "SRC-WX")).denied(403, 1102);
        client.post(DATA, APPS + "/" + appId + "/rotate", body()).denied(403, 1102);
        client.put(DATA, APPS + "/" + appId + "/whitelist", body("enabled", false, "entries", List.of()))
                .denied(403, 1102);
        client.post(DATA, APPS + "/" + appId + "/disable", null).denied(403, 1102);
        client.post(DATA, APPS + "/" + appId + "/enable", null).denied(403, 1102);

        assertThat(count("access_app", GENG)).isEqualTo(1);
        assertThat(admin.queryForObject("SELECT status FROM access_app WHERE app_id = ?", String.class,
                Long.valueOf(appId))).isEqualTo("ENABLED");
        assertThat(auditActions()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {READONLY, "up_admin", "op_operator", "no_identity"})
    void 只读成员_上游的人_平台的人_没有身份的人_连看都不行(String account) {
        client.get(account, APPS + "?env=PROD").denied(403, 1102);
        client.get(account, LOGS + "?env=PROD").denied(403, 1102);
        client.post(account, APPS, createBody("PROD", "总部 ERP 上传", "SRC-HQ")).denied(403, 1102);
        client.post(account, APPS + "/1/disable", null).denied(403, 1102);
    }

    @Test
    void 别的企业的人_看不到也动不了这家企业的应用和日志() {
        gengAdmitted();
        admitted(XIN, XIN_APPLICATION, "虚构辛实业有限公司");
        String appId = create("PROD", "SRC-HQ").get("app").get("appId").asText();
        writeLogs(GENG, AccessEnv.PROD, Long.parseLong(appId), "SRC-HQ", 3, 0);

        assertThat(list(OTHER_ENTERPRISE, "PROD").get("items")).isEmpty();
        assertThat(client.get(OTHER_ENTERPRISE, LOGS + "?env=PROD").ok().get("items")).isEmpty();
        client.post(OTHER_ENTERPRISE, APPS + "/" + appId + "/rotate", body()).denied(404, 3840);
        client.put(OTHER_ENTERPRISE, APPS + "/" + appId + "/whitelist",
                body("enabled", true, "entries", List.of("10.0.0.1"))).denied(404, 3840);
        client.post(OTHER_ENTERPRISE, APPS + "/" + appId + "/disable", null).denied(404, 3840);
        client.post(OTHER_ENTERPRISE, APPS + "/" + appId + "/enable", null).denied(404, 3840);

        // 别的企业用同一个来源系统编码建自己的应用，不受这家的影响
        JsonNode own = client.post(OTHER_ENTERPRISE, APPS, createBody("PROD", "辛实业上传", "SRC-HQ")).ok();
        assertThat(texts(list(OTHER_ENTERPRISE, "PROD").get("items"), "appId"))
                .containsExactly(own.get("app").get("appId").asText());
        assertThat(texts(list(ADMIN, "PROD").get("items"), "appId")).containsExactly(appId);
        assertThat(admin.queryForObject("SELECT status FROM access_app WHERE app_id = ?", String.class,
                Long.valueOf(appId))).isEqualTo("ENABLED");
    }

    // ---------------------------------------------------------------- 限流配额

    /**
     * 配额表里这两家种子企业的行：先记下来，测完原样放回去（现在共用环境里没有它们的行，记下来是防着以后有）。
     * 运营调配额的接口在业务后台，这里用管理员照它落库的样子直接写：没单独定的那一项是 NULL。
     */
    @Test
    void 列表上的限流配额是这家企业现在生效的值_运营调过的用调过的_没调过的跟随平台默认值() {
        String mine = " FROM enterprise_ingest_quota WHERE enterprise_id IN (?, ?)";
        List<Map<String, Object>> before = admin.queryForList("SELECT enterprise_id, rate_per_minute, "
                + "batch_max_rows, quota_version, created_at, updated_at" + mine, GENG, XIN);
        IngestQuotaDefaults defaults = IngestQuotaDefaults.from(params.snapshot());
        try {
            admin.update("DELETE" + mine, GENG, XIN);
            JsonNode untouched = list(ADMIN, "PROD").get("quota");
            assertThat(fieldNames(untouched)).containsExactly("ratePerMinute", "batchMaxRows");
            assertThat(untouched.get("ratePerMinute").asInt()).isEqualTo(defaults.ratePerMinute());
            assertThat(untouched.get("batchMaxRows").asInt()).isEqualTo(defaults.batchMaxRows());

            // 运营只调了每分钟调用上限：这一项用调过的值，单批行数还跟随平台默认值
            admin.update("INSERT INTO enterprise_ingest_quota (enterprise_id, rate_per_minute, batch_max_rows, "
                    + "quota_version, created_at, updated_at) VALUES (?, 3000, NULL, 1, NOW(3), NOW(3))", GENG);
            JsonNode rateOnly = list(ADMIN, "PROD").get("quota");
            assertThat(rateOnly.get("ratePerMinute").asInt()).isEqualTo(3000);
            assertThat(rateOnly.get("batchMaxRows").asInt()).isEqualTo(defaults.batchMaxRows());

            // 两项都调了，再读就是新值；配额按企业定，两个环境、能看这一页的三个角色看到的一样
            admin.update("UPDATE enterprise_ingest_quota SET rate_per_minute = 600, batch_max_rows = 500, "
                    + "quota_version = 2, updated_at = NOW(3) WHERE enterprise_id = ?", GENG);
            for (String account : List.of(ADMIN, DATA, INTEGRATOR)) {
                for (String env : List.of("PROD", "SANDBOX")) {
                    JsonNode both = list(account, env).get("quota");
                    assertThat(both.get("ratePerMinute").asInt()).as("%s %s", account, env).isEqualTo(600);
                    assertThat(both.get("batchMaxRows").asInt()).as("%s %s", account, env).isEqualTo(500);
                }
            }

            // 别的企业看到的还是它自己的（没调过，跟随默认值）；请求里带企业标识也没用，企业只取登录态
            JsonNode other = client.get(OTHER_ENTERPRISE, APPS + "?env=PROD&enterpriseId=" + GENG).ok().get("quota");
            assertThat(other.get("ratePerMinute").asInt()).isEqualTo(defaults.ratePerMinute());
            assertThat(other.get("batchMaxRows").asInt()).isEqualTo(defaults.batchMaxRows());

            // 运营把两项都改回跟随默认值（行还在，两项都是 NULL）
            admin.update("UPDATE enterprise_ingest_quota SET rate_per_minute = NULL, batch_max_rows = NULL, "
                    + "quota_version = 3, updated_at = NOW(3) WHERE enterprise_id = ?", GENG);
            JsonNode followed = list(ADMIN, "PROD").get("quota");
            assertThat(followed.get("ratePerMinute").asInt()).isEqualTo(defaults.ratePerMinute());
            assertThat(followed.get("batchMaxRows").asInt()).isEqualTo(defaults.batchMaxRows());
        } finally {
            admin.update("DELETE" + mine, GENG, XIN);
            for (Map<String, Object> row : before) {
                admin.update("INSERT INTO enterprise_ingest_quota (enterprise_id, rate_per_minute, batch_max_rows, "
                        + "quota_version, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)", row.get("enterprise_id"),
                        row.get("rate_per_minute"), row.get("batch_max_rows"), row.get("quota_version"),
                        row.get("created_at"), row.get("updated_at"));
            }
        }
    }

    @Test
    void 配额的适配器接的是企业模块的读取入口_不是模块里只给默认值的那一个() {
        IngestQuota effective = context.getBean(IngestQuotaReader.class).quotaOf(GENG);
        AccessQuota shown = context.getBean(AccessQuotaLookup.class).quotaOf(GENG);

        assertThat(context.getBeansOfType(AccessQuotaLookup.class)).containsOnlyKeys("accessQuotaLookup");
        assertThat(shown).isEqualTo(new AccessQuota(effective.ratePerMinute(), effective.batchMaxRows()));
    }

    // ---------------------------------------------------------------- 调用日志

    @Test
    void 调用日志_按环境分开_能按来源系统和成败筛选_能翻页_列表里带出最近调用时间() {
        gengAdmitted();
        long hq = create("PROD", "SRC-HQ").get("app").get("appId").asLong();
        long wx = client.post(INTEGRATOR, APPS, body("env", "PROD", "name", "无锡分公司上传", "sourceSystem",
                "SRC-WX", "sourceSystemName", "无锡分公司进销存", "validityYears", 2)).ok().get("app").get("appId")
                .asLong();
        long sandbox = create("SANDBOX", "SRC-HQ").get("app").get("appId").asLong();
        writeLogs(GENG, AccessEnv.PROD, hq, "SRC-HQ", 25, 5);
        writeLogs(GENG, AccessEnv.SANDBOX, sandbox, "SRC-HQ", 4, 2);

        // 正式环境 25 条，每页 10 条翻到头，新的在前，不重不漏
        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = client.get(DATA, LOGS + "?env=PROD&pageSize=10"
                    + (cursor == null ? "" : "&cursor=" + cursor)).ok();
            seen.addAll(texts(page.get("items"), "calledAt"));
            cursor = page.has("nextCursor") ? page.get("nextCursor").asText() : null;
            pages++;
        } while (cursor != null);
        assertThat(pages).isEqualTo(3);
        assertThat(seen).hasSize(25).doesNotHaveDuplicates().isSortedAccordingTo((a, b) -> b.compareTo(a));

        JsonNode first = client.get(INTEGRATOR, LOGS + "?env=PROD&pageSize=1").ok().get("items").get(0);
        assertThat(fieldNames(first)).containsExactly("callId", "calledAt", "sourceSystem", "api", "batchNo",
                "rowCount", "httpStatus", "resultCode", "resultMessage", "success", "hintCodes", "durationMs",
                "requestId");
        assertThat(first.get("success").asBoolean()).isFalse();
        assertThat(first.get("resultCode").asInt()).isEqualTo(1002);
        assertThat(first.get("httpStatus").asInt()).isEqualTo(401);
        assertThat(first.get("calledAt").asText()).endsWith("+08:00");

        // 筛选
        assertThat(client.get(DATA, LOGS + "?env=PROD&success=false&pageSize=100").ok().get("items")).hasSize(5);
        assertThat(client.get(DATA, LOGS + "?env=PROD&success=true&pageSize=100").ok().get("items")).hasSize(20);
        assertThat(client.get(DATA, LOGS + "?env=PROD&sourceSystem=SRC-WX").ok().get("items")).isEmpty();
        assertThat(client.get(DATA, LOGS + "?env=PROD&sourceSystem=SRC-NONE").ok().get("items")).isEmpty();
        assertThat(client.get(DATA, LOGS + "?env=PROD&sourceSystem=SRC-HQ&success=false").ok().get("items"))
                .hasSize(5);

        // 沙箱环境只有沙箱的 4 条
        JsonNode sandboxLogs = client.get(DATA, LOGS + "?env=SANDBOX").ok();
        assertThat(sandboxLogs.get("items")).hasSize(4);
        assertThat(texts(sandboxLogs.get("items"), "requestId")).allMatch(id -> id.startsWith("req-SANDBOX-"));
        assertThat(sandboxLogs.has("nextCursor")).isFalse();

        // 参数不对
        client.get(DATA, LOGS + "?env=PROD&pageSize=0").denied(400, 2003);
        client.get(DATA, LOGS + "?env=PROD&pageSize=101").denied(400, 2003);
        client.get(DATA, LOGS + "?env=PROD&cursor=xyz").denied(400, 2003);
        client.get(DATA, LOGS).denied(400, 2002);

        // 应用列表里带出最近一次调用的时间；没调用过的没有这个字段
        JsonNode items = list(DATA, "PROD").get("items");
        assertThat(texts(items, "sourceSystem")).containsExactly("SRC-HQ", "SRC-WX");
        assertThat(items.get(0).get("lastCalledAt").asText()).isEqualTo(seen.get(0));
        assertThat(items.get(1).has("lastCalledAt")).isFalse();
        assertThat(items.get(1).get("appId").asLong()).isEqualTo(wx);
        assertThat(items.get(1).get("secretExpiresOn").asText())
                .isEqualTo(LocalDate.now(AccessTime.ZONE).plusYears(2).toString());
    }
}
