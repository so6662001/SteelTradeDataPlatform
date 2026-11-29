package com.sdp.app.biz.enterprise;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditSide;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 企业管理页的四个接口，在真的应用上走真的 HTTP：真的启动类和 application.yml、替身登录、业务库里正式的五张表。
 * 审计是放在内存里的替身（反复被拒绝，不往正式的审计表里写）。
 *
 * <p>数据是这个测试自己写进正式表的六家企业，企业标识在 H 线专用段的 9538001 到 9538006，名称都以“接口测试”开头；
 * 购买主体和归并关系的标识也在 9538000 到 9538999 里。开头先清一遍、结尾再清一遍，不动别的行，也不依赖种子数据。
 * 列表里可能有别的测试留下的企业，所以看列表都带着“接口测试”这个关键字，或者只断言自己的那几家在不在。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminEnterpriseApiTest {

    private static final String ENTERPRISES = "/api/biz/admin/enterprises";
    private static final String BUYERS = "/api/biz/admin/buyers";
    private static final String COOKIE_NAME = "SDP_STUB_LOGIN";
    private static final ObjectMapper JSON = new ObjectMapper();

    /** 下游，正常，厂家带动。 */
    private static final long TRADER = 9_538_001L;
    /** 下游，运营暂停的，平台运营邀请。 */
    private static final long PAUSED = 9_538_002L;
    /** 只有上游身份，是购买主体 GROUP_BUYER 的本部。 */
    private static final long MILL = 9_538_003L;
    /** 下游，退出冷静期，已生效归并在 GROUP_BUYER 下。 */
    private static final long AFFILIATE = 9_538_004L;
    /** 上游下游两种身份都有，有自己的购买主体，另有一条归并到 GROUP_BUYER 的登记还没复核。 */
    private static final long DUAL = 9_538_005L;
    /** 下游，入驻中，没有入驻来源。 */
    private static final long ONBOARDING = 9_538_006L;
    private static final long GROUP_BUYER = 9_538_103L;
    private static final long DUAL_BUYER = 9_538_105L;
    private static final long ACTIVE_MEMBER = 9_538_201L;
    private static final long PENDING_MEMBER = 9_538_202L;

    /** 六个不该进来的账号：别的平台角色、上游、下游。 */
    private static final List<String> REFUSED = List.of("op_master", "op_quality", "op_finance", "op_auditor",
            "up_admin", "dn_admin");

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate jdbc;

    @Autowired
    private InMemoryAuditLogger audit;

    private String operator;

    /** 一次调用的结果。 */
    private record Reply(int status, JsonNode body, String raw) {

        int code() {
            return body.get("code").asInt();
        }

        JsonNode data() {
            return body.get("data");
        }
    }

    // ---------------------------------------------------------------- 数据

    @BeforeAll
    void insertRows() {
        deleteRows();
        enterprise(TRADER, "接口测试甲钢贸有限公司", false, true, "TRADER", "MILL_REFERRAL", "2026-10-01 09:00:00");
        enterprise(PAUSED, "接口测试乙物资有限公司", false, true, "UNDETERMINED", "PLATFORM_INVITE",
                "2026-10-02 09:00:00");
        enterprise(MILL, "接口测试丙钢铁集团有限公司", true, false, "MANUFACTURER", null, "2026-10-03 09:00:00");
        enterprise(AFFILIATE, "接口测试丁贸易有限公司", false, true, "AFFILIATED_TRADER", "MILL_REFERRAL",
                "2026-10-04 09:00:00");
        enterprise(DUAL, "接口测试戊实业有限公司", true, true, "UNDETERMINED", "SELF_REGISTERED", "2026-10-05 09:00:00");
        enterprise(ONBOARDING, "接口测试己建材有限公司", false, true, "UNDETERMINED", null, "2026-10-06 09:00:00");

        status(TRADER, "NORMAL", 2, null, null, null);
        status(PAUSED, "PAUSED", 3, "OPERATOR", null, null);
        status(AFFILIATE, "EXITING", 3, null, "2026-11-20 10:00:00", "2026-11-27 10:00:00");
        status(DUAL, "NORMAL", 2, null, null, null);
        status(ONBOARDING, "ONBOARDING", 1, null, null, null);

        buyer(GROUP_BUYER, "GROUP", "接口测试丙钢铁集团有限公司", MILL);
        buyer(DUAL_BUYER, "SINGLE", "接口测试戊实业有限公司", DUAL);
        member(ACTIVE_MEMBER, GROUP_BUYER, AFFILIATE, "AFFILIATED_TRADER", "EQUITY", "ACTIVE", "2026-11-01 08:00:00");
        member(PENDING_MEMBER, GROUP_BUYER, DUAL, "AFFILIATED_MILL", "SAME_CONTROLLER", "PENDING_REVIEW",
                "2026-11-02 08:00:00");
    }

    @AfterAll
    void deleteRows() {
        jdbc.update("DELETE FROM buyer_member WHERE member_id BETWEEN 9538000 AND 9538999");
        jdbc.update("DELETE FROM buyer WHERE buyer_id BETWEEN 9538000 AND 9538999");
        jdbc.update("DELETE FROM enterprise_downstream_status WHERE enterprise_id BETWEEN 9538000 AND 9538999");
        jdbc.update("DELETE FROM enterprise WHERE enterprise_id BETWEEN 9538000 AND 9538999");
    }

    private void enterprise(long id, String name, boolean upstream, boolean downstream, String type, String source,
            String joinedAt) {
        jdbc.update("INSERT INTO enterprise (enterprise_id, name, credit_code, upstream_identity, downstream_identity, "
                + "enterprise_type, source, joined_at, certified_at, cert_synced_at, profile_version, created_at, "
                + "updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, '2026-09-15 12:00:00', ?, 1, ?, ?)", id, name,
                String.format("91T%015d", id), upstream ? 1 : 0, downstream ? 1 : 0, type, source, joinedAt, joinedAt,
                joinedAt, joinedAt);
    }

    private void status(long id, String status, int version, String pausedBy, String exitRequestedAt,
            String coolingOffEndsAt) {
        jdbc.update("INSERT INTO enterprise_downstream_status (enterprise_id, status, status_version, "
                + "status_changed_at, paused_by, exit_requested_at, cooling_off_ends_at, created_at, updated_at) "
                + "VALUES (?, ?, ?, '2026-11-20 10:00:00', ?, ?, ?, '2026-10-01 09:00:00', '2026-11-20 10:00:00')",
                id, status, version, pausedBy, exitRequestedAt, coolingOffEndsAt);
    }

    private void buyer(long buyerId, String type, String name, long principal) {
        jdbc.update("INSERT INTO buyer (buyer_id, buyer_type, name, principal_enterprise_id, status, version, "
                + "created_at, updated_at) VALUES (?, ?, ?, ?, 'ACTIVE', 1, '2026-10-03 09:00:00', "
                + "'2026-10-03 09:00:00')", buyerId, type, name, principal);
    }

    private void member(long memberId, long buyerId, long enterpriseId, String role, String basis, String status,
            String registeredAt) {
        jdbc.update("INSERT INTO buyer_member (member_id, buyer_id, enterprise_id, member_role, basis, status, "
                + "open_marker, registered_by, registered_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, 1, 9100031, ?, ?)",
                memberId, buyerId, enterpriseId, role, basis, status, registeredAt, registeredAt);
    }

    @BeforeEach
    void setUp() {
        operator = login("op_operator");
        audit.clear();
    }

    // ---------------------------------------------------------------- 当浏览器用

    private String login(String account) {
        HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(base() + "/stub/identity/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "account=" + URLEncoder.encode(account, StandardCharsets.UTF_8) + "&redirect=%2F")), null);
        assertThat(response.statusCode()).as("以 %s 登录", account).isEqualTo(303);
        String setCookie = response.headers().firstValue("Set-Cookie").orElseThrow();
        return setCookie.substring(COOKIE_NAME.length() + 1, setCookie.indexOf(';'));
    }

    private String base() {
        return "http://127.0.0.1:" + port;
    }

    private Reply get(String path, String cookie) {
        return get(path, cookie, Map.of());
    }

    private Reply get(String path, String cookie, Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base() + path)).GET();
        headers.forEach(request::header);
        HttpResponse<String> response = send(request, cookie);
        try {
            return new Reply(response.statusCode(), JSON.readTree(response.body()), response.body());
        } catch (IOException e) {
            throw new IllegalStateException("响应不是 JSON：" + response.body(), e);
        }
    }

    private HttpResponse<String> send(HttpRequest.Builder request, String cookie) {
        if (cookie != null) {
            request.header("Cookie", COOKIE_NAME + "=" + cookie);
        }
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        Iterator<String> iterator = object.fieldNames();
        iterator.forEachRemaining(names::add);
        return names;
    }

    private static List<String> texts(JsonNode array, String field) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(field == null ? node.asText() : node.get(field).asText()));
        return values;
    }

    private static JsonNode itemOf(JsonNode items, String idField, long id) {
        for (JsonNode item : items) {
            if (item.get(idField).asText().equals(Long.toString(id))) {
                return item;
            }
        }
        throw new AssertionError("列表里没有 " + id + "：" + items);
    }

    private static void assertDenied(Reply reply, int httpStatus, int code) {
        assertThat(reply.status()).isEqualTo(httpStatus);
        assertThat(reply.code()).isEqualTo(code);
        assertThat(reply.data().isNull()).isTrue();
        assertThat(fieldNames(reply.body())).containsExactly("code", "message", "requestId", "data");
        // 被拒绝的响应里不能带出任何一家企业的资料
        assertThat(reply.raw()).doesNotContain("接口测试").doesNotContain("9538");
    }

    private Reply ok(String path) {
        Reply reply = get(path, operator);
        assertThat(reply.status()).as(path + " → " + reply.raw()).isEqualTo(200);
        assertThat(reply.code()).isZero();
        assertThat(fieldNames(reply.body())).containsExactly("code", "message", "requestId", "data");
        return reply;
    }

    private List<String> fourPaths() {
        return List.of(ENTERPRISES + "?keyword=" + encoded("接口测试"), ENTERPRISES + "/" + TRADER, BUYERS,
                BUYERS + "/" + GROUP_BUYER);
    }

    // ---------------------------------------------------------------- 权限：正反两面

    @Test
    void 没有登录_四个接口都是1101_不留查询审计() {
        for (String path : fourPaths()) {
            assertDenied(get(path, null), 401, 1101);
            assertDenied(get(path, "v1.b3Bfb3BlcmF0b3I.AAAA"), 401, 1101);
        }
        assertThat(audit.of(AuditAction.DATA_QUERY)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"op_master", "op_quality", "op_finance", "op_auditor", "up_admin", "up_analyst",
            "dn_admin", "dn_readonly", "dual_admin", "op_conflict", "no_identity"})
    void 没有企业管理查看权限的人_四个接口都是1102_不留查询审计(String account) {
        String cookie = login(account);
        for (String path : fourPaths()) {
            assertDenied(get(path, cookie), 403, 1102);
        }
        assertThat(audit.of(AuditAction.DATA_QUERY)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"op_operator", "op_super"})
    void 平台运营和超级管理员_四个接口都能看(String account) {
        String cookie = login(account);
        for (String path : fourPaths()) {
            Reply reply = get(path, cookie);
            assertThat(reply.status()).as(account + " " + path).isEqualTo(200);
            assertThat(reply.code()).isZero();
        }
    }

    @Test
    void 上游的人任何情况下看不到单家下游企业_双身份的人切到哪一端都不行() {
        // 上游厂家端的每个角色；自己就是这家企业所归并集团的人也不行（这里用种子厂家，结论一样：这组接口只认平台运营后台）
        for (String account : List.of("up_admin", "up_analyst", "up_readonly", "up_finance", "up_channel",
                "up2_admin", "dual_admin")) {
            String cookie = login(account);
            assertDenied(get(ENTERPRISES, cookie), 403, 1102);
            assertDenied(get(ENTERPRISES + "?keyword=" + TRADER, cookie), 403, 1102);
            assertDenied(get(ENTERPRISES + "/" + TRADER, cookie), 403, 1102);
            assertDenied(get(ENTERPRISES + "/" + AFFILIATE, cookie), 403, 1102);
            assertDenied(get(BUYERS + "/" + GROUP_BUYER, cookie), 403, 1102);
        }
    }

    @Test
    void 请求里自己带的企业标识_用户标识_角色不起作用_身份只取自登录态() {
        Map<String, String> forged = Map.of("X-Enterprise-Id", Long.toString(TRADER), "X-User-Id", "9100036",
                "X-Roles", "OP_SUPER", "X-Role", "OP_SUPER");
        String query = "enterpriseId=" + TRADER + "&userId=9100036&role=OP_SUPER&roles=OP_SUPER&portal=admin";
        for (String account : REFUSED) {
            String cookie = login(account);
            assertDenied(get(ENTERPRISES + "?" + query, cookie, forged), 403, 1102);
            assertDenied(get(ENTERPRISES + "/" + TRADER + "?" + query, cookie, forged), 403, 1102);
            assertDenied(get(BUYERS + "/" + GROUP_BUYER + "?" + query, cookie, forged), 403, 1102);
        }
        assertThat(audit.of(AuditAction.DATA_QUERY)).isEmpty();

        // 有权限的人带上这些也只是被忽略：留痕里的人还是登录的那个人，看的还是地址里的那家企业
        Reply reply = get(ENTERPRISES + "/" + TRADER + "?enterpriseId=" + PAUSED + "&userId=1", operator,
                Map.of("X-User-Id", "1", "X-Enterprise-Id", Long.toString(PAUSED)));
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.data().get("enterpriseId").asText()).isEqualTo(Long.toString(TRADER));
        Row row = audit.of(AuditAction.DATA_QUERY).get(0);
        assertThat(row.actor().userId()).isNotEqualTo(1L);
        assertThat(row.actor().name()).isEqualTo("op_operator");
        assertThat(row.event().targetEnterpriseId()).isEqualTo(TRADER);
    }

    // ---------------------------------------------------------------- 下游企业列表

    @Test
    void 下游企业列表_按名称开头找_字段和契约一致_只有上游身份的不在里面() {
        JsonNode data = ok(ENTERPRISES + "?keyword=" + encoded("接口测试")).data();

        assertThat(fieldNames(data)).containsExactly("items");
        // 丙只有上游身份，不是下游企业
        assertThat(texts(data.get("items"), "enterpriseId")).containsExactlyInAnyOrder(Long.toString(TRADER),
                Long.toString(PAUSED), Long.toString(AFFILIATE), Long.toString(DUAL), Long.toString(ONBOARDING));
        assertThat(texts(data.get("items"), "name")).isSorted().doesNotContain("接口测试丙钢铁集团有限公司");

        JsonNode trader = itemOf(data.get("items"), "enterpriseId", TRADER);
        assertThat(fieldNames(trader)).containsExactly("enterpriseId", "name", "sectorStatus", "statusChangedAt",
                "joinedAt", "source", "enterpriseType", "identities");
        assertThat(trader.get("enterpriseId").isTextual()).as("标识是字符串").isTrue();
        assertThat(trader.get("name").asText()).isEqualTo("接口测试甲钢贸有限公司");
        assertThat(trader.get("sectorStatus").asText()).isEqualTo("NORMAL");
        assertThat(trader.get("statusChangedAt").asText()).isEqualTo("2026-11-20T10:00:00+08:00");
        assertThat(trader.get("joinedAt").asText()).isEqualTo("2026-10-01T09:00:00+08:00");
        assertThat(trader.get("source").asText()).isEqualTo("MILL_REFERRAL");
        assertThat(trader.get("enterpriseType").asText()).isEqualTo("TRADER");
        assertThat(texts(trader.get("identities"), null)).containsExactly("DOWNSTREAM");

        // 已生效归并的带关联集团；登记了还没复核的不算归并，不带
        JsonNode affiliate = itemOf(data.get("items"), "enterpriseId", AFFILIATE);
        assertThat(fieldNames(affiliate.get("group"))).containsExactly("buyerId", "name");
        assertThat(affiliate.get("group").get("buyerId").asText()).isEqualTo(Long.toString(GROUP_BUYER));
        assertThat(affiliate.get("group").get("name").asText()).isEqualTo("接口测试丙钢铁集团有限公司");
        JsonNode dual = itemOf(data.get("items"), "enterpriseId", DUAL);
        assertThat(dual.has("group")).isFalse();
        assertThat(texts(dual.get("identities"), null)).containsExactly("UPSTREAM", "DOWNSTREAM");
        // 没有入驻来源的不返回这个字段
        assertThat(itemOf(data.get("items"), "enterpriseId", ONBOARDING).has("source")).isFalse();
    }

    @Test
    void 下游企业列表_只有资料和状态_没有统一社会信用代码_没有任何销量库存价格() {
        String raw = ok(ENTERPRISES + "?keyword=" + encoded("接口测试")).raw();
        assertThat(raw).doesNotContain("91T0").doesNotContain("creditCode").doesNotContain("sales")
                .doesNotContain("stock").doesNotContain("price").doesNotContain("amount");
    }

    @Test
    void 下游企业列表_筛状态_筛来源_按企业标识找() {
        JsonNode paused = ok(ENTERPRISES + "?keyword=" + encoded("接口测试") + "&status=PAUSED").data();
        assertThat(texts(paused.get("items"), "enterpriseId")).containsExactly(Long.toString(PAUSED));

        JsonNode referred = ok(ENTERPRISES + "?keyword=" + encoded("接口测试") + "&source=MILL_REFERRAL").data();
        assertThat(texts(referred.get("items"), "enterpriseId")).containsExactly(Long.toString(AFFILIATE),
                Long.toString(TRADER));

        JsonNode both = ok(ENTERPRISES + "?keyword=" + encoded("接口测试") + "&source=MILL_REFERRAL&status=EXITING")
                .data();
        assertThat(texts(both.get("items"), "enterpriseId")).containsExactly(Long.toString(AFFILIATE));

        JsonNode byId = ok(ENTERPRISES + "?keyword=" + PAUSED).data();
        assertThat(texts(byId.get("items"), "enterpriseId")).containsExactly(Long.toString(PAUSED));
        assertThat(byId.has("nextCursor")).isFalse();
        // 按标识找只有上游身份的企业：不是下游企业，找不到
        assertThat(ok(ENTERPRISES + "?keyword=" + MILL).data().get("items")).isEmpty();
        // 名称是按开头找，不是“包含”
        assertThat(ok(ENTERPRISES + "?keyword=" + encoded("甲钢贸")).data().get("items")).isEmpty();
    }

    @Test
    void 下游企业列表_顺着游标一页一页翻_不重不漏_翻到头没有下一页() {
        List<String> collected = new ArrayList<>();
        String path = ENTERPRISES + "?keyword=" + encoded("接口测试") + "&pageSize=2";
        String cursor = null;
        int requests = 0;
        do {
            JsonNode data = ok(cursor == null ? path : path + "&cursor=" + encoded(cursor)).data();
            assertThat(data.get("items").size()).isLessThanOrEqualTo(2);
            collected.addAll(texts(data.get("items"), "enterpriseId"));
            cursor = data.has("nextCursor") ? data.get("nextCursor").asText() : null;
            requests++;
        } while (cursor != null && requests < 10);

        assertThat(cursor).as("翻到头了").isNull();
        // 按名称排（库里按字的编码比）：丁、乙、己、戊、甲
        assertThat(collected).containsExactly(Long.toString(AFFILIATE), Long.toString(PAUSED),
                Long.toString(ONBOARDING), Long.toString(DUAL), Long.toString(TRADER));
    }

    @Test
    void 下游企业列表_不带关键字_按企业标识从大到小_筛状态能找到自己的那一家() {
        // 库里可能有别的企业：只看顺序，和自己那一家在不在
        List<Long> ids = new ArrayList<>();
        String path = ENTERPRISES + "?status=EXITING&pageSize=100";
        String cursor = null;
        int requests = 0;
        do {
            JsonNode data = ok(cursor == null ? path : path + "&cursor=" + encoded(cursor)).data();
            data.get("items").forEach(item -> {
                assertThat(item.get("sectorStatus").asText()).isEqualTo("EXITING");
                ids.add(item.get("enterpriseId").asLong());
            });
            cursor = data.has("nextCursor") ? data.get("nextCursor").asText() : null;
            requests++;
        } while (cursor != null && requests < 50 && !ids.contains(AFFILIATE));

        assertThat(ids).contains(AFFILIATE);
        assertThat(ids).isSortedAccordingTo((a, b) -> Long.compare(b, a));
        // 不传 pageSize 是一页 20 家
        assertThat(ok(ENTERPRISES).data().get("items").size()).isBetween(5, 20);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "?pageSize=0", "?pageSize=101", "?pageSize=abc", "?pageSize=-1", "?status=WHATEVER", "?status=normal",
            "?source=FRIEND", "?cursor=not-a-cursor", "?cursor=MTIz&keyword=%E6%8E%A5%E5%8F%A3"})
    void 下游企业列表_参数不对_一律2003(String query) {
        Reply reply = get(ENTERPRISES + query, operator);
        assertThat(reply.status()).as(query + " → " + reply.raw()).isEqualTo(400);
        assertThat(reply.code()).isEqualTo(2003);
        assertThat(reply.data().isNull()).isTrue();
    }

    @Test
    void 关键字最长64个字符_再长按参数错误拒绝_不截断() {
        assertThat(ok(ENTERPRISES + "?keyword=" + encoded("接口测试".repeat(16))).data().get("items")).isEmpty();
        Reply reply = get(ENTERPRISES + "?keyword=" + encoded("接口测试".repeat(16) + "甲"), operator);
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.code()).isEqualTo(2003);
    }

    @Test
    void 按名称找得到的游标拿去翻不带关键字的列表_按参数错误拒绝() {
        String nameCursor = ok(ENTERPRISES + "?keyword=" + encoded("接口测试") + "&pageSize=1").data()
                .get("nextCursor").asText();
        Reply reply = get(ENTERPRISES + "?cursor=" + encoded(nameCursor), operator);
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.code()).isEqualTo(2003);
    }

    // ---------------------------------------------------------------- 下游企业详情

    @Test
    void 下游企业详情_字段和契约一致_信用代码只给掩码_留一条查询审计_被操作企业是这家企业() {
        JsonNode data = ok(ENTERPRISES + "/" + AFFILIATE).data();

        assertThat(fieldNames(data)).containsExactly("enterpriseId", "name", "creditCodeMasked", "sectorStatus",
                "statusVersion", "statusChangedAt", "uploadAccepted", "exitRequestedAt", "coolingOffEndsAt",
                "joinedAt", "certifiedAt", "source", "enterpriseType", "identities", "affiliation");
        assertThat(data.get("enterpriseId").asText()).isEqualTo(Long.toString(AFFILIATE));
        assertThat(data.get("name").asText()).isEqualTo("接口测试丁贸易有限公司");
        assertThat(data.get("creditCodeMasked").asText()).isEqualTo("91T0**********8004");
        assertThat(data.get("sectorStatus").asText()).isEqualTo("EXITING");
        assertThat(data.get("statusVersion").asInt()).isEqualTo(3);
        assertThat(data.get("uploadAccepted").asBoolean()).as("退出冷静期接口拒收").isFalse();
        assertThat(data.get("exitRequestedAt").asText()).isEqualTo("2026-11-20T10:00:00+08:00");
        assertThat(data.get("coolingOffEndsAt").asText()).isEqualTo("2026-11-27T10:00:00+08:00");
        assertThat(data.get("joinedAt").asText()).isEqualTo("2026-10-04T09:00:00+08:00");
        assertThat(data.get("certifiedAt").asText()).isEqualTo("2026-09-15T12:00:00+08:00");
        assertThat(data.get("enterpriseType").asText()).isEqualTo("AFFILIATED_TRADER");
        JsonNode affiliation = data.get("affiliation");
        assertThat(fieldNames(affiliation)).containsExactly("memberId", "buyerId", "buyerName", "role", "basis",
                "status", "registeredAt");
        assertThat(affiliation.get("memberId").asText()).isEqualTo(Long.toString(ACTIVE_MEMBER));
        assertThat(affiliation.get("buyerId").asText()).isEqualTo(Long.toString(GROUP_BUYER));
        assertThat(affiliation.get("buyerName").asText()).isEqualTo("接口测试丙钢铁集团有限公司");
        assertThat(affiliation.get("role").asText()).isEqualTo("AFFILIATED_TRADER");
        assertThat(affiliation.get("basis").asText()).isEqualTo("EQUITY");
        assertThat(affiliation.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(affiliation.get("registeredAt").asText()).isEqualTo("2026-11-01T08:00:00+08:00");

        List<Row> rows = audit.of(AuditAction.DATA_QUERY);
        assertThat(rows).hasSize(1);
        Row row = rows.get(0);
        assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(AFFILIATE);
        assertThat(row.event().objectType()).isEqualTo("ENTERPRISE");
        assertThat(row.event().objectId()).isEqualTo(Long.toString(AFFILIATE));
        assertThat(row.actor().type()).isEqualTo(AuditActorType.USER);
        assertThat(row.actor().side()).isEqualTo(AuditSide.PLATFORM);
        assertThat(row.actor().name()).isEqualTo("op_operator");
        assertThat(row.actor().roles()).containsExactly("OP_OPERATOR");
        // 留痕里不带企业名称和统一社会信用代码
        assertThat(row.text()).doesNotContain("接口测试").doesNotContain("91T0");
    }

    @Test
    void 下游企业详情_完整的信用代码不出接口() {
        for (long id : List.of(TRADER, PAUSED, AFFILIATE, DUAL, ONBOARDING)) {
            String raw = ok(ENTERPRISES + "/" + id).raw();
            assertThat(raw).doesNotContain(String.format("91T%015d", id)).doesNotContain("\"creditCode\"");
        }
    }

    @Test
    void 下游企业详情_运营暂停的带是谁暂停的_没有的字段不返回_待复核的归并关系也带出来() {
        JsonNode paused = ok(ENTERPRISES + "/" + PAUSED).data();
        assertThat(paused.get("sectorStatus").asText()).isEqualTo("PAUSED");
        assertThat(paused.get("pausedBy").asText()).isEqualTo("OPERATOR");
        assertThat(paused.get("uploadAccepted").asBoolean()).isFalse();
        assertThat(paused.has("exitRequestedAt")).isFalse();
        assertThat(paused.has("coolingOffEndsAt")).isFalse();
        assertThat(paused.has("affiliation")).isFalse();

        JsonNode onboarding = ok(ENTERPRISES + "/" + ONBOARDING).data();
        assertThat(onboarding.get("sectorStatus").asText()).isEqualTo("ONBOARDING");
        assertThat(onboarding.get("statusVersion").asInt()).isEqualTo(1);
        assertThat(onboarding.get("uploadAccepted").asBoolean()).isTrue();
        assertThat(onboarding.has("source")).isFalse();
        assertThat(onboarding.has("pausedBy")).isFalse();

        JsonNode dual = ok(ENTERPRISES + "/" + DUAL).data();
        assertThat(texts(dual.get("identities"), null)).containsExactly("UPSTREAM", "DOWNSTREAM");
        assertThat(dual.get("affiliation").get("status").asText()).isEqualTo("PENDING_REVIEW");
        assertThat(dual.get("affiliation").get("role").asText()).isEqualTo("AFFILIATED_MILL");
        assertThat(dual.get("affiliation").get("basis").asText()).isEqualTo("SAME_CONTROLLER");

        assertThat(audit.of(AuditAction.DATA_QUERY)).extracting(row -> row.event().targetEnterpriseId())
                .containsExactly(PAUSED, ONBOARDING, DUAL);
    }

    @Test
    void 下游企业详情_没有这家企业或者它不是下游企业_3660_不留查询审计() {
        for (String id : List.of("9538999", Long.toString(MILL))) {
            Reply reply = get(ENTERPRISES + "/" + id, operator);
            assertThat(reply.status()).isEqualTo(404);
            assertThat(reply.code()).isEqualTo(3660);
            assertThat(reply.data().isNull()).isTrue();
            assertThat(reply.raw()).doesNotContain("接口测试");
        }
        assertThat(audit.of(AuditAction.DATA_QUERY)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "-1", "0", "1.5", "9538001x", "99999999999999999999", "%20"})
    void 详情的标识不是正整数_2003_不查库不留痕(String id) {
        for (String path : List.of(ENTERPRISES + "/" + id, BUYERS + "/" + id)) {
            Reply reply = get(path, operator);
            assertThat(reply.status()).as(path + " → " + reply.raw()).isEqualTo(400);
            assertThat(reply.code()).isEqualTo(2003);
        }
        assertThat(audit.of(AuditAction.DATA_QUERY)).isEmpty();
    }

    // ---------------------------------------------------------------- 购买主体

    @Test
    void 购买主体列表_字段和契约一致_企业数是本部加已生效的关联企业_待复核的不算() {
        JsonNode group = null;
        JsonNode single = null;
        List<Long> ids = new ArrayList<>();
        String path = BUYERS + "?pageSize=100";
        String cursor = null;
        int requests = 0;
        do {
            JsonNode data = ok(cursor == null ? path : path + "&cursor=" + encoded(cursor)).data();
            for (JsonNode item : data.get("items")) {
                ids.add(item.get("buyerId").asLong());
                if (item.get("buyerId").asLong() == GROUP_BUYER) {
                    group = item;
                }
                if (item.get("buyerId").asLong() == DUAL_BUYER) {
                    single = item;
                }
            }
            cursor = data.has("nextCursor") ? data.get("nextCursor").asText() : null;
            requests++;
        } while (cursor != null && requests < 50 && (group == null || single == null));

        assertThat(group).as("自己写的集团在列表里").isNotNull();
        assertThat(single).isNotNull();
        assertThat(ids).as("新建的在前").isSortedAccordingTo((a, b) -> Long.compare(b, a));
        assertThat(fieldNames(group)).containsExactly("buyerId", "name", "buyerType", "principalEnterpriseId",
                "enterpriseCount");
        assertThat(group.get("name").asText()).isEqualTo("接口测试丙钢铁集团有限公司");
        assertThat(group.get("buyerType").asText()).isEqualTo("GROUP");
        assertThat(group.get("principalEnterpriseId").asText()).isEqualTo(Long.toString(MILL));
        assertThat(group.get("enterpriseCount").asInt()).isEqualTo(2);
        assertThat(single.get("buyerType").asText()).isEqualTo("SINGLE");
        assertThat(single.get("enterpriseCount").asInt()).isEqualTo(1);
        // 列表不逐次留痕
        assertThat(audit.of(AuditAction.DATA_QUERY)).isEmpty();
    }

    @Test
    void 购买主体详情_本部在最前_然后已生效的_最后待复核的_留痕的被操作企业是本部企业() {
        JsonNode data = ok(BUYERS + "/" + GROUP_BUYER).data();

        assertThat(fieldNames(data)).containsExactly("buyerId", "name", "buyerType", "principalEnterpriseId",
                "enterpriseCount", "members");
        assertThat(data.get("buyerId").asText()).isEqualTo(Long.toString(GROUP_BUYER));
        assertThat(data.get("buyerType").asText()).isEqualTo("GROUP");
        assertThat(data.get("enterpriseCount").asInt()).isEqualTo(2);
        JsonNode members = data.get("members");
        assertThat(texts(members, "enterpriseId")).containsExactly(Long.toString(MILL), Long.toString(AFFILIATE),
                Long.toString(DUAL));
        assertThat(texts(members, "role")).containsExactly("PRINCIPAL", "AFFILIATED_TRADER", "AFFILIATED_MILL");
        assertThat(texts(members, "status")).containsExactly("ACTIVE", "ACTIVE", "PENDING_REVIEW");

        JsonNode principal = members.get(0);
        assertThat(fieldNames(principal)).containsExactly("enterpriseId", "name", "role", "status", "identities");
        assertThat(principal.get("name").asText()).isEqualTo("接口测试丙钢铁集团有限公司");
        assertThat(texts(principal.get("identities"), null)).containsExactly("UPSTREAM");
        JsonNode affiliate = members.get(1);
        assertThat(fieldNames(affiliate)).containsExactly("enterpriseId", "name", "role", "status", "identities",
                "memberId", "basis", "registeredAt");
        assertThat(affiliate.get("name").asText()).isEqualTo("接口测试丁贸易有限公司");
        assertThat(affiliate.get("memberId").asText()).isEqualTo(Long.toString(ACTIVE_MEMBER));
        assertThat(affiliate.get("basis").asText()).isEqualTo("EQUITY");
        assertThat(affiliate.get("registeredAt").asText()).isEqualTo("2026-11-01T08:00:00+08:00");
        assertThat(texts(affiliate.get("identities"), null)).containsExactly("DOWNSTREAM");
        assertThat(members.get(2).get("memberId").asText()).isEqualTo(Long.toString(PENDING_MEMBER));

        List<Row> rows = audit.of(AuditAction.DATA_QUERY);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).event().targetEnterpriseId()).isEqualTo(MILL);
        assertThat(rows.get(0).event().objectType()).isEqualTo("BUYER");
        assertThat(rows.get(0).event().objectId()).isEqualTo(Long.toString(GROUP_BUYER));
        assertThat(rows.get(0).text()).doesNotContain("接口测试");
    }

    @Test
    void 购买主体详情_没有这个购买主体_3670_不留查询审计() {
        Reply reply = get(BUYERS + "/9538999", operator);
        assertThat(reply.status()).isEqualTo(404);
        assertThat(reply.code()).isEqualTo(3670);
        assertThat(audit.of(AuditAction.DATA_QUERY)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"?pageSize=0", "?pageSize=101", "?pageSize=x", "?cursor=not-a-cursor"})
    void 购买主体列表_参数不对_一律2003(String query) {
        Reply reply = get(BUYERS + query, operator);
        assertThat(reply.status()).as(query + " → " + reply.raw()).isEqualTo(400);
        assertThat(reply.code()).isEqualTo(2003);
    }

    // ---------------------------------------------------------------- 留痕写不进去

    @Test
    void 留痕写不进去_详情不给看() {
        audit.failWrites(true);
        try {
            for (String path : List.of(ENTERPRISES + "/" + TRADER, BUYERS + "/" + GROUP_BUYER)) {
                Reply reply = get(path, operator);
                assertThat(reply.status()).as(path + " → " + reply.raw()).isGreaterThanOrEqualTo(500);
                assertThat(reply.code()).isNotZero();
                assertThat(reply.data().isNull()).isTrue();
                assertThat(reply.raw()).doesNotContain("接口测试");
            }
        } finally {
            audit.failWrites(false);
        }
    }

    @Test
    void 这组接口只有查询_改不了任何东西() {
        for (String method : List.of("POST", "PUT", "DELETE", "PATCH")) {
            for (String path : List.of(ENTERPRISES, ENTERPRISES + "/" + TRADER, BUYERS, BUYERS + "/" + GROUP_BUYER)) {
                HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(base() + path))
                        .header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString("{}")), operator);
                assertThat(response.statusCode()).as(method + " " + path).isIn(403, 404, 405);
            }
        }
        assertThat(jdbc.queryForObject("SELECT status FROM enterprise_downstream_status WHERE enterprise_id = ?",
                String.class, TRADER)).isEqualTo("NORMAL");
    }
}
