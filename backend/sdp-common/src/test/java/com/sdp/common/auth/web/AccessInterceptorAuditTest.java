package com.sdp.common.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditSide;
import com.sdp.common.auth.AuthTestSupport.InMemoryActivePortalStore;
import com.sdp.common.auth.AuthTestSupport.MutableClock;
import com.sdp.common.auth.AuthTestSupport.RecordingListener;
import com.sdp.common.auth.RecordingAuditLogger;
import com.sdp.common.auth.RecordingAuditLogger.Row;
import com.sdp.common.auth.event.SecurityEventType;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 从请求进来到审计行：登录检查和权限检查里需要留痕的事，真的经过拦截器、事件、审计的监听者，落到审计里是什么样。
 * 审计用放在内存里的替身；写进真的审计库在 sdp-biz-api 的 SessionAuditEndToEndIT 里。
 *
 * <p>单独起一个带可拨时钟的应用：被拒绝类的事件一分钟里同一个键只记一行，每个测试开始前把时钟拨过去，互不影响。
 */
@SpringBootTest(classes = AuthTestApp.class, properties = "spring.application.name=sdp-biz-api")
@AutoConfigureMockMvc
@Import(AccessInterceptorAuditTest.ClockConfig.class)
class AccessInterceptorAuditTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfig {

        @Bean
        Clock testClock() {
            return new MutableClock();
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private InMemoryActivePortalStore store;

    @Autowired
    private RecordingListener events;

    @Autowired
    private RecordingAuditLogger audit;

    @Autowired
    private Clock clock;

    @BeforeEach
    void reset() {
        store.clear();
        events.clear();
        audit.clear();
        // 比限频的窗口（一分钟）和角色冲突的间隔（十分钟）都长
        ((MutableClock) clock).advance(Duration.ofMinutes(11));
    }

    private static MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header(AuthTestApp.TOKEN_HEADER, token);
    }

    private static MockHttpServletRequestBuilder crossSite(MockHttpServletRequestBuilder request) {
        return request.header("Host", "sdp.example.com").header("Origin", "https://evil.example");
    }

