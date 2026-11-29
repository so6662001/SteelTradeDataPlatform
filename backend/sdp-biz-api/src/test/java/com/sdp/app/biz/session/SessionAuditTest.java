package com.sdp.app.biz.session;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.session.StubLoginClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditSide;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * 真的应用上（真的启动类、替身登录页、真的会话接口），登录、退出、切换身份、被拒绝各留下什么审计，
 * 以及留痕写不进去时每一处怎么办。审计是放在内存里的替身，可以让它“写不进去”；
 * 写进真的审计库在 {@link SessionAuditEndToEndIT} 里看。
 *
 * <p>被拒绝类的事件一分钟里同样的只记一行。这里给应用一个可以往前拨的时钟，每个测试开始前拨过两分钟，
 * 前一个测试触发过的拒绝不会让后一个测试看不到自己的那一行。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, SessionAuditTest.ClockConfig.class})
class SessionAuditTest {

    /** 比系统时钟快一段的时钟，快多少可以加。 */
    static final class AheadClock extends Clock {

        private final AtomicLong aheadMillis = new AtomicLong();

        void advance(Duration duration) {
            aheadMillis.addAndGet(duration.toMillis());
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.now().plusMillis(aheadMillis.get());
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfig {

        @Bean
        AheadClock aheadClock() {
            return new AheadClock();
        }
    }

    private static final String SESSION = "/api/biz/session";
    private static final String SWITCH = "/api/biz/session/switch-portal";
    private static final Map<String, String> CROSS_SITE = Map.of("Origin", "https://evil.example");

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private AheadClock clock;

    private StubLoginClient client;

    @BeforeEach
    void setUp() {
        client = new StubLoginClient(port);
        clock.advance(Duration.ofMinutes(2));
    }

    @AfterEach
    void restore() {
        audit.failWrites(false);
    }

    private Reply switchTo(String cookie, String portal) {
        return client.postJson(SWITCH, cookie, "{\"portal\":\"" + portal + "\"}");
    }

    private HttpResponse<String> postForm(String path, String form, String cookie) {
        return client.raw(HttpRequest.newBuilder(URI.create(client.base() + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)), cookie);
    }

    private String portalOf(String cookie) {
        return client.get(SESSION, cookie).data().get("portal").asText();
    }

    private static void assertCode(Reply reply, int httpStatus, int code) {
        assertThat(reply.status()).isEqualTo(httpStatus);
        assertThat(reply.code()).isEqualTo(code);
        assertThat(reply.body().get("data").isNull()).isTrue();
    }

    // ---------------------------------------------------------------- 留下什么

    @Test
    void 登录和退出各留一行_操作人的账号_端_角色都对() {
        String cookie = client.login("op_finance");
        audit.clear();

        client.login("up_channel");
        assertThat(postForm("/stub/identity/logout", "", cookie).statusCode()).isEqualTo(303);

        assertThat(audit.rows()).hasSize(2);
        Row login = audit.rows().get(0);
        assertThat(login.event().action()).isEqualTo(AuditAction.LOGIN);
        assertThat(login.outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(login.actor().type()).isEqualTo(AuditActorType.USER);
        assertThat(login.actor().name()).isEqualTo("up_channel");
        assertThat(login.actor().side()).isEqualTo(AuditSide.UPSTREAM);
        assertThat(login.actor().roles()).containsExactly("UP_CHANNEL");
        assertThat(login.actor().enterpriseId()).isEqualTo(9_200_001L);
        assertThat(login.event().objectId()).isEqualTo("up_channel");
        assertThat(login.event().reason()).isEqualTo("本地替身的登录页");

        Row logout = audit.rows().get(1);
        assertThat(logout.event().action()).isEqualTo(AuditAction.LOGOUT);
        assertThat(logout.outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(logout.actor().name()).isEqualTo("op_finance");
        assertThat(logout.actor().side()).isEqualTo(AuditSide.PLATFORM);
        assertThat(logout.actor().roles()).containsExactly("OP_FINANCE");
        assertThat(logout.actor().enterpriseId()).as("平台运营人员不属于任何企业").isNull();
        assertThat(audit.text()).doesNotContain(cookie).doesNotContain(StubLoginClient.COOKIE_NAME);
    }

    @Test
    void 不是种子账号的登录_一行失败_主体是没有登录_不记对方填的账号() {
        audit.clear();

        assertThat(postForm("/stub/identity/login", "account=root-typed-by-someone", null).statusCode())
                .isEqualTo(400);

        assertThat(audit.rows()).hasSize(1);
        Row row = audit.rows().get(0);
        assertThat(row.event().action()).isEqualTo(AuditAction.LOGIN);
        assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(row.errorCode()).isEqualTo(1101);
        assertThat(row.actor().type()).isEqualTo(AuditActorType.ANONYMOUS);
        assertThat(row.actor().side()).isEqualTo(AuditSide.PLATFORM);
        assertThat(audit.text()).doesNotContain("root-typed-by-someone");
    }

    @Test
    void 切换身份_开始和成功两行_主体是切换之前的样子_前后值是两头的端和角色() {
        String cookie = client.login("dual_admin");
        switchTo(cookie, "downstream");
        audit.clear();
        try {
            assertThat(switchTo(cookie, "upstream").status()).isEqualTo(200);

            assertThat(audit.rows()).extracting(Row::outcome)
                    .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
            Row started = audit.rows().get(0);
            assertThat(audit.rows().get(1).opId()).isEqualTo(started.opId());
            assertThat(started.event().action()).isEqualTo(AuditAction.PORTAL_SWITCH);
            assertThat(started.actor().name()).isEqualTo("dual_admin");
            assertThat(started.actor().side()).isEqualTo(AuditSide.DOWNSTREAM);
            assertThat(started.actor().roles()).containsExactly("DN_ADMIN");
            assertThat(started.actor().userId()).isEqualTo(9_100_021L);
            assertThat(started.actor().enterpriseId()).isEqualTo(9_200_021L);
            assertThat(started.event().objectType()).isEqualTo("PORTAL");
            assertThat(started.event().objectId()).isEqualTo("UPSTREAM");
            assertThat(started.event().before().toJson())
                    .isEqualTo("{\"所在的端\":\"DOWNSTREAM\",\"生效的角色\":\"DN_ADMIN\"}");
            assertThat(started.event().after().toJson())
                    .isEqualTo("{\"所在的端\":\"UPSTREAM\",\"生效的角色\":\"UP_ADMIN\"}");
        } finally {
            switchTo(cookie, "downstream");
        }
    }

    @Test
    void 切到没有的身份_只留一行切换被拒绝_不再多一行访问被拒绝() {
        String cookie = client.login("dn_integrator");
        audit.clear();

        assertCode(switchTo(cookie, "admin"), 403, 1102);

        assertThat(audit.rows()).hasSize(1);
        Row row = audit.rows().get(0);
        assertThat(row.event().action()).isEqualTo(AuditAction.PORTAL_SWITCH);
        assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(row.errorCode()).isEqualTo(1102);
        assertThat(row.event().objectId()).isEqualTo("PLATFORM");
        assertThat(row.actor().name()).isEqualTo("dn_integrator");
        assertThat(audit.of(AuditAction.ACCESS_DENIED)).isEmpty();
    }

    @Test
    void 访问被拒绝_一行失败_记接口和需要的权限() {
        String cookie = client.login("dn_data");
        audit.clear();

        assertCode(client.get("/stub/identity/probe/admin", cookie), 403, 1102);

        assertThat(audit.rows()).hasSize(1);
        Row row = audit.rows().get(0);
        assertThat(row.event().action()).isEqualTo(AuditAction.ACCESS_DENIED);
        assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(row.errorCode()).isEqualTo(1102);
        assertThat(row.actor().name()).isEqualTo("dn_data");
        assertThat(row.actor().side()).isEqualTo(AuditSide.DOWNSTREAM);
        assertThat(row.actor().roles()).containsExactly("DN_DATA");
        assertThat(row.event().objectType()).isEqualTo("API");
        assertThat(row.event().objectId()).isEqualTo("GET /stub/identity/probe/admin");
        assertThat(row.event().reason()).isEqualTo("需要 OP_WORKBENCH:READ");
    }

    // ---------------------------------------------------------------- 留痕写不进去

    @Test
    void 留痕写不进去_切换身份报5401_没有切过去() {
        String cookie = client.login("dual_admin");
        switchTo(cookie, "downstream");
        audit.failWrites(true);

        Reply reply = switchTo(cookie, "upstream");

        assertCode(reply, 503, 5401);
        audit.failWrites(false);
        assertThat(portalOf(cookie)).as("原来在哪还在哪").isEqualTo("downstream");
        assertThat(client.get("/stub/identity/probe/downstream", cookie).status()).isEqualTo(200);
    }

    @Test
    void 留痕写不进去_登录不了_不发登录凭据() {
        audit.failWrites(true);

        HttpResponse<String> response = postForm("/stub/identity/login", "account=op_quality&redirect=%2F", null);

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Set-Cookie")).as("没有留痕就不发登录凭据").isEmpty();
        assertThat(response.body()).contains("\"code\":5401");
    }

    @Test
    void 留痕写不进去_退出时登录凭据照样清掉_页面上说明这次退出没有留痕() {
        String cookie = client.login("op_master");
        audit.failWrites(true);

        HttpResponse<String> response = postForm("/stub/identity/logout", "", cookie);

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Set-Cookie").orElseThrow())
                .startsWith(StubLoginClient.COOKIE_NAME + "=;").contains("Max-Age=0");
        assertThat(response.body()).contains("已经退出登录").contains("没有留痕");
        assertThat(response.headers().firstValue("X-Frame-Options")).hasValue("DENY");
    }

    @Test
    void 留痕写不进去_该拒绝的照样拒绝_错误码不变_没有一个被放行() {
        String readonly = client.login("up_readonly");
        String forged = readonly.substring(0, readonly.length() - 3);
        audit.clear();
        audit.failWrites(true);

        assertCode(client.get("/stub/identity/probe/downstream", readonly), 403, 1102);
        assertCode(switchTo(readonly, "downstream"), 403, 1102);
        assertCode(client.get(SESSION, forged), 401, 1101);
        assertCode(client.postJson(SWITCH, readonly, "{\"portal\":\"upstream\"}", CROSS_SITE), 403, 1301);
        assertThat(postForm("/stub/identity/login", "account=nobody-like-this", null).statusCode()).isEqualTo(400);

        assertThat(audit.rows()).isEmpty();
        assertThat(audit.attempts()).as("每一件都试着写过").isEqualTo(5);
    }

    @Test
    void 没有登录的人反复发伪造的凭据和跨站请求_审计里各只有一行() {
        audit.clear();
        for (int i = 0; i < 20; i++) {
            assertCode(client.get(SESSION + "?n=" + i, "forged-" + i), 401, 1101);
            assertCode(client.postJson(SWITCH, null, "{\"portal\":\"upstream\"}", CROSS_SITE), 403, 1301);
        }

        List<Row> credential = audit.of(AuditAction.CREDENTIAL_REJECTED);
        assertThat(credential).as("同一种原因的凭据拒绝，一分钟里一行").hasSize(1);
        assertThat(credential.get(0).actor().type()).isEqualTo(AuditActorType.ANONYMOUS);
        assertThat(credential.get(0).actor().side()).isEqualTo(AuditSide.PLATFORM);
        assertThat(audit.of(AuditAction.CROSS_SITE_REJECTED)).hasSize(1);
        assertThat(audit.text()).doesNotContain("forged-");
    }
}
