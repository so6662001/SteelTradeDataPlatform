package com.sdp.app.biz.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.session.StubLoginClient.Reply;
import com.sdp.audit.AuditDigest;
import com.sdp.audit.AuditRow;
import com.sdp.audit.ChainStamp;
import com.sdp.audit.Stamped;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.auth.persistence.biz.JdbcActivePortalStore;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;

/**
 * 端到端：业务后台服务真的起起来（真实的启动类、真实的配置、它自己的数据库账号、真的审计库），
 * 替身登录 → 切换身份 → 用旧身份访问被拒绝，外加一次伪造的登录凭据，再到审计库的正式表 audit_log 里看留下了什么。
 *
 * <p>审计表只能追加，写了就删不掉。这个测试每跑一次留下 5 行（登录 1 行、切换身份 2 行、访问被拒绝 1 行、
 * 凭据验证不通过 1 行），认得出来：request_id 以 {@value #REQUEST_ID_MARK} 开头（正常的追踪号是随机的，不会都是这个开头）；
 * 前 4 行的 enterprise_id 是 {@value #DUAL_ENTERPRISE}、actor_name 是 dual_admin（替身的种子企业和种子账号，都是虚构的），
 * 最后 1 行的主体是“没有登录”，enterprise_id 是 0。
 * 别的要登录的测试用的是放在内存里的审计（InMemoryAuditConfig），不往正式表里写。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class SessionAuditEndToEndIT {

    static final String REQUEST_ID_MARK = "req-a05e2e";
    static final long DUAL_ENTERPRISE = 9_200_021L;
    private static final long DUAL_ADMIN = 9_100_021L;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    private static final String LOG_COLUMNS = "enterprise_id, audit_date, audit_id, op_id, occurred_at, outcome, "
            + "category, action, actor_type, actor_side, actor_user_id, actor_name, actor_roles, "
            + "target_enterprise_id, object_type, object_id, summary, reason, ref_no, before_value, after_value, "
            + "error_code, failure_reason, request_id, client_ip, app_name, "
            + "chain_id, chain_seq, prev_digest, row_digest, digest_version";

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.AUDIT_JDBC)
    private JdbcTemplate auditJdbc;

    /** 认得出来的追踪号：固定的开头，后面随机，格式仍然是应用认的那一种（req- 加 16 位十六进制）。 */
    private static String markedRequestId() {
        byte[] random = new byte[5];
        new SecureRandom().nextBytes(random);
        return REQUEST_ID_MARK + HexFormat.of().formatHex(random);
    }

    /**
     * 把双身份的种子账号放回下游（没有切换过时的样子）。直接改表，不走切换接口：走接口会再往审计表里写两行。
     * 用迁移账号，和别的测试里的做法一样。
     */
    private static void placeInDownstream() {
        SdpTestEnv env = SdpTestEnv.get();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ),
                env.tidbAdminAccount(), env.tidbPassword(env.tidbAdminAccount()));
        Properties properties = new Properties();
        properties.setProperty("connectTimeout", "5000");
        properties.setProperty("socketTimeout", "60000");
        dataSource.setConnectionProperties(properties);
        new JdbcTemplate(dataSource).update("INSERT INTO " + JdbcActivePortalStore.DEFAULT_TABLE
                + " (enterprise_id, user_id, side, updated_at) VALUES (?, ?, 'DOWNSTREAM', NOW(3))"
                + " ON DUPLICATE KEY UPDATE side = VALUES(side), updated_at = NOW(3)", DUAL_ENTERPRISE, DUAL_ADMIN);
    }

    /** 这一次请求留下的操作审计，按写入的先后。用业务后台服务自己的账号读（它对审计库有读权限）。 */
    private List<Stamped<AuditRow>> auditRowsOf(String requestId) {
        return auditRowsOf(DUAL_ENTERPRISE, requestId);
    }

    /** 主体是“没有登录”的行，企业记的是 0。 */
    private List<Stamped<AuditRow>> auditRowsOf(long enterpriseId, String requestId) {
        LocalDate today = LocalDate.now(ZONE);
        return auditJdbc.query("SELECT " + LOG_COLUMNS + " FROM audit_log"
                + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? AND request_id = ?"
                + " ORDER BY audit_date, audit_id LIMIT 20",
                (rs, n) -> new Stamped<>(new AuditRow(rs.getLong("enterprise_id"),
                        rs.getObject("audit_date", LocalDate.class), rs.getLong("audit_id"), rs.getLong("op_id"),
                        rs.getObject("occurred_at", LocalDateTime.class), rs.getString("outcome"),
                        rs.getString("category"), rs.getString("action"), rs.getString("actor_type"),
                        rs.getString("actor_side"), rs.getLong("actor_user_id"), rs.getString("actor_name"),
                        rs.getString("actor_roles"), rs.getLong("target_enterprise_id"),
                        rs.getString("object_type"), rs.getString("object_id"), rs.getString("summary"),
                        rs.getString("reason"), rs.getString("ref_no"), rs.getString("before_value"),
                        rs.getString("after_value"), integer(rs, "error_code"), rs.getString("failure_reason"),
                        rs.getString("request_id"), rs.getString("client_ip"), rs.getString("app_name")),
                        new ChainStamp(rs.getLong("chain_id"), rs.getLong("chain_seq"), rs.getString("prev_digest"),
                                rs.getString("row_digest"), rs.getInt("digest_version"))),
                enterpriseId, today.minusDays(1), today.plusDays(2), requestId);
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    /** 每一行都该有的：是谁、哪家企业、哪个应用、哪一次请求、什么时候。 */
    private static void assertCommon(AuditRow row, String requestId, String side, String roles) {
        assertThat(row.enterpriseId()).isEqualTo(DUAL_ENTERPRISE);
        assertThat(row.targetEnterpriseId()).as("没有另外指定，按主体自己的企业").isEqualTo(DUAL_ENTERPRISE);
        assertThat(row.category()).isEqualTo("LOGIN");
        assertThat(row.actorType()).isEqualTo("USER");
        assertThat(row.actorUserId()).isEqualTo(DUAL_ADMIN);
        assertThat(row.actorName()).as("操作人的账号").isEqualTo("dual_admin");
        assertThat(row.actorSide()).as("操作人当时所在的端").isEqualTo(side);
        assertThat(row.actorRoles()).as("那一端里生效的角色").isEqualTo(roles);
        assertThat(row.requestId()).isEqualTo(requestId);
        assertThat(row.appName()).isEqualTo("sdp-biz-api");
        assertThat(row.clientIp()).isEqualTo("127.0.0.1");
        assertThat(row.refNo()).isEmpty();
        assertThat(row.occurredAt()).isCloseTo(LocalDateTime.now(ZONE), within(2, ChronoUnit.MINUTES));
        assertThat(row.auditDate()).isEqualTo(row.occurredAt().toLocalDate());
    }

    @Test
    void 登录_切换身份_用旧身份访问被拒绝_伪造凭据_审计库里各有对应的行_字段齐全_没有登录凭据() {
        StubLoginClient client = new StubLoginClient(port);
        String loginRequest = markedRequestId();
        String switchRequest = markedRequestId();
        String deniedRequest = markedRequestId();
        String forgedRequest = markedRequestId();
        String forged = "v1.ZHVhbF9hZG1pbg.Zm9yZ2VkLWJ5LXNlc3Npb24tYXVkaXQtaXQ";
        placeInDownstream();
        String cookie;
        try {
            // 1. 替身登录
            HttpResponse<String> login = client.raw(
                    HttpRequest.newBuilder(URI.create(client.base() + "/stub/identity/login"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .header(REQUEST_ID_HEADER, loginRequest)
                            .POST(HttpRequest.BodyPublishers.ofString("account=dual_admin&redirect=%2F")), null);
            assertThat(login.statusCode()).isEqualTo(303);
            assertThat(login.headers().firstValue(REQUEST_ID_HEADER)).hasValue(loginRequest);
            String setCookie = login.headers().firstValue("Set-Cookie").orElseThrow();
            cookie = setCookie.substring(StubLoginClient.COOKIE_NAME.length() + 1, setCookie.indexOf(';'));

            // 2. 从下游切到上游
            Reply switched = client.postJson("/api/biz/session/switch-portal", cookie, "{\"portal\":\"upstream\"}",
                    Map.of(REQUEST_ID_HEADER, switchRequest));
            assertThat(switched.status()).isEqualTo(200);
            assertThat(switched.data().get("portal").asText()).isEqualTo("upstream");

            // 3. 同一个登录凭据去访问下游的接口：被拒绝
            Reply denied = client.get("/stub/identity/probe/downstream", cookie,
                    Map.of(REQUEST_ID_HEADER, deniedRequest));
            assertThat(denied.status()).isEqualTo(403);
            assertThat(denied.code()).isEqualTo(1102);

            // 4. 一个伪造的登录凭据
            Reply rejected = client.get("/api/biz/session", forged, Map.of(REQUEST_ID_HEADER, forgedRequest));
            assertThat(rejected.status()).isEqualTo(401);
            assertThat(rejected.code()).isEqualTo(1101);
        } finally {
            placeInDownstream();
        }

        // ---- 登录：一行成功
        List<Stamped<AuditRow>> loginRows = auditRowsOf(loginRequest);
        assertThat(loginRows).hasSize(1);
        AuditRow login = loginRows.get(0).row();
        assertCommon(login, loginRequest, "DOWNSTREAM", "DN_ADMIN");
        assertThat(login.action()).isEqualTo("LOGIN");
        assertThat(login.outcome()).isEqualTo("SUCCESS");
        assertThat(login.objectType()).isEqualTo("ACCOUNT");
        assertThat(login.objectId()).isEqualTo("dual_admin");
        assertThat(login.summary()).isEqualTo("登录");
        assertThat(login.reason()).isEqualTo("本地替身的登录页");
        assertThat(login.beforeValue()).isNull();
        assertThat(login.afterValue()).isNull();
        assertThat(login.errorCode()).isNull();
        assertThat(login.failureReason()).isNull();

        // ---- 切换身份：开始、成功两行，同一次操作
        List<Stamped<AuditRow>> switchRows = auditRowsOf(switchRequest);
        assertThat(switchRows).extracting(s -> s.row().outcome()).containsExactly("STARTED", "SUCCESS");
        AuditRow started = switchRows.get(0).row();
        AuditRow success = switchRows.get(1).row();
        for (AuditRow row : List.of(started, success)) {
            assertCommon(row, switchRequest, "DOWNSTREAM", "DN_ADMIN");
            assertThat(row.action()).isEqualTo("PORTAL_SWITCH");
            assertThat(row.objectType()).isEqualTo("PORTAL");
            assertThat(row.objectId()).isEqualTo("UPSTREAM");
            assertThat(row.summary()).isEqualTo("切换身份");
            assertThat(row.errorCode()).isNull();
            assertThat(row.failureReason()).isNull();
        }
        assertThat(success.opId()).as("两行是同一次操作").isEqualTo(started.opId()).isEqualTo(started.auditId());
        assertThat(success.beforeValue()).isEqualTo("{\"所在的端\":\"DOWNSTREAM\",\"生效的角色\":\"DN_ADMIN\"}");
        assertThat(success.afterValue()).isEqualTo("{\"所在的端\":\"UPSTREAM\",\"生效的角色\":\"UP_ADMIN\"}");
        assertThat(switchRows.get(1).stamp().chainId()).isEqualTo(switchRows.get(0).stamp().chainId());
        assertThat(switchRows.get(1).stamp().chainSeq()).isGreaterThan(switchRows.get(0).stamp().chainSeq());

        // ---- 用旧身份访问：一行失败，主体已经是切换以后的样子
        List<Stamped<AuditRow>> deniedRows = auditRowsOf(deniedRequest);
        assertThat(deniedRows).hasSize(1);
        AuditRow denied = deniedRows.get(0).row();
        assertCommon(denied, deniedRequest, "UPSTREAM", "UP_ADMIN");
        assertThat(denied.action()).isEqualTo("ACCESS_DENIED");
        assertThat(denied.outcome()).isEqualTo("FAILURE");
        assertThat(denied.errorCode()).isEqualTo(1102);
        assertThat(denied.failureReason()).isEqualTo("没有权限执行这个操作");
        assertThat(denied.objectType()).isEqualTo("API");
        assertThat(denied.objectId()).isEqualTo("GET /stub/identity/probe/downstream");
        assertThat(denied.summary()).isEqualTo("访问被拒绝");
        assertThat(denied.reason()).isEqualTo("需要 DN_API_DOCS:READ");
        assertThat(denied.beforeValue()).isNull();
        assertThat(denied.afterValue()).isNull();

        // ---- 伪造的登录凭据：一行失败，主体是“没有登录”，企业记 0
        List<Stamped<AuditRow>> forgedRows = auditRowsOf(0L, forgedRequest);
        assertThat(forgedRows).hasSize(1);
        AuditRow credential = forgedRows.get(0).row();
        assertThat(credential.category()).isEqualTo("LOGIN");
        assertThat(credential.action()).isEqualTo("CREDENTIAL_REJECTED");
        assertThat(credential.outcome()).isEqualTo("FAILURE");
        assertThat(credential.errorCode()).isEqualTo(1101);
        assertThat(credential.actorType()).isEqualTo("ANONYMOUS");
        assertThat(credential.actorSide()).as("不知道是谁的事，业务后台里按平台运营后台记").isEqualTo("PLATFORM");
        assertThat(credential.actorUserId()).isZero();
        assertThat(credential.actorName()).isEmpty();
        assertThat(credential.actorRoles()).isEmpty();
        assertThat(credential.enterpriseId()).isZero();
        assertThat(credential.targetEnterpriseId()).isZero();
        assertThat(credential.objectType()).isEmpty();
        assertThat(credential.objectId()).isEmpty();
        assertThat(credential.summary()).isEqualTo("登录凭据验证不通过");
        assertThat(credential.reason()).as("只有原因的类别").matches("[A-Z][A-Z0-9_]*");
        assertThat(credential.requestId()).isEqualTo(forgedRequest);
        assertThat(credential.appName()).isEqualTo("sdp-biz-api");

        // ---- 每一行的摘要都对得上；哪一行里都没有登录凭据
        List<Stamped<AuditRow>> all = List.of(loginRows.get(0), switchRows.get(0), switchRows.get(1),
                deniedRows.get(0), forgedRows.get(0));
        assertThat(all).allMatch(AuditDigest::matchesLog);
        String signature = cookie.substring(cookie.lastIndexOf('.') + 1);
        assertThat(all).extracting(s -> textOf(s.row()))
                .noneMatch(text -> text.contains(cookie) || text.contains(signature) || text.contains(forged)
                        || text.contains("Zm9yZ2VkLWJ5") || text.contains(StubLoginClient.COOKIE_NAME));
    }

    /** 一行里所有的文字列。AuditRow 打印出来不带内容，所以这里自己拼。 */
    private static String textOf(AuditRow row) {
        return String.join("|", List.of(row.actorName(), row.actorRoles(), row.objectType(), row.objectId(),
                row.summary(), String.valueOf(row.reason()), String.valueOf(row.refNo()),
                String.valueOf(row.beforeValue()), String.valueOf(row.afterValue()),
                String.valueOf(row.failureReason()), row.requestId(), row.clientIp(), row.appName()));
    }
}
