package com.sdp.app.gateway.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCallLogCodec;
import com.sdp.app.gateway.it.GatewayItData.App;
import com.sdp.app.gateway.it.ItHttp.Reply;
import com.sdp.common.mq.MqDelivery;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 把网关真的起起来，用它自己的只读账号连测试环境的 TiDB，连真的 Redis 和 RocketMQ，从 HTTP 一路走到消息队列。
 * 每一种拒绝各走一遍，错误码和 HTTP 状态对照原型“接口文档”页的错误码表。
 *
 * <p>往共用环境里放的东西：企业 9635100 至 9635199 的应用、密钥、板块状态、配额（一共几十行）；
 * Redis 里 it:gw:api:随机串: 下面的键；三个 IT_GW_API_ 开头的主题。结束时都删掉。
 *
 * <p>应用和企业状态的本地缓存在这里关掉了（间隔设成 0），库里一改马上看得到；缓存本身的行为由 OpenApiFilterTest、
 * CredentialCacheTest 用能拨的钟来查，这里只查一件事：缓存是按版本号失效的。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "sdp.gateway.credential-check-interval=0ms",
    "sdp.gateway.enterprise-cache-ttl=0ms",
    "sdp.gateway.call-log.flush-interval=100ms"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(ItOpenController.class)
class GatewayOpenApiIT {

    private static final long FIRST = 9_635_100L;
    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(FIRST);
    private static final String PING = "/openapi/v1/ping";
    private static final String UPLOAD = "/openapi/v1/it/upload";
    private static final String QUERY = "/openapi/v1/it/query";

    private static GatewayItStack stack;

    @LocalServerPort
    private int port;

    @Autowired
    private ItOpenController controller;

    @BeforeAll
    static void prepare() {
        stack = new GatewayItStack("API", FIRST, FIRST + 99);
    }

