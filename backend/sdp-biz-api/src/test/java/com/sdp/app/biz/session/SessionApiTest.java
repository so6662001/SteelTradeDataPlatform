package com.sdp.app.biz.session;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.session.StubLoginClient.Reply;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.auth.ActivePortalStore;
import com.sdp.common.auth.persistence.biz.JdbcActivePortalStore;
import com.sdp.ports.identity.stub.StubLoginCookie;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.seed.SeedScripts;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;

/**
 * 会话接口，在真的应用上走：真的启动类和 application.yml、替身登录、业务库里“现在在哪一端”的表。
 *
 * <p>双身份的种子账号在共用的测试环境里只有一行状态，每个用到它的测试开头先用切换接口把它放到已知的一端，
 * 不依赖别的测试留下的状态。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
class SessionApiTest {

    private static final String SESSION = "/api/biz/session";
    private static final String SWITCH = "/api/biz/session/switch-portal";

    @LocalServerPort
    private int port;

    @Autowired
    private ActivePortalStore activePortalStore;

    private StubLoginClient client;

    @BeforeEach
    void setUp() {
        client = new StubLoginClient(port);
    }

    /** 会话里上游的资格状态读厂家资格的表，种子企业各家的资格是种子脚本写的；读之前把缺的种子行补回来。 */
    @BeforeAll
    static void ensureQualificationSeed() {
        SdpTestEnv env = SdpTestEnv.get();
        JdbcTemplate admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ),
                env.tidbAdminAccount(), env.tidbPassword(env.tidbAdminAccount())));
        SeedScripts.ensure(SeedScripts.MILL_QUALIFICATION, sql -> admin.update(sql));
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        Iterator<String> iterator = object.fieldNames();
        iterator.forEachRemaining(names::add);
        return names;
    }

    private static void assertDenied(Reply reply, int httpStatus, int code) {
        assertThat(reply.status()).isEqualTo(httpStatus);
        assertThat(reply.code()).isEqualTo(code);
        assertThat(reply.body().get("data").isNull()).isTrue();
        assertThat(reply.body().get("requestId").asText()).matches("req-[0-9a-f]{16}");
        assertThat(fieldNames(reply.body())).containsExactly("code", "message", "requestId", "data");
    }

    private Reply switchTo(String cookie, String portal) {
        return client.postJson(SWITCH, cookie, "{\"portal\":\"" + portal + "\"}");
    }

    // ---------------------------------------------------------------- 接线

    @Test
    void 现在在哪一端_用的是业务库里的表() {
        assertThat(activePortalStore).isInstanceOf(JdbcActivePortalStore.class);
    }

    // ---------------------------------------------------------------- 没有登录

    @Test
    void 没有登录_取会话和切换身份都是1101() {
        assertDenied(client.get(SESSION, null), 401, 1101);
        assertDenied(client.postJson(SWITCH, null, "{\"portal\":\"upstream\"}"), 401, 1101);
        // 没有登录时不去看请求体对不对：不给没登录的人任何别的信息
        assertDenied(client.postJson(SWITCH, null, "not json"), 401, 1101);
    }

    @Test
    void 伪造或篡改的登录凭据_一律1101() {
        String valid = client.login("dn_readonly");
        String[] parts = valid.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String asSuper = parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.replace("dn_readonly", "op_super").getBytes(StandardCharsets.UTF_8)) + "."
                + parts[2];
        String otherKey = new StubLoginCookie("some-other-key-0123456789abcdef!".getBytes(StandardCharsets.UTF_8),
                Duration.ofHours(1), Clock.systemUTC()).issue("op_super");

        for (String forged : List.of("op_super", "v1.b3Bfc3VwZXI.AAAA", asSuper, otherKey,
                valid.substring(0, valid.length() - 3), parts[0] + "." + parts[1])) {
            assertDenied(client.get(SESSION, forged), 401, 1101);
            assertDenied(switchTo(forged, "admin"), 401, 1101);
        }
        // 原来那个没改过的仍然有效，说明上面被拒绝是因为改了
        assertThat(client.get(SESSION, valid).status()).isEqualTo(200);
    }

    @Test
    void 登录凭据只认Cookie_放在请求头或参数里不算() {
        String valid = client.login("op_super");
        assertDenied(client.get(SESSION + "?" + StubLoginClient.COOKIE_NAME + "=" + valid, null,
                Map.of("Authorization", "Bearer " + valid, "X-Auth-Token", valid, "X-Account", "op_super")),
                401, 1101);
    }

    // ---------------------------------------------------------------- 取会话

    @Test
    void 下游账号的会话_字段和契约一致_没有上游内容和未读数() {
        Reply reply = client.get(SESSION, client.login("dn_admin"));

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.code()).isZero();
        assertThat(fieldNames(reply.body())).containsExactly("code", "message", "requestId", "data");
        JsonNode data = reply.data();
        assertThat(fieldNames(data)).containsExactly("userName", "account", "orgName", "orgShortName", "portal",
                "portals", "roles", "roleName");
        assertThat(data.get("account").asText()).isEqualTo("dn_admin");
        assertThat(data.get("userName").asText()).startsWith("虚构");
        assertThat(data.get("orgName").asText()).isEqualTo("虚构庚钢贸有限公司");
        assertThat(data.get("portal").asText()).isEqualTo("downstream");
        assertThat(texts(data.get("portals"))).containsExactly("downstream");
        assertThat(texts(data.get("roles"))).containsExactly("DN_ADMIN");
        assertThat(data.get("roleName").asText()).isEqualTo("企业管理员");
        assertThat(reply.raw().headers().firstValue("Content-Type").orElseThrow()).startsWith("application/json");
    }

    @Test
    void 会话里没有企业标识和用户标识_前端拿不到也就传不了() {
        for (String account : List.of("dn_admin", "up_admin", "op_super", "dual_admin")) {
            String body = client.get(SESSION, client.login(account)).raw().body();
            assertThat(body).as(account).doesNotContain("enterpriseId").doesNotContain("userId")
                    .doesNotContain("9200").doesNotContain("9100");
        }
    }

    @ParameterizedTest
    @CsvSource({
            "up_admin, ok, true",
            "up2_admin, ok, false",
            "up3_admin, none, false",
            "up4_admin, wait1, false",
            "up5_admin, rejected, false"})
    void 上游账号的会话带资格状态_价格闸口默认关闭(String account, String qualStatus, boolean hasSteelQual) {
        JsonNode data = client.get(SESSION, client.login(account)).data();

        assertThat(data.get("portal").asText()).isEqualTo("upstream");
        assertThat(texts(data.get("portals"))).containsExactly("upstream");
        assertThat(texts(data.get("roles"))).containsExactly("UP_ADMIN");
        assertThat(fieldNames(data.get("upstream"))).containsExactly("qualStatus", "hasSteelQual", "priceGateOpen");
        assertThat(data.get("upstream").get("qualStatus").asText()).isEqualTo(qualStatus);
        assertThat(data.get("upstream").get("hasSteelQual").asBoolean()).isEqualTo(hasSteelQual);
        assertThat(data.get("upstream").get("priceGateOpen").asBoolean()).isFalse();
        assertThat(data.has("unreadCount")).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
            "up_analyst, UP_ANALYST", "up_readonly, UP_READONLY", "up_finance, UP_FINANCE", "up_channel, UP_CHANNEL",
            "dn_data, DN_DATA", "dn_integrator, DN_INTEGRATOR", "dn_readonly, DN_READONLY",
            "op_operator, OP_OPERATOR", "op_master, OP_MASTER", "op_quality, OP_QUALITY", "op_finance, OP_FINANCE",
            "op_auditor, OP_AUDITOR", "op_super, OP_SUPER"})
    void 每个角色的种子账号_会话里是它自己的角色(String account, String role) {
        JsonNode data = client.get(SESSION, client.login(account)).data();

        assertThat(texts(data.get("roles"))).containsExactly(role);
        assertThat(data.get("roleName").asText()).isNotBlank();
        String expectedPortal = role.startsWith("UP_") ? "upstream" : role.startsWith("DN_") ? "downstream" : "admin";
        assertThat(data.get("portal").asText()).isEqualTo(expectedPortal);
        assertThat(texts(data.get("portals"))).containsExactly(expectedPortal);
        assertThat(data.has("upstream")).isEqualTo(expectedPortal.equals("upstream"));
    }

    @Test
    void 平台运营人员的会话_机构是所在部门_没有企业简称() {
        JsonNode data = client.get(SESSION, client.login("op_operator")).data();

        assertThat(data.get("orgName").asText()).isEqualTo("虚构平台运营部");
        assertThat(data.has("orgShortName")).isFalse();
        assertThat(data.get("portal").asText()).isEqualTo("admin");
        assertThat(data.has("upstream")).isFalse();
    }

    @Test
    void 同时带运营和安全审计员的账号_两个角色都不生效() {
        JsonNode data = client.get(SESSION, client.login("op_conflict")).data();

        assertThat(data.get("portal").asText()).isEqualTo("admin");
        assertThat(data.get("roles").isArray()).isTrue();
        assertThat(data.get("roles")).isEmpty();
        assertThat(data.has("roleName")).isFalse();
    }

    @Test
    void 没有开通任何身份的账号_取不到会话() {
        assertDenied(client.get(SESSION, client.login("no_identity")), 403, 1102);
    }

    // ---------------------------------------------------------------- 切换身份

    @Test
    void 双身份的账号显式切换_切换以后旧身份的接口被拒绝_再切回来也一样() {
        String cookie = client.login("dual_admin");

        Reply toDownstream = switchTo(cookie, "downstream");
        assertThat(toDownstream.status()).isEqualTo(200);
        assertThat(toDownstream.data().get("portal").asText()).isEqualTo("downstream");
        assertThat(texts(toDownstream.data().get("portals"))).containsExactly("upstream", "downstream");
        assertThat(texts(toDownstream.data().get("roles"))).containsExactly("DN_ADMIN");
        assertThat(toDownstream.data().has("upstream")).isFalse();
        assertThat(client.get("/stub/identity/probe/downstream", cookie).status()).isEqualTo(200);
        assertDenied(client.get("/stub/identity/probe/upstream", cookie), 403, 1102);

        Reply toUpstream = switchTo(cookie, "upstream");
        assertThat(toUpstream.status()).isEqualTo(200);
        assertThat(toUpstream.data().get("portal").asText()).isEqualTo("upstream");
        assertThat(texts(toUpstream.data().get("roles"))).containsExactly("UP_ADMIN");
        assertThat(toUpstream.data().get("upstream").get("qualStatus").asText()).isEqualTo("ok");
        assertThat(fieldNames(toUpstream.data())).containsExactly("userName", "account", "orgName", "orgShortName",
                "portal", "portals", "roles", "roleName", "upstream");

        // 同一个登录凭据，下一次请求就已经按新身份处理
        assertThat(client.get(SESSION, cookie).data().get("portal").asText()).isEqualTo("upstream");
        assertThat(client.get("/stub/identity/probe/upstream", cookie).status()).isEqualTo(200);
        assertDenied(client.get("/stub/identity/probe/downstream", cookie), 403, 1102);

        assertThat(switchTo(cookie, "downstream").data().get("portal").asText()).isEqualTo("downstream");
        assertDenied(client.get("/stub/identity/probe/upstream", cookie), 403, 1102);
        assertThat(client.get("/stub/identity/probe/downstream", cookie).status()).isEqualTo(200);
    }

    @Test
    void 切换跟着账号走_重新登录不会回到原来的端_也不影响同一家企业的别人() {
        String first = client.login("dual_admin");
        switchTo(first, "upstream");

        String second = client.login("dual_admin");
        assertThat(second).isNotEqualTo(first);
        assertThat(client.get(SESSION, second).data().get("portal").asText()).isEqualTo("upstream");
        // 另一个登录凭据切回去，前一个也跟着变：一个账号同一时间只在一个端里
        switchTo(second, "downstream");
        assertThat(client.get(SESSION, first).data().get("portal").asText()).isEqualTo("downstream");

        switchTo(first, "upstream");
        JsonNode colleague = client.get(SESSION, client.login("dual_dn_data")).data();
        assertThat(colleague.get("portal").asText()).isEqualTo("downstream");
        assertThat(texts(colleague.get("portals"))).containsExactly("downstream");
        switchTo(first, "downstream");
    }

    @Test
    void 切到当前所在的端_原样返回() {
        String cookie = client.login("dual_admin");
        switchTo(cookie, "downstream");
        Reply again = switchTo(cookie, "downstream");
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.data().get("portal").asText()).isEqualTo("downstream");

        Reply single = switchTo(client.login("dn_admin"), "downstream");
        assertThat(single.status()).isEqualTo(200);
        assertThat(single.data().get("portal").asText()).isEqualTo("downstream");
    }

    @ParameterizedTest
    @CsvSource({
            "dn_admin, upstream", "dn_admin, admin",
            "up_admin, downstream", "up_admin, admin",
            "op_super, upstream", "op_super, downstream",
            "dual_admin, admin", "dual_dn_data, upstream"})
    void 只能切到自己有的身份_否则1102_并且原来在哪还在哪(String account, String target) {
        String cookie = client.login(account);
        String before = client.get(SESSION, cookie).data().get("portal").asText();

        Reply reply = switchTo(cookie, target);

        assertDenied(reply, 403, 1102);
        assertThat(reply.body().get("message").asText()).contains("没有要切换到的身份");
        assertThat(client.get(SESSION, cookie).data().get("portal").asText()).isEqualTo(before);
    }

    @Test
    void 切换身份的请求体不对_按统一的错误码返回() {
        String cookie = client.login("dual_admin");
        switchTo(cookie, "downstream");

        assertDenied(client.postJson(SWITCH, cookie, "{}"), 400, 2002);
        assertDenied(client.postJson(SWITCH, cookie, "{\"portal\":null}"), 400, 2002);
        assertDenied(client.postJson(SWITCH, cookie, "{\"portal\":\"supplier\"}"), 400, 2003);
        assertDenied(client.postJson(SWITCH, cookie, "{\"portal\":\"UPSTREAM\"}"), 400, 2003);
        assertDenied(client.postJson(SWITCH, cookie, "{\"portal\":\"PLATFORM\"}"), 400, 2003);
        assertDenied(client.postJson(SWITCH, cookie, "{\"portal\":0}"), 400, 2003);
        assertDenied(client.postJson(SWITCH, cookie, "{\"portal\":[\"upstream\"]}"), 400, 2003);
        assertDenied(client.postJson(SWITCH, cookie, "{\"portal\":"), 400, 2004);
        assertDenied(client.postJson(SWITCH, cookie, ""), 400, 2004);
        assertThat(client.get(SESSION, cookie).data().get("portal").asText()).isEqualTo("downstream");
    }

    @Test
    void 切换身份只能用POST和JSON() {
        String cookie = client.login("dual_admin");
        switchTo(cookie, "downstream");

        assertDenied(client.get(SWITCH + "?portal=upstream", cookie), 405, 2102);
        HttpResponse<String> form = client.raw(HttpRequest.newBuilder(URI.create(client.base() + SWITCH))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("portal=upstream")), cookie);
        assertThat(form.statusCode()).isEqualTo(415);
        assertThat(form.body()).contains("\"code\":2103");
        assertThat(client.get(SESSION, cookie).data().get("portal").asText()).isEqualTo("downstream");
    }

    // ---------------------------------------------------------------- 请求里自称是谁没有用

    @Test
    void 请求头和参数里带企业用户角色和端_不起作用() {
        String cookie = client.login("dn_readonly");
        Map<String, String> claims = Map.of(
                "X-Enterprise-Id", "9200001", "X-User-Id", "9100036", "X-Account", "op_super",
                "X-Roles", "OP_SUPER,DN_ADMIN", "X-Portal", "admin", "X-Side", "PLATFORM");

        JsonNode data = client.get(SESSION + "?enterpriseId=9200001&userId=9100036&account=op_super"
                + "&roles=OP_SUPER&portal=admin&side=PLATFORM", cookie, claims).data();

        assertThat(data.get("account").asText()).isEqualTo("dn_readonly");
        assertThat(data.get("orgName").asText()).isEqualTo("虚构庚钢贸有限公司");
        assertThat(data.get("portal").asText()).isEqualTo("downstream");
        assertThat(texts(data.get("roles"))).containsExactly("DN_READONLY");
        assertDenied(client.get("/stub/identity/probe/admin?portal=admin", cookie, claims), 403, 1102);
        assertDenied(client.get("/stub/identity/probe/upstream?enterpriseId=9200001", cookie, claims), 403, 1102);
    }

    @Test
    void 切换身份的请求体里多带企业用户角色_不起作用() {
        String cookie = client.login("dual_admin");
        switchTo(cookie, "downstream");

        Reply reply = client.postJson(SWITCH, cookie, "{\"portal\":\"upstream\",\"enterpriseId\":\"9200001\","
                + "\"userId\":\"9100001\",\"account\":\"up_admin\",\"roles\":[\"OP_SUPER\"],\"orgName\":\"别人\"}");

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.data().get("account").asText()).isEqualTo("dual_admin");
        assertThat(reply.data().get("orgName").asText()).isEqualTo("虚构辛实业有限公司");
        assertThat(texts(reply.data().get("roles"))).containsExactly("UP_ADMIN");
        // 被冒充的那个账号没有受影响：它只有上游身份，本来就不存状态
        assertThat(client.get(SESSION, client.login("up_admin")).data().get("orgName").asText())
                .isEqualTo("虚构甲钢铁有限公司");
        switchTo(cookie, "downstream");
    }

    @Test
    void 单身份的账号在请求里说自己在别的端_不起作用() {
        String cookie = client.login("dn_admin");
        Reply reply = client.postJson(SWITCH, cookie, "{\"portal\":\"upstream\"}",
                Map.of("X-Portal", "upstream", "X-Roles", "UP_ADMIN"));
        assertDenied(reply, 403, 1102);
        assertDenied(client.get("/stub/identity/probe/upstream", cookie), 403, 1102);
    }

    // ---------------------------------------------------------------- 跨站请求

    @ParameterizedTest
    @ValueSource(strings = {"cross-site", "same-site"})
    void 别的站点替用户发起的切换_被拒绝_身份没有变(String fetchSite) {
        String cookie = client.login("dual_admin");
        switchTo(cookie, "downstream");

        Reply reply = client.postJson(SWITCH, cookie, "{\"portal\":\"upstream\"}",
                Map.of("Sec-Fetch-Site", fetchSite, "Origin", "https://evil.example"));

        assertDenied(reply, 403, 1301);
        assertThat(client.get(SESSION, cookie).data().get("portal").asText()).isEqualTo("downstream");
    }

    @Test
    void 本站页面发起的切换_放行() {
        String cookie = client.login("dual_admin");
        Reply reply = client.postJson(SWITCH, cookie, "{\"portal\":\"downstream\"}",
                Map.of("Sec-Fetch-Site", "same-origin", "Origin", client.base()));
        assertThat(reply.status()).isEqualTo(200);
        Reply byOrigin = client.postJson(SWITCH, cookie, "{\"portal\":\"downstream\"}",
                Map.of("Origin", client.base()));
        assertThat(byOrigin.status()).isEqualTo(200);
        assertDenied(client.postJson(SWITCH, cookie, "{\"portal\":\"downstream\"}",
                Map.of("Origin", "http://127.0.0.1:1")), 403, 1301);
    }
}