    private static ResultActions expectCode(ResultActions result, int httpStatus, int code) throws Exception {
        return result.andExpect(status().is(httpStatus)).andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    private Row only() {
        assertThat(audit.rows()).hasSize(1);
        return audit.rows().get(0);
    }

    // ---------------------------------------------------------------- 不留痕的

    @Test
    void 没带登录凭据的1101和正常的访问_不进审计() throws Exception {
        expectCode(mvc.perform(get("/api/biz/t/whoami")), 401, 1101);
        mvc.perform(as("dn-admin", get("/api/biz/t/whoami"))).andExpect(status().isOk());
        mvc.perform(as("dn-admin", get("/api/biz/t/dn-workbench"))).andExpect(status().isOk());
        mvc.perform(as("up-admin", get("/api/biz/t/no-such-address"))).andExpect(status().isNotFound());

        assertThat(audit.attempts()).isZero();
    }

    // ---------------------------------------------------------------- 访问被拒绝

    @Test
    void 入口处没有权限_审计里一行失败_操作人的账号_端_角色都对() throws Exception {
        expectCode(mvc.perform(as("dn-admin", get("/api/biz/t/up-dashboard"))), 403, 1102);

        Row row = only();
        assertThat(row.event().action()).isEqualTo(AuditAction.ACCESS_DENIED);
        assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(row.errorCode()).isEqualTo(1102);
        assertThat(row.actor().type()).isEqualTo(AuditActorType.USER);
        assertThat(row.actor().side()).isEqualTo(AuditSide.DOWNSTREAM);
        assertThat(row.actor().userId()).isEqualTo(21L);
        assertThat(row.actor().enterpriseId()).isEqualTo(300L);
        assertThat(row.actor().roles()).containsExactly("DN_ADMIN");
        assertThat(row.actor().name()).isEqualTo("acc21");
        assertThat(row.event().objectType()).isEqualTo("API");
        assertThat(row.event().objectId()).isEqualTo("GET /api/biz/t/up-dashboard");
        assertThat(row.event().reason()).isEqualTo("需要 UP_DASHBOARD:READ");
        assertThat(row.event().targetEnterpriseId()).isNull();
    }

    @Test
    void 业务代码里拒绝的_请求结束时补一行_记的是地址的模式不是地址里的企业标识() throws Exception {
        expectCode(mvc.perform(as("up-admin", get("/api/biz/t/enterprises/200/pool"))), 403, 1102);

        Row row = only();
        assertThat(row.event().action()).isEqualTo(AuditAction.ACCESS_DENIED);
        assertThat(row.actor().userId()).isEqualTo(11L);
        assertThat(row.actor().enterpriseId()).isEqualTo(100L);
        assertThat(row.event().objectId()).isEqualTo("GET /api/biz/t/enterprises/{enterpriseId}/pool");
        assertThat(row.event().reason()).isEqualTo("业务代码里拒绝");
        assertThat(row.text()).doesNotContain("200");
    }

    @Test
    void 反复撞同一个接口_一分钟里只记一行_过了一分钟再记一行并带上没逐条记的次数() throws Exception {
        for (int i = 0; i < 6; i++) {
            expectCode(mvc.perform(as("dn-admin", get("/api/biz/t/up-dashboard"))), 403, 1102);
        }
        assertThat(events.ofType(SecurityEventType.ACCESS_DENIED)).as("事件每次都发，应用日志里每次都有").hasSize(6);
        assertThat(audit.rows()).hasSize(1);

        ((MutableClock) clock).advance(Duration.ofSeconds(61));
        expectCode(mvc.perform(as("dn-admin", get("/api/biz/t/up-dashboard"))), 403, 1102);

        assertThat(audit.rows()).hasSize(2);
        assertThat(audit.rows().get(1).event().summary()).isEqualTo("访问被拒绝（上一条之后另有 5 次同样的拒绝没有逐条记）");
    }

    @Test
    void 账号在本板块没有任何身份_主体记成没有登录_带账号名和所属企业() throws Exception {
        expectCode(mvc.perform(as("nobody", get("/api/biz/t/whoami"))), 403, 1102);

        Row row = only();
        assertThat(row.event().action()).isEqualTo(AuditAction.ACCESS_DENIED);
        assertThat(row.actor().type()).isEqualTo(AuditActorType.ANONYMOUS);
        assertThat(row.actor().side()).as("业务后台里不知道在哪一端的，记平台运营后台").isEqualTo(AuditSide.PLATFORM);
        assertThat(row.actor().name()).isEqualTo("acc51");
        assertThat(row.event().targetEnterpriseId()).isEqualTo(500L);
        assertThat(row.event().reason()).isEqualTo("账号在本板块没有任何身份");
    }

    // ---------------------------------------------------------------- 切换身份

    @Test
    void 切换身份_开始和成功两行_带前后的端和角色_然后才切过去() throws Exception {
        mvc.perform(as("dual", post("/api/biz/t/switch/UPSTREAM")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value("UPSTREAM"));

        assertThat(audit.rows()).extracting(Row::outcome).containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        Row started = audit.rows().get(0);
        assertThat(audit.rows().get(1).opId()).isEqualTo(started.opId());
        assertThat(started.event().action()).isEqualTo(AuditAction.PORTAL_SWITCH);
        assertThat(started.actor().side()).as("主体是切换之前的样子").isEqualTo(AuditSide.DOWNSTREAM);
        assertThat(started.actor().roles()).containsExactly("DN_ADMIN");
        assertThat(started.actor().userId()).isEqualTo(31L);
        assertThat(started.actor().enterpriseId()).isEqualTo(400L);
        assertThat(started.event().objectId()).isEqualTo("UPSTREAM");
        assertThat(started.event().before().toJson()).isEqualTo("{\"所在的端\":\"DOWNSTREAM\",\"生效的角色\":\"DN_ADMIN\"}");
        assertThat(started.event().after().toJson()).isEqualTo("{\"所在的端\":\"UPSTREAM\",\"生效的角色\":\"UP_ADMIN\"}");
        assertThat(store.size()).isEqualTo(1);
        mvc.perform(as("dual", get("/api/biz/t/whoami"))).andExpect(jsonPath("$.data.side").value("UPSTREAM"));
    }

    @Test
    void 切换到当前所在的端_什么都不做_不留痕() throws Exception {
        mvc.perform(as("dual", post("/api/biz/t/switch/DOWNSTREAM")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value("DOWNSTREAM"));

        assertThat(audit.attempts()).isZero();
        assertThat(store.size()).isZero();
    }

    @Test
    void 切换身份时留痕写不进去_报5401_没有切过去() throws Exception {
        audit.failWrites(true);

        expectCode(mvc.perform(as("dual", post("/api/biz/t/switch/UPSTREAM"))), 503, 5401);

        assertThat(store.size()).as("“现在在哪一端”没有动").isZero();
        assertThat(events.ofType(SecurityEventType.PORTAL_SWITCHED)).as("写日志的监听者排在后面，也没有收到").isEmpty();
        audit.failWrites(false);
        mvc.perform(as("dual", get("/api/biz/t/whoami"))).andExpect(jsonPath("$.data.side").value("DOWNSTREAM"));
    }

    @Test
    void 切换到没有的身份_只留一条_请求结束时不再补一条访问被拒绝() throws Exception {
        expectCode(mvc.perform(as("dn-admin", post("/api/biz/t/switch/UPSTREAM"))), 403, 1102);

        assertThat(events.ofType(SecurityEventType.PORTAL_SWITCH_DENIED)).hasSize(1);
        assertThat(events.ofType(SecurityEventType.ACCESS_DENIED)).as("同一次拒绝不发两个事件").isEmpty();
        Row row = only();
        assertThat(row.event().action()).isEqualTo(AuditAction.PORTAL_SWITCH);
        assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(row.errorCode()).isEqualTo(1102);
        assertThat(row.event().objectId()).isEqualTo("UPSTREAM");
        assertThat(row.actor().userId()).isEqualTo(21L);

        // 紧接着的另一个请求不受影响：该补的照样补
        expectCode(mvc.perform(as("dn-admin", get("/api/biz/t/side-in-service"))), 403, 1102);
        assertThat(events.ofType(SecurityEventType.ACCESS_DENIED)).hasSize(1);
        assertThat(audit.of(AuditAction.ACCESS_DENIED)).hasSize(1);
    }

    // ---------------------------------------------------------------- 跨站、角色冲突

    @Test
    void 跨站请求被拒绝_主体是没有登录_哪怕带着对的登录凭据() throws Exception {
        expectCode(mvc.perform(crossSite(as("op-auditor", post("/api/biz/t/price-review")))), 403, 1301);

        Row row = only();
        assertThat(row.event().action()).isEqualTo(AuditAction.CROSS_SITE_REJECTED);
        assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(row.errorCode()).isEqualTo(1301);
        assertThat(row.actor().type()).as("跨站的请求不解析登录态，不知道是谁").isEqualTo(AuditActorType.ANONYMOUS);
        assertThat(row.actor().side()).isEqualTo(AuditSide.PLATFORM);
        assertThat(row.actor().name()).isEmpty();
        assertThat(row.event().objectId()).isEqualTo("POST /api/biz/t/price-review");
    }

    @Test
    void 跨站请求打到没有的地址_不记地址_换着地址发也只记一行() throws Exception {
        for (int i = 0; i < 5; i++) {
            expectCode(mvc.perform(crossSite(post("/api/biz/t/nowhere/secret-" + i))), 403, 1301);
        }

        Row row = only();
        assertThat(row.event().objectId()).isEmpty();
        assertThat(row.text()).doesNotContain("nowhere").doesNotContain("secret");
    }

    @Test
    void 角色冲突_审计里一行_前面是账号带的角色_后面是生效的角色() throws Exception {
        mvc.perform(as("op-conflict", get("/api/biz/t/whoami")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.roles.length()").value(0));
        mvc.perform(as("op-conflict", get("/api/biz/t/whoami"))).andExpect(status().isOk());

        Row row = only();
        assertThat(row.event().action()).isEqualTo(AuditAction.ROLE_CONFLICT);
        assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(row.actor().type()).isEqualTo(AuditActorType.USER);
        assertThat(row.actor().side()).isEqualTo(AuditSide.PLATFORM);
        assertThat(row.actor().userId()).isEqualTo(44L);
        assertThat(row.actor().roles()).isEmpty();
        assertThat(row.event().objectId()).isEqualTo("acc44");
        assertThat(row.event().before().asMap()).containsEntry("账号带的角色", "OP_AUDITOR,OP_OPERATOR");
    }

    // ---------------------------------------------------------------- 留痕写不进去

    @Test
    void 留痕写不进去_被拒绝的照样被拒绝_错误码不变_没有一个被放行() throws Exception {
        audit.failWrites(true);

        expectCode(mvc.perform(as("dn-admin", get("/api/biz/t/up-dashboard"))), 403, 1102);
        expectCode(mvc.perform(as("up-admin", get("/api/biz/t/enterprises/200/pool"))), 403, 1102);
        expectCode(mvc.perform(as("dn-admin", get("/api/biz/t/side-in-service"))), 403, 1102);
        expectCode(mvc.perform(as("nobody", get("/api/biz/t/whoami"))), 403, 1102);
        expectCode(mvc.perform(as("dn-admin", post("/api/biz/t/switch/UPSTREAM"))), 403, 1102);
        expectCode(mvc.perform(crossSite(as("op-auditor", post("/api/biz/t/price-review")))), 403, 1301);
        // 角色冲突：两个角色照旧不生效
        mvc.perform(as("op-conflict", get("/api/biz/t/whoami")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.roles.length()").value(0));
        expectCode(mvc.perform(as("op-conflict", post("/api/biz/t/price-review"))), 403, 1102);

        assertThat(audit.rows()).isEmpty();
        assertThat(audit.attempts()).as("每一件都试着写过").isEqualTo(8);
        assertThat(events.events()).as("应用日志那一路不受影响").hasSize(8);
    }
}