    @AfterAll
    static void cleanUp() {
        if (stack != null) {
            try {
                stack.data().deleteOwnRows();
                assertThat(stack.data().ownRows()).as("测试企业的行删干净了").isZero();
            } finally {
                stack.close();
            }
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        stack.register(registry);
    }

    // ------------------------------------------------------------------ 辅助

    /** 一家状态正常的新企业。每个测试用自己的企业，限流、幂等互不影响。 */
    private static long enterprise() {
        long enterpriseId = NEXT_ENTERPRISE.getAndIncrement();
        stack.data().status(enterpriseId, "NORMAL");
        return enterpriseId;
    }

    private static App app(AccessEnv env) {
        return stack.data().app(enterprise(), env);
    }

    private static String newNonce() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 24);
    }

    private static byte[] rows(int count) {
        StringBuilder json = new StringBuilder("{\"rows\":[");
        for (int i = 0; i < count; i++) {
            json.append(i == 0 ? "" : ",").append("{\"lineNo\":").append(i + 1).append('}');
        }
        return json.append("]}").toString().getBytes(StandardCharsets.UTF_8);
    }

    /** 一次请求。默认各项都对，测试里只改要测的那一项。 */
    private final class Req {
        private final App app;
        private final String method;
        private final String path;
        private byte[] body;
        private long timestamp = System.currentTimeMillis();
        private String nonce = newNonce();
        private String host;
        private boolean chunked;
        private final Map<String, String> extra = new LinkedHashMap<>();

        Req(App app, String method, String path) {
            this.app = app;
            this.method = method;
            this.path = path;
            this.host = app.env() == AccessEnv.SANDBOX ? GatewayItStack.SANDBOX_HOST : GatewayItStack.PROD_HOST;
        }

        Req body(byte[] value) {
            this.body = value;
            return this;
        }

        Req timestamp(long value) {
            this.timestamp = value;
            return this;
        }

        Req nonce(String value) {
            this.nonce = value;
            return this;
        }

        Req host(String value) {
            this.host = value;
            return this;
        }

        Req chunked() {
            this.chunked = true;
            return this;
        }

        Req batch(String idempotencyKey) {
            return header("X-Idempotency-Key", idempotencyKey);
        }

        Req header(String name, String value) {
            extra.put(name, value);
            return this;
        }

        Reply send() {
            Map<String, String> headers = new LinkedHashMap<>(app.sign(method, path, body, timestamp, nonce));
            headers.put("Host", host);
            headers.putAll(extra);
            return ItHttp.send(port, method, path, headers, body, chunked);
        }
    }

    private Req ping(App app) {
        return new Req(app, "GET", PING);
    }

    private Req upload(App app, int rowCount) {
        return new Req(app, "POST", UPLOAD).body(rows(rowCount)).batch("B-" + newNonce());
    }

    private Req query(App app) {
        return new Req(app, "POST", QUERY).body("{}".getBytes(StandardCharsets.UTF_8));
    }

    private static void assertRejected(Reply reply, int httpStatus, int code, String message) {
        JsonNode body = reply.json();
        assertThat(body.path("code").asInt()).as(reply.text()).isEqualTo(code);
        assertThat(reply.status()).as(reply.text()).isEqualTo(httpStatus);
        assertThat(body.path("message").asText()).startsWith(message);
        assertThat(body.size()).as("统一结构正好四个字段").isEqualTo(4);
        assertThat(body.get("data").isNull()).isTrue();
        assertThat(body.get("requestId").asText()).matches("req-[0-9a-f]{16}").isEqualTo(reply.header("X-Request-Id"));
        assertThat(reply.header("Content-Type")).startsWith("application/json");
    }

    private static void assertOk(Reply reply) {
        assertThat(reply.code()).as(reply.text()).isZero();
        assertThat(reply.status()).isIn(200, 202);
    }

    // ------------------------------------------------------------------ 通过

    @Test
    void 连通性检查_各项都对_返回调用方是谁和平台时间() {
        App app = app(AccessEnv.PROD);

        Reply reply = ping(app).send();

        assertThat(reply.status()).as(reply.text()).isEqualTo(200);
        JsonNode body = reply.json();
        assertThat(body.get("code").asInt()).isZero();
        assertThat(body.get("requestId").asText()).matches("req-[0-9a-f]{16}").isEqualTo(reply.header("X-Request-Id"));
        JsonNode data = body.get("data");
        assertThat(data.size()).isEqualTo(4);
        assertThat(data.get("appKey").asText()).isEqualTo(app.appKey());
        assertThat(data.get("sourceSystem").asText()).isEqualTo(app.sourceSystem());
        assertThat(data.get("env").asText()).isEqualTo("PROD");
        OffsetDateTime serverTime = OffsetDateTime.parse(data.get("serverTime").asText());
        assertThat(serverTime.getOffset().getTotalSeconds()).as("东八区").isEqualTo(8 * 3600);
        assertThat(Duration.between(serverTime, OffsetDateTime.now()).abs()).isLessThan(Duration.ofSeconds(30));
        assertThat(reply.text()).doesNotContain(app.secret());
    }

    @Test
    void 带查询串和路径变量的接口_验签用的是对方发来的原样() {
        App app = app(AccessEnv.PROD);

        Reply reply = new Req(app, "GET", "/openapi/v1/it/items/42?b=2&a=%E9%92%A2").send();

        assertOk(reply);
        assertThat(reply.json().at("/data/id").asLong()).isEqualTo(42);
    }

    // ------------------------------------------------------------------ 1001

    @Test
    void 应用标识库里没有_1001() {
        App app = app(AccessEnv.PROD);
        assertRejected(ping(app).header("X-App-Key", "hy00000000000000").send(), 401, 1001, "密钥无效或应用已停用");
    }

    @Test
    void 应用已停用_1001_启用以后恢复_网关的缓存是按版本号失效的() {
        App app = app(AccessEnv.PROD);
        assertOk(ping(app).send());

        stack.data().appStatus(app, "DISABLED");
        assertRejected(ping(app).send(), 401, 1001, "密钥无效或应用已停用");

        stack.data().appStatus(app, "ENABLED");
        assertOk(ping(app).send());

        // 只改状态、不动版本号：网关只核对版本号，看不到这次改动，用的还是缓存里的那一份
        stack.data().appStatusWithoutVersionBump(app, "DISABLED");
        assertOk(ping(app).send());
        stack.data().appStatus(app, "DISABLED");
        assertRejected(ping(app).send(), 401, 1001, "密钥无效或应用已停用");
    }

    @Test
    void 密钥过了有效期_1001() {
        App app = stack.data().app(enterprise(), AccessEnv.PROD, LocalDateTime.now().minusMinutes(1));
        assertRejected(ping(app).send(), 401, 1001, "密钥无效或应用已停用");
    }

    @Test
    void 沙箱的应用打到正式地址_正式的应用打到沙箱地址_都是1001() {
        App prod = app(AccessEnv.PROD);
        App sandbox = app(AccessEnv.SANDBOX);

        assertRejected(ping(sandbox).host(GatewayItStack.PROD_HOST).send(), 401, 1001, "密钥无效或应用已停用");
        assertRejected(ping(prod).host(GatewayItStack.SANDBOX_HOST).send(), 401, 1001, "密钥无效或应用已停用");
        assertRejected(ping(prod).host(GatewayItStack.SANDBOX_HOST + ":" + port).send(), 401, 1001, "密钥无效");

        Reply ok = ping(sandbox).host(GatewayItStack.SANDBOX_HOST + ":" + port).send();
        assertOk(ok);
        assertThat(ok.json().at("/data/env").asText()).isEqualTo("SANDBOX");
        assertOk(ping(prod).host("127.0.0.1:" + port).send());
    }

    // ------------------------------------------------------------------ 1002

    @Test
    void 签名不对_1002_请求体签完以后被改了也是() {
        App app = app(AccessEnv.PROD);
        App other = app(AccessEnv.PROD);

        assertRejected(ping(app).header("X-Signature", "0".repeat(64)).send(), 401, 1002, "签名错误");
        // 用别的应用的密钥签
        Map<String, String> forged = other.sign("GET", PING, null, System.currentTimeMillis(), newNonce());
        assertRejected(ping(app).header("X-Timestamp", forged.get("X-Timestamp"))
                .header("X-Nonce", forged.get("X-Nonce")).header("X-Signature", forged.get("X-Signature")).send(),
                401, 1002, "签名错误");
        // 签的是三行，发出去的是四行
        Map<String, String> signed = app.sign("POST", QUERY, rows(3), System.currentTimeMillis(), newNonce());
        assertRejected(ItHttp.send(port, "POST", QUERY, signed, rows(4), false), 401, 1002, "签名错误");
    }

    // ------------------------------------------------------------------ 1003

    @Test
    void 时间戳差了六分钟_1003_差四分钟可以() {
        App app = app(AccessEnv.PROD);
        long now = System.currentTimeMillis();

        assertRejected(ping(app).timestamp(now - 6 * 60_000).send(), 401, 1003, "时间戳过期");
        assertRejected(ping(app).timestamp(now + 6 * 60_000).send(), 401, 1003, "时间戳过期");
        assertOk(ping(app).timestamp(now - 4 * 60_000).send());
        assertOk(ping(app).timestamp(now + 4 * 60_000).send());
    }

    // ------------------------------------------------------------------ 1004

    @Test
    void 随机串用过了_1004_Redis里的键带环境_过期时间是十一分钟() {
        App app = app(AccessEnv.SANDBOX);
        String nonce = newNonce();

        assertOk(ping(app).nonce(nonce).send());
        assertRejected(ping(app).nonce(nonce).send(), 401, 1004, "随机串重复");
        assertOk(ping(app).send());

        String key = stack.redis().prefix() + "nonce:sandbox:" + app.appKey() + ":" + nonce;
        assertThat(stack.redis().keys()).contains(key);
        assertThat(stack.redis().ttlMillis(key)).isBetween(10 * 60_000L, 11 * 60_000L);
    }

    // ------------------------------------------------------------------ 1005

    @Test
    void 开了白名单_来源地址不在里面_1005_在里面可以() {
        App app = app(AccessEnv.PROD);
        stack.data().whitelist(app, "203.0.113.24,198.51.100.0/24");

        assertRejected(ping(app).send(), 403, 1005, "IP 不在白名单");
        // 对方自己写的转发地址不算数
        assertRejected(ping(app).header("X-Forwarded-For", "203.0.113.24").send(), 403, 1005, "IP 不在白名单");

        stack.data().whitelist(app, "203.0.113.24,127.0.0.1");
        assertOk(ping(app).send());
    }

    // ------------------------------------------------------------------ 4001

    @Test
    void 超过限流_4001_带RetryAfter_沙箱和正式的额度分开_连通性检查不算() {
        long enterpriseId = enterprise();
        // 每分钟 120 次：桶里最多两个，半秒补一个
        stack.data().quota(enterpriseId, 120, null);
        App prod = stack.data().app(enterpriseId, AccessEnv.PROD);
        App sandbox = stack.data().app(enterpriseId, AccessEnv.SANDBOX);

        List<Reply> replies = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            replies.add(query(prod).send());
        }

        long accepted = replies.stream().filter(reply -> reply.status() == 200).count();
        // 六次请求前后不到一秒半，最多放行“桶里的两个加上这期间补的两个”
        assertThat(accepted).isBetween(2L, 4L);
        Reply limited = replies.stream().filter(reply -> reply.status() != 200).findFirst().orElseThrow();
        assertRejected(limited, 429, 4001, "调用过于频繁");
        assertThat(limited.header("Retry-After")).isEqualTo("1");

        assertOk(query(sandbox).send());
        assertOk(ping(prod).send());
        assertThat(stack.redis().keys()).contains(stack.redis().prefix() + "rate:prod:" + enterpriseId,
                stack.redis().prefix() + "rate:sandbox:" + enterpriseId);
    }

    // ------------------------------------------------------------------ 幂等键

    @Test
    void 同一个幂等键再来_返回第一次受理的结果_处理方法只进一次_消息队列里只有一条() {
        App app = app(AccessEnv.PROD);
        String batchNo = "B-" + newNonce();
        int before = controller.accepted();

        Reply first = new Req(app, "POST", UPLOAD).body(rows(3)).batch(batchNo).send();
        Reply second = new Req(app, "POST", UPLOAD).body(rows(3)).batch(batchNo).send();
        Reply third = new Req(app, "POST", UPLOAD).body(rows(5)).batch(batchNo).send();

        assertThat(first.status()).as(first.text()).isEqualTo(202);
        assertThat(first.json().at("/data/batchNo").asText()).isEqualTo(batchNo);
        assertThat(first.json().at("/data/rows").asInt()).isEqualTo(3);
        assertThat(first.json().path("message").asText()).isEqualTo("已受理");
        assertThat(second.status()).isEqualTo(202);
        assertThat(second.text()).isEqualTo(first.text());
        assertThat(third.text()).isEqualTo(first.text());
        assertThat(controller.accepted() - before).isEqualTo(1);

        List<MqDelivery> messages = stack.take(stack.ingestTopic(), "IDEM", m -> batchNo.equals(m.key()), 2,
                Duration.ofSeconds(3));
        assertThat(messages).hasSize(1);
        assertThat(stack.redis().ttlMillis(stack.redis().prefix() + "idem:prod:" + app.enterpriseId() + ":"
                + app.appId() + ":POST /it/upload:" + batchNo)).isBetween(23 * 3_600_000L, 24 * 3_600_000L);
    }

    @Test
    void 要幂等键的接口没带_2002() {
        App app = app(AccessEnv.PROD);
        Reply reply = new Req(app, "POST", UPLOAD).body(rows(1)).send();
        assertRejected(reply, 400, 2002, "必填字段缺失");
        assertThat(reply.json().path("message").asText()).contains("X-Idempotency-Key");
    }

    @Test
    void 处理方法自己报的业务错误_也是统一结构_不占幂等键() {
        App app = app(AccessEnv.PROD);
        String batchNo = "B-" + newNonce();

        Reply reply = new Req(app, "POST", "/openapi/v1/it/reject").body(rows(1)).batch(batchNo).send();

        assertRejected(reply, 422, 3003, "超出补传窗口");
        assertThat(stack.redis().keys()).noneMatch(key -> key.endsWith(batchNo));
    }

    // ------------------------------------------------------------------ 2001

    @Test
    void 一千行可以_一千零一行_2001() {
        App app = app(AccessEnv.PROD);

        assertThat(upload(app, 1000).send().status()).isEqualTo(202);
        assertRejected(upload(app, 1001).send(), 413, 2001, "报文超限");
    }

    @Test
    void 运营给这家企业定的单批行数生效() {
        long enterpriseId = enterprise();
        stack.data().quota(enterpriseId, null, 10);
        App app = stack.data().app(enterpriseId, AccessEnv.PROD);

        assertThat(upload(app, 10).send().status()).isEqualTo(202);
        assertRejected(upload(app, 11).send(), 413, 2001, "报文超限");
    }

    @Test
    void 请求体正好五兆可以_多一个字节_2001_对方读得到这个应答() {
        App app = app(AccessEnv.PROD);
        byte[] exact = padded(5 * 1024 * 1024);
        byte[] over = padded(5 * 1024 * 1024 + 1);

        assertThat(new Req(app, "POST", UPLOAD).body(exact).batch("B-" + newNonce()).send().status()).isEqualTo(202);
        assertRejected(new Req(app, "POST", UPLOAD).body(over).batch("B-" + newNonce()).send(), 413, 2001, "报文超限");
        // 不说多长、分块发过来的，超了也拦得住
        assertRejected(new Req(app, "POST", UPLOAD).body(over).batch("B-" + newNonce()).chunked().send(), 413, 2001,
                "报文超限");
        assertThat(new Req(app, "POST", UPLOAD).body(exact).batch("B-" + newNonce()).chunked().send().status())
                .isEqualTo(202);
    }

    @Test
    void 不收数据的接口请求体超过64KB_2001() {
        App app = app(AccessEnv.PROD);
        assertRejected(query(app).body(padded(64 * 1024 + 1)).send(), 413, 2001, "报文超限");
        assertOk(query(app).body(padded(64 * 1024)).send());
    }

    // ------------------------------------------------------------------ 3002

    @Test
    void 企业已暂停_上传是3002_连通性检查和查询照常_恢复以后能传() {
        App app = app(AccessEnv.PROD);
        stack.data().status(app.enterpriseId(), "PAUSED");
        String batchNo = "B-" + newNonce();

        assertRejected(new Req(app, "POST", UPLOAD).body(rows(1)).batch(batchNo).send(), 403, 3002, "企业已暂停上传");
        assertOk(ping(app).send());
        assertOk(query(app).send());

        stack.data().status(app.enterpriseId(), "NORMAL");
        assertThat(new Req(app, "POST", UPLOAD).body(rows(1)).batch(batchNo).send().status())
                .as("被拒的那一次不占批次号").isEqualTo(202);
    }

    @Test
    void 企业在退出冷静期_上传是3002_已退出以后所有开放接口都是3002() {
        App app = app(AccessEnv.PROD);

        stack.data().status(app.enterpriseId(), "EXITING");
        assertRejected(upload(app, 1).send(), 403, 3002, "企业已退出或在退出冷静期");
        assertOk(ping(app).send());

        stack.data().status(app.enterpriseId(), "EXITED");
        assertRejected(upload(app, 1).send(), 403, 3002, "企业已退出或在退出冷静期");
        assertRejected(ping(app).send(), 403, 3002, "企业已退出或在退出冷静期");
        assertRejected(query(app).send(), 403, 3002, "企业已退出或在退出冷静期");
    }

    @Test
    void 企业没有板块状态_3002() {
        App app = app(AccessEnv.PROD);
        stack.data().removeStatus(app.enterpriseId());

        assertRejected(upload(app, 1).send(), 403, 3002, "企业已暂停上传");
        assertRejected(ping(app).send(), 403, 3002, "企业已暂停上传");
    }

    // ------------------------------------------------------------------ 沙箱分流

    @Test
    void 沙箱的数据进沙箱的主题_正式的进正式的主题_互相看不到() {
        long enterpriseId = enterprise();
        App prod = stack.data().app(enterpriseId, AccessEnv.PROD);
        App sandbox = stack.data().app(enterpriseId, AccessEnv.SANDBOX);
        String prodBatch = "B-PROD-" + newNonce();
        String sandboxBatch = "B-SBX-" + newNonce();
        byte[] prodBody = rows(2);
        byte[] sandboxBody = rows(3);

        assertThat(new Req(prod, "POST", UPLOAD).body(prodBody).batch(prodBatch).send().status()).isEqualTo(202);
        assertThat(new Req(sandbox, "POST", UPLOAD).body(sandboxBody).batch(sandboxBatch).send().status())
                .isEqualTo(202);

        String id = String.valueOf(enterpriseId);
        List<MqDelivery> inProd = stack.take(stack.ingestTopic(), "SPLIT_P",
                m -> id.equals(m.properties().get("enterpriseId")), 2, Duration.ofSeconds(3));
        List<MqDelivery> inSandbox = stack.take(stack.sandboxTopic(), "SPLIT_S",
                m -> id.equals(m.properties().get("enterpriseId")), 2, Duration.ofSeconds(3));

        assertThat(inProd).extracting(MqDelivery::key).containsExactly(prodBatch);
        assertThat(inSandbox).extracting(MqDelivery::key).containsExactly(sandboxBatch);
        MqDelivery message = inSandbox.get(0);
        assertThat(message.body()).isEqualTo(sandboxBody);
        assertThat(message.tag()).isEqualTo("IT_SALES");
        assertThat(message.properties()).containsEntry("env", "SANDBOX").containsEntry("appId",
                String.valueOf(sandbox.appId())).containsEntry("sourceSystem", sandbox.sourceSystem())
                .containsEntry("dataType", "IT_SALES");
        assertThat(message.properties().get("requestId")).matches("req-[0-9a-f]{16}");
        assertThat(inProd.get(0).properties()).containsEntry("env", "PROD");
        assertThat(inProd.get(0).body()).isEqualTo(prodBody);
    }

    @Test
    void 同一家企业的消息进同一个队列_先受理的在前() {
        App app = app(AccessEnv.PROD);
        List<String> batches = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            String batchNo = "B-ORDER-" + i + "-" + newNonce();
            batches.add(batchNo);
            assertThat(new Req(app, "POST", UPLOAD).body(rows(1)).batch(batchNo).send().status()).isEqualTo(202);
        }

        String id = String.valueOf(app.enterpriseId());
        List<MqDelivery> messages = stack.take(stack.ingestTopic(), "ORDER",
                m -> id.equals(m.properties().get("enterpriseId")), 6, Duration.ofSeconds(5));

        assertThat(messages).extracting(MqDelivery::key).containsExactlyElementsOf(batches);
        assertThat(messages).extracting(MqDelivery::queueId).containsOnly(messages.get(0).queueId());
    }

    // ------------------------------------------------------------------ 调用记录

    @Test
    void 调用记录发到了消息队列_成功的和被拒的都有_没有请求体的内容() {
        App app = app(AccessEnv.SANDBOX);
        String batchNo = "B-LOG-" + newNonce();

        new Req(app, "POST", UPLOAD).body(rows(4)).batch(batchNo).send();
        ping(app).header("X-Signature", "0".repeat(64)).send();

        List<AccessCallRecord> mine = new ArrayList<>();
        long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
        while (mine.size() < 2 && System.nanoTime() < deadline) {
            for (MqDelivery message : stack.take(stack.callLogTopic(), "LOG", m -> true, 1, Duration.ofMillis(500))) {
                assertThat(new String(message.body(), StandardCharsets.UTF_8)).doesNotContain("lineNo")
                        .doesNotContain(app.secret());
                AccessCallLogCodec.decode(message.body()).stream()
                        .filter(record -> record.enterpriseId() == app.enterpriseId()).forEach(mine::add);
            }
        }

        assertThat(mine).hasSize(2);
        AccessCallRecord accepted = mine.stream().filter(AccessCallRecord::success).findFirst().orElseThrow();
        assertThat(accepted.api()).isEqualTo("POST /it/upload");
        assertThat(accepted.env()).isEqualTo(AccessEnv.SANDBOX);
        assertThat(accepted.appId()).isEqualTo(app.appId());
        assertThat(accepted.sourceSystem()).isEqualTo(app.sourceSystem());
        assertThat(accepted.batchNo()).isEqualTo(batchNo);
        assertThat(accepted.rowCount()).isEqualTo(4);
        assertThat(accepted.httpStatus()).isEqualTo(202);
        assertThat(accepted.requestId()).matches("req-[0-9a-f]{16}");
        assertThat(accepted.callId()).isPositive();
        AccessCallRecord rejected = mine.stream().filter(record -> !record.success()).findFirst().orElseThrow();
        assertThat(rejected.api()).isEqualTo("GET /ping");
        assertThat(rejected.resultCode()).isEqualTo(1002);
        assertThat(rejected.httpStatus()).isEqualTo(401);
        assertThat(rejected.resultMessage()).isEqualTo("签名错误");
        assertThat(rejected.callId()).isNotEqualTo(accepted.callId());
    }

    // ------------------------------------------------------------------ 地址

    @Test
    void 开放接口路径下没有的地址_2101_统一结构_别的地址不归网关的过滤器管() {
        App app = app(AccessEnv.PROD);

        assertRejected(new Req(app, "GET", "/openapi/v1/no-such").send(), 404, 2101, "请求的地址不存在");
        assertRejected(new Req(app, "POST", PING).send(), 405, 2102, "不支持这种请求方法");
        assertThat(ItHttp.send(port, "GET", "/actuator/health", Map.of(), null, false).status()).isEqualTo(200);
    }

    @Test
    void 用完以后Redis里的键都在自己的前缀下() {
        App app = app(AccessEnv.PROD);
        assertOk(ping(app).send());
        assertOk(query(app).send());

        assertThat(stack.redis().prefix()).startsWith("it:gw:api:");
        assertThat(stack.redis().keys()).isNotEmpty().allMatch(key -> key.startsWith(stack.redis().prefix()));
    }

    private static byte[] padded(int bytes) {
        byte[] head = "{\"rows\":[{\"a\":1}],\"pad\":\"".getBytes(StandardCharsets.UTF_8);
        byte[] tail = "\"}".getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[bytes];
        Arrays.fill(body, (byte) 'x');
        System.arraycopy(head, 0, body, 0, head.length);
        System.arraycopy(tail, 0, body, bytes - tail.length, tail.length);
        return body;
    }
}
