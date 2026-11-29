package com.sdp.common.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sdp.common.auth.AuthTestSupport.InMemoryActivePortalStore;
import com.sdp.common.auth.AuthTestSupport.RecordingListener;
import com.sdp.common.auth.event.SecurityEvent;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 登录检查、权限检查、数据范围的服务端强制，在一个只给测试用的“业务后台”上走真的请求处理流程。
 * 反向测试都在这里：换企业、换角色、改参数、改请求头、改请求体，确认拿不到。
 */
@SpringBootTest(classes = AuthTestApp.class, properties = "spring.application.name=sdp-biz-api")
@AutoConfigureMockMvc
class AccessInterceptorTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private InMemoryActivePortalStore store;

    @Autowired
    private RecordingListener events;

    @BeforeEach
    void reset() {
        store.clear();
        events.clear();
    }

    private static MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header(AuthTestApp.TOKEN_HEADER, token);
    }

    private ResultActions expectDenied(ResultActions result, int httpStatus, int code) throws Exception {
        return result.andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.requestId", matchesPattern("req-[0-9a-f]{16}")))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    // ---------------------------------------------------------------- 没有登录

    @ParameterizedTest
    @ValueSource(strings = {"/api/biz/t/whoami", "/api/biz/t/session", "/api/biz/t/up-dashboard",
            "/api/biz/t/dn-workbench", "/api/biz/t/any-of", "/api/biz/t/members", "/api/biz/t/members/me",
            "/api/biz/t/enterprises/100/pool", "/api/biz/t/side-in-service", "/internal/declared",
            "/api/biz/t/no-such-address", "/api/other/x", "/api/"})
    void 没有登录_页面接口一律1101(String path) throws Exception {
        expectDenied(mvc.perform(get(path)), 401, 1101);
        assertThat(events.events()).isEmpty();
    }

    @Test
    void 带了不认识的登录凭据_等于没有登录() throws Exception {
        expectDenied(mvc.perform(as("forged-token", get("/api/biz/t/whoami"))), 401, 1101);
        expectDenied(mvc.perform(as("", get("/api/biz/t/whoami"))), 401, 1101);
    }

    // ---------------------------------------------------------------- 登录的人从登录态来

    @Test
    void 登录以后_企业用户端角色都来自登录态_请求结束以后清掉() throws Exception {
        mvc.perform(as("up-admin", get("/api/biz/t/whoami")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(11))
                .andExpect(jsonPath("$.data.enterpriseId").value(100))
                .andExpect(jsonPath("$.data.side").value("UPSTREAM"))
                .andExpect(jsonPath("$.data.roles.length()").value(1))
                .andExpect(jsonPath("$.data.roles[0]").value("UP_ADMIN"));
        assertThat(RequestContext.currentUser()).isEmpty();

        mvc.perform(as("op-super", get("/api/biz/t/whoami")))
                .andExpect(jsonPath("$.data.userId").value(43))
                .andExpect(jsonPath("$.data.enterpriseId").doesNotExist())
                .andExpect(jsonPath("$.data.side").value("PLATFORM"));
        assertThat(RequestContext.currentUser()).isEmpty();
    }

    @Test
    void 被拒绝的请求结束以后上下文里也没有人() throws Exception {
        expectDenied(mvc.perform(as("up-readonly", post("/api/biz/t/up-pool-adjust")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))), 403, 1102);
        assertThat(RequestContext.currentUser()).isEmpty();
        expectDenied(mvc.perform(as("up-admin", get("/api/biz/t/enterprises/200/pool"))), 403, 1102);
        assertThat(RequestContext.currentUser()).isEmpty();
    }

    @Test
    void 控制器可以直接拿到登录会话() throws Exception {
        mvc.perform(as("dn-admin", get("/api/biz/t/session")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orgName").value("测试企业300"))
                .andExpect(jsonPath("$.data.side").value("DOWNSTREAM"))
                .andExpect(jsonPath("$.data.roles[0]").value("DN_ADMIN"));
    }

    // ---------------------------------------------------------------- 反向：前端传来的企业、用户、角色不起作用

    @Test
    void 请求头和请求参数里带企业用户角色_不起作用() throws Exception {
        mvc.perform(as("up-readonly", get("/api/biz/t/whoami"))
                        .header("X-Enterprise-Id", "200").header("X-User-Id", "13")
                        .header("X-Roles", "UP_ADMIN,OP_SUPER").header("X-Role", "UP_ADMIN")
                        .header("X-Portal", "admin").header("X-Side", "PLATFORM")
                        .param("enterpriseId", "200").param("userId", "13").param("roles", "UP_ADMIN")
                        .param("role", "OP_SUPER").param("side", "PLATFORM").param("portal", "admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(12))
                .andExpect(jsonPath("$.data.enterpriseId").value(100))
                .andExpect(jsonPath("$.data.side").value("UPSTREAM"))
                .andExpect(jsonPath("$.data.roles.length()").value(1))
                .andExpect(jsonPath("$.data.roles[0]").value("UP_READONLY"));
    }

    @Test
    void 只读成员在请求头参数请求体里自称管理员_照样被拒绝() throws Exception {
        expectDenied(mvc.perform(as("up-readonly", post("/api/biz/t/up-pool-adjust"))
                .header("X-Roles", "UP_ADMIN").param("roles", "UP_ADMIN").param("role", "UP_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roles\":[\"UP_ADMIN\"],\"side\":\"UPSTREAM\",\"note\":\"x\"}")), 403, 1102);
    }

    @Test
    void 请求体里写别的企业_操作的仍然是登录态里的企业() throws Exception {
        mvc.perform(as("up-admin", post("/api/biz/t/up-pool-adjust"))
                        .header("X-Enterprise-Id", "200").param("enterpriseId", "200")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enterpriseId\":200,\"userId\":13,\"side\":\"PLATFORM\","
                                + "\"roles\":[\"OP_SUPER\"],\"note\":\"hello\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actingEnterpriseId").value(100))
                .andExpect(jsonPath("$.data.enterpriseId").value(100))
                .andExpect(jsonPath("$.data.userId").value(11))
                .andExpect(jsonPath("$.data.side").value("UPSTREAM"))
                .andExpect(jsonPath("$.data.note").value("hello"));
    }

    @Test
    void 换企业_地址里换成别的企业的标识_拿不到_并留痕() throws Exception {
        mvc.perform(as("up-admin", get("/api/biz/t/enterprises/100/pool")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value("pool-of-100"));
        expectDenied(mvc.perform(as("up-admin", get("/api/biz/t/enterprises/200/pool"))), 403, 1102);
        // 另一家企业的管理员反过来也一样
        expectDenied(mvc.perform(as("up-admin-other", get("/api/biz/t/enterprises/100/pool"))), 403, 1102);

        List<SecurityEvent> denied = events.ofType(SecurityEventType.ACCESS_DENIED);
        assertThat(denied).hasSize(2);
        assertThat(denied.get(0).userId()).isEqualTo(11L);
        assertThat(denied.get(0).enterpriseId()).isEqualTo(100L);
        // 留痕里记的是地址的模式，不带别的企业的标识
        assertThat(denied.get(0).detail()).containsEntry("path", "/api/biz/t/enterprises/{enterpriseId}/pool")
                .containsEntry("reason", "业务代码里拒绝");
    }

    // ---------------------------------------------------------------- 反向：换角色、换端

    @Test
    void 换角色_只读成员能看不能操作() throws Exception {
        mvc.perform(as("up-readonly", get("/api/biz/t/up-dashboard"))).andExpect(status().isOk());
        expectDenied(mvc.perform(as("up-readonly", post("/api/biz/t/up-pool-adjust"))
                .contentType(MediaType.APPLICATION_JSON).content("{}")), 403, 1102);
        mvc.perform(as("up-admin", post("/api/biz/t/up-pool-adjust"))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
    }

    @Test
    void 换端_不是这一端的人1102_哪怕是另一端的管理员或平台的超级管理员() throws Exception {
        expectDenied(mvc.perform(as("dn-admin", get("/api/biz/t/up-dashboard"))), 403, 1102);
        expectDenied(mvc.perform(as("op-super", get("/api/biz/t/up-dashboard"))), 403, 1102);
        expectDenied(mvc.perform(as("up-admin", get("/api/biz/t/dn-workbench"))), 403, 1102);
        expectDenied(mvc.perform(as("op-super", get("/api/biz/t/dn-workbench"))), 403, 1102);
        expectDenied(mvc.perform(as("up-admin", post("/api/biz/t/price-review"))), 403, 1102);
        // 入口只要登录、业务代码里要求某一端的，也一样
        expectDenied(mvc.perform(as("dn-admin", get("/api/biz/t/side-in-service"))), 403, 1102);
        mvc.perform(as("up-admin", get("/api/biz/t/side-in-service"))).andExpect(status().isOk());

        List<SecurityEvent> denied = events.ofType(SecurityEventType.ACCESS_DENIED);
        assertThat(denied).hasSize(6);
        assertThat(denied.get(0).detail()).containsEntry("reason", "需要 UP_DASHBOARD:READ");
        assertThat(denied.get(0).roles()).containsExactly("DN_ADMIN");
        assertThat(denied.get(4).detail()).containsEntry("reason", "需要 OP_PRICE_CONTROL:OPERATE:REVIEW");
    }

    @Test
    void 限定了动作的功能_只有能做这个动作的角色能过() throws Exception {
        mvc.perform(as("op-auditor", post("/api/biz/t/price-review"))).andExpect(status().isOk());
        mvc.perform(as("op-super", post("/api/biz/t/price-review"))).andExpect(status().isOk());
        expectDenied(mvc.perform(as("op-operator", post("/api/biz/t/price-review"))), 403, 1102);
        // 没有指明动作的“可操作”：带限定的角色都不行
        expectDenied(mvc.perform(as("op-auditor", post("/api/biz/t/price-any"))), 403, 1102);
        expectDenied(mvc.perform(as("op-operator", post("/api/biz/t/price-any"))), 403, 1102);
        mvc.perform(as("op-super", post("/api/biz/t/price-any"))).andExpect(status().isOk());
    }

    @Test
    void 几个权限点满足一个就行_一个都不满足1102() throws Exception {
        mvc.perform(as("up-readonly", get("/api/biz/t/any-of"))).andExpect(status().isOk());
        mvc.perform(as("op-auditor", get("/api/biz/t/any-of"))).andExpect(status().isOk());
        expectDenied(mvc.perform(as("op-operator", get("/api/biz/t/any-of"))), 403, 1102);
        expectDenied(mvc.perform(as("dn-admin", get("/api/biz/t/any-of"))), 403, 1102);
    }

    @Test
    void 声明写在类上对整个类生效_方法上另有声明的以方法为准() throws Exception {
        mvc.perform(as("dn-admin", get("/api/biz/t/members"))).andExpect(status().isOk());
        expectDenied(mvc.perform(as("dn-norole", get("/api/biz/t/members"))), 403, 1102);
        mvc.perform(as("dn-norole", get("/api/biz/t/members/me"))).andExpect(status().isOk());
    }

    @Test
    void 同时带安全审计员和运营的账号_两个角色的权限都没有() throws Exception {
        mvc.perform(as("op-conflict", get("/api/biz/t/whoami")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.roles.length()").value(0));
        expectDenied(mvc.perform(as("op-conflict", post("/api/biz/t/price-review"))), 403, 1102);
        expectDenied(mvc.perform(as("op-conflict", get("/api/biz/t/any-of"))), 403, 1102);
        assertThat(events.ofType(SecurityEventType.ROLE_CONFLICT)).isNotEmpty();
    }

    @Test
    void 账号在本板块没有任何身份_只要登录的接口也是1102() throws Exception {
        expectDenied(mvc.perform(as("nobody", get("/api/biz/t/whoami"))), 403, 1102)
                .andExpect(jsonPath("$.message", containsString("还没有开通")));
        assertThat(events.ofType(SecurityEventType.ACCESS_DENIED)).hasSize(1);
        assertThat(events.ofType(SecurityEventType.ACCESS_DENIED).get(0).userId()).isEqualTo(51L);
    }

    // ---------------------------------------------------------------- 双身份

    @Test
    void 双身份账号一个时刻只在一端_换了端以后旧的一端马上被拒绝() throws Exception {
        // 没有切换过：在下游钢贸端
        mvc.perform(as("dual", get("/api/biz/t/dn-workbench")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.roles[0]").value("DN_ADMIN"));
        expectDenied(mvc.perform(as("dual", get("/api/biz/t/up-dashboard"))), 403, 1102);
        expectDenied(mvc.perform(as("dual", get("/api/biz/t/side-in-service"))), 403, 1102);

        store.save(400L, 31L, PortalSide.UPSTREAM);

        // 同一个登录凭据，下一个请求就在上游厂家端了，下游的接口被拒绝
        mvc.perform(as("dual", get("/api/biz/t/up-dashboard")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.roles[0]").value("UP_ADMIN"))
                .andExpect(jsonPath("$.data.roles.length()").value(1));
        expectDenied(mvc.perform(as("dual", get("/api/biz/t/dn-workbench"))), 403, 1102);
        expectDenied(mvc.perform(as("dual", get("/api/biz/t/members"))), 403, 1102);
        mvc.perform(as("dual", get("/api/biz/t/side-in-service"))).andExpect(status().isOk());
    }

    @Test
    void 双身份账号用请求头或参数指定端_不起作用() throws Exception {
        expectDenied(mvc.perform(as("dual", get("/api/biz/t/up-dashboard"))
                .header("X-Portal", "upstream").header("X-Side", "UPSTREAM")
                .param("portal", "upstream").param("side", "UPSTREAM")), 403, 1102);
        assertThat(store.size()).isZero();
    }

    // ---------------------------------------------------------------- /api/ 以外

    @Test
    void 不在api下又没有声明的地址不解析登录态_上下文里没有人() throws Exception {
        mvc.perform(get("/open/ping")).andExpect(status().isOk()).andExpect(jsonPath("$.data.loggedIn").value(false));
        mvc.perform(as("up-admin", get("/open/ping")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.loggedIn").value(false));
    }

    @Test
    void 不在api下但声明了权限的地址照样检查() throws Exception {
        expectDenied(mvc.perform(get("/internal/declared")), 401, 1101);
        mvc.perform(as("dn-admin", get("/internal/declared")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(21));
    }

    @Test
    void api下不存在的地址_登录的人看到404_没登录的看到1101() throws Exception {
        mvc.perform(as("up-admin", get("/api/biz/t/no-such-address"))).andExpect(status().isNotFound());
        expectDenied(mvc.perform(get("/api/biz/t/no-such-address")), 401, 1101);
    }

    // ---------------------------------------------------------------- 跨站请求

    @Test
    void 别的站点发起的改数据请求1301_哪怕登录凭据是对的() throws Exception {
        expectDenied(mvc.perform(as("op-auditor", post("/api/biz/t/price-review"))
                .header("Host", "sdp.example.com").header("Origin", "https://evil.example")), 403, 1301);
        expectDenied(mvc.perform(as("op-auditor", post("/api/biz/t/price-review"))
                .header("Host", "sdp.example.com").header("Sec-Fetch-Site", "cross-site")), 403, 1301);
        // 没有登录的跨站请求也先按跨站拒绝
        expectDenied(mvc.perform(post("/api/biz/t/price-review")
                .header("Host", "sdp.example.com").header("Origin", "https://evil.example")), 403, 1301);
        expectDenied(mvc.perform(post("/stub/t/form")
                .header("Host", "sdp.example.com").header("Origin", "https://evil.example")), 403, 1301);

        assertThat(events.ofType(SecurityEventType.CROSS_SITE_REJECTED)).hasSize(4);
        assertThat(events.ofType(SecurityEventType.ACCESS_DENIED)).isEmpty();
    }

    @Test
    void 本站页面发起的改数据请求和不改数据的跨站请求放行() throws Exception {
        mvc.perform(as("op-auditor", post("/api/biz/t/price-review"))
                .header("Host", "sdp.example.com").header("Origin", "https://sdp.example.com")
                .header("Sec-Fetch-Site", "same-origin")).andExpect(status().isOk());
        mvc.perform(as("op-auditor", post("/api/biz/t/price-review"))
                .header("Host", "sdp.example.com").header("Origin", "https://sdp.example.com"))
                .andExpect(status().isOk());
        mvc.perform(as("up-admin", get("/api/biz/t/whoami"))
                .header("Host", "sdp.example.com").header("Origin", "https://evil.example")
                .header("Sec-Fetch-Site", "cross-site")).andExpect(status().isOk());
        // /api/ 和 /stub/ 以外、又没有声明权限的地址不归这里管
        mvc.perform(post("/open/echo").header("Host", "sdp.example.com").header("Origin", "https://evil.example"))
                .andExpect(status().isOk());
    }
}
