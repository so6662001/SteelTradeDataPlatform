package com.sdp.ports.identity.stub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sdp.common.auth.event.SecurityEvent;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.PortalSide;
import com.sdp.ports.identity.stub.StubLoginTestApp.MemoryStore;
import com.sdp.ports.identity.stub.StubLoginTestApp.Recorder;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedAccount;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 替身的登录页：登录、退出、跳转地址只认站内的、Cookie 的属性，以及登录以后服务端看到的是谁。
 */
@SpringBootTest(classes = StubLoginTestApp.class, properties = {
        "spring.application.name=sdp-biz-api",
        "sdp.ports.identity.provider=stub",
        "sdp.ports.identity.stub.signing-key=b25seS1mb3ItdGVzdHMtMDEyMzQ1Njc4OWFiY2RlZiE="})
@AutoConfigureMockMvc
class StubLoginControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private StubIdentityPort identityPort;

    @Autowired
    private MemoryStore store;

    @Autowired
    private Recorder events;

    @BeforeEach
    void reset() {
        store.clear();
        events.clear();
    }

    private Cookie loginAs(String account) {
        return new Cookie(StubLoginCookie.NAME, identityPort.issueCookieValue(account));
    }

    // ---------------------------------------------------------------- 登录页

    @Test
    void 登录页列出全部种子账号_带着不让别的站点嵌入和不缓存的响应头() throws Exception {
        MvcResult result = mvc.perform(get("/stub/identity/login"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(content().string(containsString("现在没有登录")))
                .andExpect(content().string(containsString("不是真的货袋子登录")))
                .andReturn();
        String html = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getCharacterEncoding()).isEqualToIgnoringCase("UTF-8");
        for (SeedAccount seed : StubSeedAccounts.all()) {
            assertThat(html).contains("name=\"account\" value=\"" + seed.account() + "\"").contains(seed.userName());
        }
        assertThat(html).doesNotContain("<script");
    }

    @Test
    void 登录页把跳转地址原样带进表单_特殊字符转义() throws Exception {
        mvc.perform(get("/stub/identity/login").param("redirect", "/page?a=1&b='2'"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"/page?a=1&amp;b=&#39;2&#39;\"")))
                .andExpect(content().string(not(containsString("b='2'"))));
        mvc.perform(get("/stub/identity/login").param("redirect", "/x\"><script>alert(1)</script>"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<script>"))))
                .andExpect(content().string(containsString("name=\"redirect\" value=\"/\"")));
    }

    @Test
    void 已经登录时登录页显示是谁_有退出按钮() throws Exception {
        mvc.perform(get("/stub/identity/login").cookie(loginAs("op_master")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("现在登录的是：op_master")))
                .andExpect(content().string(containsString("action=\"/stub/identity/logout\"")));
        mvc.perform(get("/stub/identity/login").cookie(new Cookie(StubLoginCookie.NAME, "forged")))
                .andExpect(content().string(containsString("现在没有登录")));
    }

    // ---------------------------------------------------------------- 跳转地址

    @ParameterizedTest
    @ValueSource(strings = {"/", "/upstream/dashboard", "/a/b?x=1&y=2#frag", "/stub/identity/login", "/a%20b",
            "/@evil.example", "/a:b"})
    void 站内地址原样接受(String redirect) {
        assertThat(StubLoginController.safeRedirect(redirect)).isEqualTo(redirect);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"//evil.example", "///evil.example", "https://evil.example", "http://evil.example/",
            "HTTPS://evil.example", "/\\evil.example", "\\\\evil.example", "/a\\b", "javascript:alert(1)",
            "data:text/html,x", "evil.example", "evil.example/path", "/a\nb", "/a\rb", "/a b", "/\t/evil.example",
            " /a", "//", "/a\u0000b", "/x\"><script>", "/a<b", "?redirect=/a", "#x"})
    void 不是站内地址的一律当作根路径(String redirect) {
        assertThat(StubLoginController.safeRedirect(redirect)).isEqualTo("/");
    }

    @Test
    void 超长的跳转地址不接受() {
        assertThat(StubLoginController.safeRedirect("/" + "a".repeat(2000))).isEqualTo("/");
        assertThat(StubLoginController.safeRedirect("/" + "a".repeat(1999))).hasSize(2000);
    }

    // ---------------------------------------------------------------- 登录、退出

    @Test
    void 点一个种子账号就登录_发Cookie_跳回指定的站内地址_并留痕() throws Exception {
        MvcResult result = mvc.perform(post("/stub/identity/login")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("account", "dn_admin").param("redirect", "/downstream/workbench?tab=1"))
                .andExpect(status().isSeeOther())
                .andExpect(header().string(HttpHeaders.LOCATION, "/downstream/workbench?tab=1"))
                .andReturn();

        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).startsWith(StubLoginCookie.NAME + "=v1.")
                .contains("HttpOnly").contains("SameSite=Lax").contains("Path=/").contains("Max-Age=43200")
                .doesNotContain("Secure").doesNotContain("Domain=");

        String value = setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
        mvc.perform(get("/stub/identity/whoami").cookie(new Cookie(StubLoginCookie.NAME, value)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("9100011"))
                .andExpect(jsonPath("$.data.account").value("dn_admin"))
                .andExpect(jsonPath("$.data.enterpriseId").value("9200011"))
                .andExpect(jsonPath("$.data.side").value("DOWNSTREAM"))
                .andExpect(jsonPath("$.data.roles[0]").value("DN_ADMIN"));

        List<SecurityEvent> logins = events.ofType(SecurityEventType.LOGIN_SUCCEEDED);
        assertThat(logins).hasSize(1);
        assertThat(logins.get(0).userId()).isEqualTo(9100011L);
        assertThat(logins.get(0).account()).isEqualTo("dn_admin");
        assertThat(logins.get(0).enterpriseId()).isEqualTo(9200011L);
    }

    @Test
    void 登录时跳转地址指向别的网站_改成回根路径() throws Exception {
        for (String evil : List.of("https://evil.example/steal", "//evil.example", "/\\evil.example")) {
            mvc.perform(post("/stub/identity/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                            .param("account", "dn_admin").param("redirect", evil))
                    .andExpect(status().isSeeOther())
                    .andExpect(header().string(HttpHeaders.LOCATION, "/"));
        }
        mvc.perform(post("/stub/identity/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("account", "dn_admin"))
                .andExpect(status().isSeeOther()).andExpect(header().string(HttpHeaders.LOCATION, "/"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"root", "admin", "DN_ADMIN", "dn_admin ", "dn_admin|x", ""})
    void 不是种子账号的登录不了_不发Cookie_并留痕(String account) throws Exception {
        mvc.perform(post("/stub/identity/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("account", account))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(content().string(containsString("没有这个种子账号")));
        assertThat(events.ofType(SecurityEventType.LOGIN_REJECTED)).hasSize(1);
        assertThat(events.ofType(SecurityEventType.LOGIN_SUCCEEDED)).isEmpty();
    }

    @Test
    void 别的站点替用户提交的登录和退出被拒绝() throws Exception {
        mvc.perform(post("/stub/identity/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("account", "op_super")
                        .header("Host", "sdp.example.com").header("Origin", "https://evil.example"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1301))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        mvc.perform(post("/stub/identity/logout").cookie(loginAs("op_super"))
                        .header("Host", "sdp.example.com").header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1301))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        assertThat(events.ofType(SecurityEventType.LOGIN_SUCCEEDED)).isEmpty();
        assertThat(events.ofType(SecurityEventType.LOGOUT)).isEmpty();
        assertThat(events.ofType(SecurityEventType.CROSS_SITE_REJECTED)).hasSize(2);
    }

    @Test
    void 登录只能用POST_用GET带账号不会登录() throws Exception {
        mvc.perform(get("/stub/identity/login").param("account", "op_super"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(content().string(containsString("现在没有登录")));
        mvc.perform(get("/stub/identity/logout")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void 退出时让浏览器删掉Cookie_回到登录页_并留痕() throws Exception {
        MvcResult result = mvc.perform(post("/stub/identity/logout").cookie(loginAs("up_admin"))
                        .param("redirect", "/upstream/dashboard"))
                .andExpect(status().isSeeOther())
                .andExpect(header().string(HttpHeaders.LOCATION, "/stub/identity/login?redirect=/upstream/dashboard"))
                .andReturn();
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                .startsWith(StubLoginCookie.NAME + "=;").contains("Max-Age=0").contains("HttpOnly").contains("Path=/");
        assertThat(events.ofType(SecurityEventType.LOGOUT)).hasSize(1);
        assertThat(events.ofType(SecurityEventType.LOGOUT).get(0).userId()).isEqualTo(9100001L);

        mvc.perform(post("/stub/identity/logout"))
                .andExpect(status().isSeeOther())
                .andExpect(header().string(HttpHeaders.LOCATION, "/stub/identity/login"));
        assertThat(events.ofType(SecurityEventType.LOGOUT)).hasSize(1);
    }

    /** 替身的局限，写成测试免得被当成别的：真的登录要在服务端让登录态失效，替身做不到。 */
    @Test
    void 替身没有服务端的登录状态_退出以后已经发出去的Cookie在过期前仍然有效() throws Exception {
        Cookie cookie = loginAs("dn_data");
        mvc.perform(post("/stub/identity/logout").cookie(cookie)).andExpect(status().isSeeOther());
        mvc.perform(get("/stub/identity/whoami").cookie(cookie)).andExpect(status().isOk());
    }

    @Test
    void Cookie要不要带Secure由配置决定() {
        ResponseEntity<String> secure = new StubLoginController(identityPort, true, null).login("dn_admin", "/");
        assertThat(secure.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).contains("Secure").contains("HttpOnly");
    }

    // ---------------------------------------------------------------- 登录以后服务端看到的是谁

    @Test
    void 没有Cookie或Cookie是伪造的_自检接口1101_伪造的要留痕() throws Exception {
        mvc.perform(get("/stub/identity/whoami")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1101));
        assertThat(events.ofType(SecurityEventType.CREDENTIAL_REJECTED)).isEmpty();

        String valid = identityPort.issueCookieValue("dn_readonly");
        String tampered = valid.substring(0, valid.length() - 2) + (valid.endsWith("AA") ? "BB" : "AA");
        for (String forged : List.of("i-am-admin", "v1.ZG5fYWRtaW4.AAAA", tampered)) {
            mvc.perform(get("/stub/identity/whoami").cookie(new Cookie(StubLoginCookie.NAME, forged)))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(1101));
            mvc.perform(get("/stub/identity/probe/admin").cookie(new Cookie(StubLoginCookie.NAME, forged)))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(1101));
        }
        List<SecurityEvent> rejected = events.ofType(SecurityEventType.CREDENTIAL_REJECTED);
        assertThat(rejected).hasSize(6);
        assertThat(rejected.get(0).userId()).isNull();
        assertThat(rejected.get(0).detail()).containsKey("reason");
    }

    @Test
    void 请求头里自称是谁没有用_只认Cookie() throws Exception {
        mvc.perform(get("/stub/identity/whoami")
                        .header("X-Account", "op_super").header("X-User-Id", "9100036")
                        .header("Authorization", "Bearer " + identityPort.issueCookieValue("op_super"))
                        .param("account", "op_super"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(1101));
        mvc.perform(get("/stub/identity/whoami").cookie(loginAs("dn_readonly"))
                        .header("X-Account", "op_super").header("X-Enterprise-Id", "9200001")
                        .header("X-Roles", "DN_ADMIN").param("account", "op_super").param("enterpriseId", "9200001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account").value("dn_readonly"))
                .andExpect(jsonPath("$.data.enterpriseId").value("9200011"))
                .andExpect(jsonPath("$.data.roles.length()").value(1))
                .andExpect(jsonPath("$.data.roles[0]").value("DN_READONLY"));
    }

    @Test
    void 三个探针接口各自只有在那一端的人能访问() throws Exception {
        mvc.perform(get("/stub/identity/probe/downstream").cookie(loginAs("dn_readonly"))).andExpect(status().isOk());
        expectForbidden("/stub/identity/probe/upstream", "dn_readonly");
        expectForbidden("/stub/identity/probe/admin", "dn_readonly");

        mvc.perform(get("/stub/identity/probe/upstream").cookie(loginAs("up_channel"))).andExpect(status().isOk());
        expectForbidden("/stub/identity/probe/downstream", "up_channel");

        mvc.perform(get("/stub/identity/probe/admin").cookie(loginAs("op_finance"))).andExpect(status().isOk());
        expectForbidden("/stub/identity/probe/upstream", "op_super");
        expectForbidden("/stub/identity/probe/downstream", "op_super");

        mvc.perform(get("/stub/identity/probe/upstream")).andExpect(status().isUnauthorized());
    }

    @Test
    void 双身份的种子账号先在下游_换到上游以后下游的探针被拒绝() throws Exception {
        mvc.perform(get("/stub/identity/probe/downstream").cookie(loginAs("dual_admin"))).andExpect(status().isOk());
        expectForbidden("/stub/identity/probe/upstream", "dual_admin");

        store.save(9200021L, 9100021L, PortalSide.UPSTREAM);

        mvc.perform(get("/stub/identity/probe/upstream").cookie(loginAs("dual_admin"))).andExpect(status().isOk());
        expectForbidden("/stub/identity/probe/downstream", "dual_admin");
        // 同一家企业里只有下游身份的人不受影响
        mvc.perform(get("/stub/identity/probe/downstream").cookie(loginAs("dual_dn_data")))
                .andExpect(status().isOk());
    }

    @Test
    void 互斥角色的账号和没有身份的账号_看得到拒绝的效果() throws Exception {
        mvc.perform(get("/stub/identity/whoami").cookie(loginAs("op_conflict")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.roles.length()").value(0));
        expectForbidden("/stub/identity/probe/admin", "op_conflict");
        expectForbidden("/stub/identity/whoami", "no_identity");
    }

    private void expectForbidden(String path, String account) throws Exception {
        mvc.perform(get(path).cookie(loginAs(account)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1102));
    }
}
