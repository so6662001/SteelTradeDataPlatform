package com.sdp.app.gateway.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessSignature;
import com.sdp.app.gateway.open.OpenCall;
import com.sdp.app.gateway.persistence.biz.JdbcEnterpriseGateStore.QuotaOverride;
import com.sdp.app.gateway.pipeline.FilterHarness.App;
import com.sdp.app.gateway.pipeline.FilterHarness.Reply;
import com.sdp.app.gateway.pipeline.GatewayFakes.CountingKey;
import com.sdp.common.params.PlatformParams;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * 网关总闸的每一项检查，不起应用、不连外部系统（存储、读应用的入口、企业情况都是内存里的替身，钟可以拨）。
 * 连真的 TiDB、Redis、RocketMQ 再走一遍的是 GatewayOpenApiIT。
 *
 * <p>错误码、HTTP 状态对照原型“接口文档”页的错误码表（docs/prototype/downstream/api-docs.html）。
 */
class OpenApiFilterTest {

    private static final long E1 = 9_635_001L;
    private static final long E2 = 9_635_002L;
    private static final long FIVE_MINUTES = 5 * 60_000L;

    private final FilterHarness h = new FilterHarness();

    private static void assertRejected(Reply reply, int httpStatus, int code) {
        assertThat(reply.code()).as(reply.raw()).isEqualTo(code);
        assertThat(reply.status()).as(reply.raw()).isEqualTo(httpStatus);
        assertThat(reply.body().size()).as("统一结构正好四个字段").isEqualTo(4);
        assertThat(reply.body().get("data").isNull()).isTrue();
        assertThat(reply.body().get("requestId").asText()).isEqualTo("req-unit");
        assertThat(reply.message()).isNotBlank();
        assertThat(reply.headers().get("Content-Type")).startsWith("application/json");
    }

    private static void assertAccepted(Reply reply) {
        assertThat(reply.status()).as(reply.raw()).isEqualTo(202);
        assertThat(reply.code()).isZero();
    }

    // ---------------------------------------------------------------- 通过

    @Test
    void 各项都对_进处理方法_处理方法拿得到调用方_请求体_幂等键_行数() {
        App app = h.app(E1, AccessEnv.PROD);
        String body = FilterHarness.rowsBody(3);

        Reply reply = h.post(app, "/openapi/v1/it/upload").query("dryRun=false&x=%E4%B8%AD").body(body)
                .idempotencyKey("B20261201-0001").send();

        assertAccepted(reply);
        assertThat(h.handled).hasValue(1);
        OpenCall call = h.calls.get(0);
        assertThat(call.caller().enterpriseId()).isEqualTo(E1);
        assertThat(call.caller().appId()).isEqualTo(app.appId());
        assertThat(call.caller().appKey()).isEqualTo(app.appKey());
        assertThat(call.caller().env()).isEqualTo(AccessEnv.PROD);
        assertThat(call.caller().sandbox()).isFalse();
        assertThat(call.caller().sourceSystem()).isEqualTo("ERP-NC");
        assertThat(new String(call.body(), StandardCharsets.UTF_8)).isEqualTo(body);
        assertThat(call.idempotencyKey()).isEqualTo("B20261201-0001");
        assertThat(call.batchNo()).isEqualTo("B20261201-0001");
        assertThat(call.rowCount()).isEqualTo(3);
    }

    @Test
    void 处理方法还能把请求体再读一遍_读到的和验签用的是同一份() {
        App app = h.app(E1, AccessEnv.PROD);
        String[] seen = new String[1];
        h.handler = (request, response) -> {
            seen[0] = new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                    + "|" + request.getContentLength();
            response.setStatus(200);
            response.getOutputStream().write("{\"code\":0}".getBytes(StandardCharsets.UTF_8));
        };

        h.post(app, "/openapi/v1/it/query").body("{\"名称\":\"螺纹钢\"}").send();

        assertThat(seen[0]).isEqualTo("{\"名称\":\"螺纹钢\"}|" + "{\"名称\":\"螺纹钢\"}".getBytes(StandardCharsets.UTF_8).length);
    }

    // ---------------------------------------------------------------- 地址

    @Test
    void 没有这个接口是2101_请求方法不对是2102_都不验签不碰存储() {
        App app = h.app(E1, AccessEnv.PROD);

        assertRejected(h.get(app, "/openapi/v1/no-such").send(), 404, 2101);
        assertRejected(h.get(null, "/openapi/v2/ping").send(), 404, 2101);
        assertRejected(h.post(app, "/openapi/v1/ping").send(), 405, 2102);

        assertThat(h.store.operations).isEmpty();
        assertThat(h.reader.finds).hasValue(0);
        assertThat(h.handled).hasValue(0);
        assertThat(h.callLog.records).isEmpty();
    }

    @Test
    void 带路径变量的接口也找得到() {
        App app = h.app(E1, AccessEnv.PROD);
        assertAccepted(h.get(app, "/openapi/v1/it/items/42").send());
        assertThat(h.callLog.records.get(0).api()).isEqualTo("GET /it/items/{id}");
    }

    // ---------------------------------------------------------------- 1001 应用

    @Test
    void 应用标识没带_格式不对_库里没有_都是1001_不记调用日志() {
        App app = h.app(E1, AccessEnv.PROD);

        assertRejected(h.ping(app).without(OpenApiFilter.HEADER_APP_KEY).send(), 401, 1001);
        assertRejected(h.ping(app).header(OpenApiFilter.HEADER_APP_KEY, "hy 1' OR '1'='1").send(), 401, 1001);
        assertRejected(h.ping(app).header(OpenApiFilter.HEADER_APP_KEY, "hyNoSuchApp0001").send(), 401, 1001);

        assertThat(h.handled).hasValue(0);
        assertThat(h.store.operations).as("没认出应用之前不碰存储").isEmpty();
        assertThat(h.callLog.records).as("不知道是哪家企业的调用，不进按企业分的调用日志").isEmpty();
        // 格式不对的应用标识根本不去查库
        assertThat(h.reader.finds).hasValue(1);
    }

    @Test
    void 应用已停用是1001_提示和原型一样() {
        App app = h.app(E1, AccessEnv.PROD);
        h.replace(app, AccessAppStatus.DISABLED, null, List.of());

        Reply reply = h.ping(app).send();

        assertRejected(reply, 401, 1001);
        assertThat(reply.message()).isEqualTo("密钥无效或应用已停用");
        assertThat(h.handled).hasValue(0);
    }

    @Test
    void 应用的密钥都过了有效期是1001() {
        App app = h.app(E1, AccessEnv.PROD);
        h.replace(app, AccessAppStatus.ENABLED, null,
                List.of(GatewayFakes.key(1, new CountingKey(app.secret()), LocalDateTime.of(2026, 12, 1, 10, 0))));

        // 钟是东八区 2026-12-01 10:00 整：有效期“不含这一刻”，所以已经不能用
        assertRejected(h.ping(app).send(), 401, 1001);

        // 换一把还有六秒才到期的；过五秒（一个核对间隔）网关读到新的版本
        h.replace(app, AccessAppStatus.ENABLED, null, List.of(GatewayFakes.key(1, new CountingKey(app.secret()),
                LocalDateTime.of(2026, 12, 1, 10, 0, 6))));
        h.advance(Duration.ofSeconds(5));
        assertAccepted(h.ping(app).send());
        h.advance(Duration.ofSeconds(1));
        assertRejected(h.ping(app).send(), 401, 1001);
    }

    // ---------------------------------------------------------------- 沙箱和正式串用

    @Test
    void 沙箱的应用打到正式地址_正式的应用打到沙箱地址_都是1001() {
        App prod = h.app(E1, AccessEnv.PROD);
        App sandbox = h.app(E1, AccessEnv.SANDBOX);

        assertRejected(h.ping(sandbox).host(FilterHarness.PROD_HOST).send(), 401, 1001);
        assertRejected(h.ping(prod).host(FilterHarness.SANDBOX_HOST).send(), 401, 1001);
        assertRejected(h.ping(prod).host(FilterHarness.SANDBOX_HOST + ":8101").send(), 401, 1001);
        assertRejected(h.ping(prod).host("SANDBOX-OPENAPI.localhost").send(), 401, 1001);
        assertThat(h.handled).hasValue(0);

        assertAccepted(h.ping(sandbox).host(FilterHarness.SANDBOX_HOST + ":8101").send());
        assertAccepted(h.ping(prod).host(FilterHarness.PROD_HOST).send());
        assertAccepted(h.ping(prod).host("203.0.113.9:8101").send());
    }

    @Test
    void 对方自己写的转发域名不算数_只认请求真正打到的域名() {
        App sandbox = h.app(E1, AccessEnv.SANDBOX);
        assertRejected(h.ping(sandbox).host(FilterHarness.PROD_HOST)
                .header("X-Forwarded-Host", FilterHarness.SANDBOX_HOST).send(), 401, 1001);
    }

    @Test
    void 没配沙箱域名时_两种环境的应用都收_调用方的环境还是只看应用() {
        h.properties.setSandboxHosts(List.of());
        App sandbox = h.app(E1, AccessEnv.SANDBOX);

        assertAccepted(h.ping(sandbox).host(FilterHarness.PROD_HOST).send());

        assertThat(h.calls.get(0).caller().env()).isEqualTo(AccessEnv.SANDBOX);
        assertThat(h.calls.get(0).caller().sandbox()).isTrue();
    }

    // ---------------------------------------------------------------- 1003 时间戳

    @Test
    void 时间戳正好差五分钟可以_多一毫秒是1003_早了晚了都算() {
        App app = h.app(E1, AccessEnv.PROD);
        long now = h.clock.millis();

        assertAccepted(h.ping(app).timestamp(now - FIVE_MINUTES).send());
        assertAccepted(h.ping(app).timestamp(now + FIVE_MINUTES).send());
        Reply late = h.ping(app).timestamp(now - FIVE_MINUTES - 1).send();
        assertRejected(late, 401, 1003);
        assertThat(late.message()).isEqualTo("时间戳过期");
        assertRejected(h.ping(app).timestamp(now + FIVE_MINUTES + 1).send(), 401, 1003);
        assertThat(h.handled).hasValue(2);
    }

    @Test
    void 允许的偏差跟着平台参数走() {
        App app = h.app(E1, AccessEnv.PROD);
        h.params.set(PlatformParams.INGEST_TIMESTAMP_TOLERANCE_MINUTES, "1");

        assertRejected(h.ping(app).timestamp(h.clock.millis() - 61_000).send(), 401, 1003);
        assertAccepted(h.ping(app).timestamp(h.clock.millis() - 59_000).send());
    }

    @Test
    void 时间戳没带是2002_不是十三位毫秒数是2003_提示里说是哪个请求头() {
        App app = h.app(E1, AccessEnv.PROD);

        Reply missing = h.ping(app).without(OpenApiFilter.HEADER_TIMESTAMP).send();
        assertRejected(missing, 400, 2002);
        assertThat(missing.message()).contains("X-Timestamp");
        for (String bad : List.of("1796090400", "17960904000000", "2026-12-01T10:00:00", "-796090400000", "")) {
            Reply reply = h.ping(app).header(OpenApiFilter.HEADER_TIMESTAMP, bad).send();
            assertThat(reply.code()).as("时间戳 [%s]", bad).isIn(2002, 2003);
            assertThat(reply.status()).isEqualTo(400);
        }
        Reply seconds = h.ping(app).header(OpenApiFilter.HEADER_TIMESTAMP, "1796090400").send();
        assertRejected(seconds, 400, 2003);
        assertThat(seconds.message()).contains("X-Timestamp");
        assertThat(h.handled).hasValue(0);
    }

    // ---------------------------------------------------------------- 1004 随机串

    @Test
    void 随机串用过了是1004_换一个就可以() {
        App app = h.app(E1, AccessEnv.PROD);

        assertAccepted(h.ping(app).nonce("n-0000000000000001").send());
        Reply replay = h.ping(app).nonce("n-0000000000000001").send();
        assertRejected(replay, 401, 1004);
        assertThat(replay.message()).isEqualTo("随机串重复");
        assertAccepted(h.ping(app).nonce("n-0000000000000002").send());
        assertThat(h.handled).hasValue(2);
    }

    @Test
    void 随机串按应用分_别的应用用同一个串不受影响_键里带环境() {
        App first = h.app(E1, AccessEnv.PROD);
        App second = h.app(E1, AccessEnv.PROD);
        App sandbox = h.app(E1, AccessEnv.SANDBOX);

        assertAccepted(h.ping(first).nonce("n-0000000000000001").send());
        assertAccepted(h.ping(second).nonce("n-0000000000000001").send());
        assertAccepted(h.ping(sandbox).nonce("n-0000000000000001").send());

        assertThat(h.keys("nonce")).containsExactlyInAnyOrder(
                FilterHarness.PREFIX + "nonce:prod:" + first.appKey() + ":n-0000000000000001",
                FilterHarness.PREFIX + "nonce:prod:" + second.appKey() + ":n-0000000000000001",
                FilterHarness.PREFIX + "nonce:sandbox:" + sandbox.appKey() + ":n-0000000000000001");
    }

    @Test
    void 随机串记的时间比时间戳能用的时间长_所以截下来的请求什么时候重放都不行() {
        App app = h.app(E1, AccessEnv.PROD);
        long sentAt = h.clock.millis() + FIVE_MINUTES;

        // 对方的钟快五分钟：这个请求的时间戳要到十分钟以后才过期
        assertAccepted(h.ping(app).timestamp(sentAt).nonce("n-0000000000000001").send());
        String key = h.keys("nonce").get(0);
        assertThat(h.store.ttls.get(key)).isEqualTo(Duration.ofMinutes(11));

        h.advance(Duration.ofMinutes(10));
        assertRejected(h.ping(app).timestamp(sentAt).nonce("n-0000000000000001").send(), 401, 1004);
        h.advance(Duration.ofMillis(1));
        assertRejected(h.ping(app).timestamp(sentAt).nonce("n-0000000000000001").send(), 401, 1003);
    }

    @Test
    void 随机串没带是2002_不是16到32位是2003() {
        App app = h.app(E1, AccessEnv.PROD);

        assertRejected(h.ping(app).without(OpenApiFilter.HEADER_NONCE).send(), 400, 2002);
        for (String bad : List.of("short-nonce-015", "n".repeat(33), "nonce with space 01", "nonce:colon:000001",
                "随机串随机串随机串随机串随机串随机串")) {
            Reply reply = h.ping(app).nonce(bad).send();
            assertThat(reply.code()).as("随机串 [%s]", bad).isEqualTo(2003);
            assertThat(reply.message()).contains("X-Nonce");
        }
        assertAccepted(h.ping(app).nonce("n".repeat(16)).send());
        assertAccepted(h.ping(app).nonce("N_-" + "9".repeat(29)).send());
    }

    // ---------------------------------------------------------------- 1002 签名

    @Test
    void 签名不对是1002_没带_长度不对_不是十六进制也是1002() {
        App app = h.app(E1, AccessEnv.PROD);
        App other = h.app(E2, AccessEnv.PROD);

        Reply wrong = h.ping(app).header(OpenApiFilter.HEADER_SIGNATURE, "0".repeat(64)).send();
        assertRejected(wrong, 401, 1002);
        assertThat(wrong.message()).isEqualTo("签名错误");
        assertRejected(h.ping(app).without(OpenApiFilter.HEADER_SIGNATURE).send(), 401, 1002);
        assertRejected(h.ping(app).header(OpenApiFilter.HEADER_SIGNATURE, "abc").send(), 401, 1002);
        assertRejected(h.ping(app).header(OpenApiFilter.HEADER_SIGNATURE, "g".repeat(64)).send(), 401, 1002);
        // 拿别的应用的密钥签
        assertRejected(h.ping(other).header(OpenApiFilter.HEADER_APP_KEY, app.appKey()).send(), 401, 1002);
        assertThat(h.handled).hasValue(0);
    }

    @Test
    void 请求体_查询串_路径_请求方法_时间戳_随机串_签完以后改了任何一样都是1002() {
        App app = h.app(E1, AccessEnv.PROD);

        assertRejected(h.post(app, "/openapi/v1/it/query").body("{\"a\":2}").signedOverBody("{\"a\":1}").send(),
                401, 1002);
        assertRejected(h.post(app, "/openapi/v1/it/query").query("page=2")
                .signedOverPath("/openapi/v1/it/query?page=1").send(), 401, 1002);
        assertRejected(h.post(app, "/openapi/v1/it/query").query("page=1")
                .signedOverPath("/openapi/v1/it/query").send(), 401, 1002);
        assertRejected(h.get(app, "/openapi/v1/it/items/2").signedOverPath("/openapi/v1/it/items/1").send(),
                401, 1002);
        // 签的是 GET /ping，拿去调 POST 的接口
        assertRejected(h.post(app, "/openapi/v1/it/query").signedOverPath("/openapi/v1/ping").send(), 401, 1002);

        // 时间戳、随机串签完以后改：先正常算出签名，再把请求头换掉
        long now = h.clock.millis();
        assertRejected(h.ping(app).timestamp(now).header(OpenApiFilter.HEADER_TIMESTAMP, String.valueOf(now + 1))
                .send(), 401, 1002);
        assertRejected(h.ping(app).nonce("n-0000000000000001")
                .header(OpenApiFilter.HEADER_NONCE, "n-0000000000000002").send(), 401, 1002);
        assertThat(h.handled).hasValue(0);
    }

    @Test
    void 查询串按对方发来的原样验签_不重新编码不重排() {
        App app = h.app(E1, AccessEnv.PROD);
        assertAccepted(h.post(app, "/openapi/v1/it/query").query("b=2&a=%E9%92%A2%2B&a=1").send());
    }

    @Test
    void 大写的十六进制签名也认() {
        App app = h.app(E1, AccessEnv.PROD);
        // 先算出小写的，再换成大写发
        String ts = String.valueOf(h.clock.millis());
        String signature = AccessSignature.sign(
                AccessSignature.keyOf(app.secret().getBytes(StandardCharsets.UTF_8)),
                AccessSignature.signingString("GET", "/openapi/v1/ping", ts,
                        "n-0000000000000001", new byte[0]));
        assertAccepted(h.ping(app).timestamp(Long.parseLong(ts)).nonce("n-0000000000000001")
                .header(OpenApiFilter.HEADER_SIGNATURE, signature.toUpperCase(Locale.ROOT)).send());
    }

    @Test
    void 没验过签的请求不占随机串_不扣限流的额度_不占幂等键() {
        App app = h.app(E1, AccessEnv.PROD);

        assertRejected(h.upload(app, 1).header(OpenApiFilter.HEADER_SIGNATURE, "0".repeat(64)).send(), 401, 1002);

        assertThat(h.store.operations).as("签名不对的请求不该动存储").isEmpty();
    }

    @Test
    void 轮换中新旧两把密钥都能用_旧的过了并行期就不行() {
        App app = h.app(E1, AccessEnv.PROD);
        String oldSecret = app.secret();
        String newSecret = "unit-secret-new-" + app.appId();
        h.replace(app, AccessAppStatus.ROTATING, null, List.of(
                GatewayFakes.key(2, new CountingKey(newSecret), LocalDateTime.of(2027, 6, 1, 0, 0)),
                GatewayFakes.key(1, new CountingKey(oldSecret), LocalDateTime.of(2026, 12, 2, 10, 0))));
        App withNew = new App(app.appId(), app.appKey(), E1, AccessEnv.PROD, newSecret, null);

        assertAccepted(h.ping(app).send());
        assertAccepted(h.ping(withNew).send());

        // 并行期到了：版本号没变，缓存也没失效，但旧密钥按当时的时间已经不能用
        h.advance(Duration.ofDays(1));
        assertRejected(h.ping(app).send(), 401, 1002);
        assertAccepted(h.ping(withNew).send());
    }

    // ---------------------------------------------------------------- 1005 IP 白名单

    @Test
    void 开了白名单_来源地址不在里面是1005_在里面可以_没开都可以() {
        App app = h.app(E1, AccessEnv.PROD);
        assertAccepted(h.ping(app).from("198.51.100.7").send());

        h.replace(app, AccessAppStatus.ENABLED, List.of("203.0.113.24", "198.51.100.0/28"), null);
        h.advance(Duration.ofSeconds(5));

        Reply outside = h.ping(app).from("198.51.100.77").send();
        assertRejected(outside, 403, 1005);
        assertThat(outside.message()).isEqualTo("IP 不在白名单");
        assertAccepted(h.ping(app).from("203.0.113.24").send());
        assertAccepted(h.ping(app).from("198.51.100.7").send());
        assertThat(h.handled).hasValue(3);
    }

    @Test
    void 对方自己写的转发地址不算数_只有配置里登记的反向代理转过来的才看() {
        App app = h.app(E1, AccessEnv.PROD);
        h.replace(app, AccessAppStatus.ENABLED, List.of("203.0.113.24"), null);

        assertRejected(h.ping(app).from("198.51.100.77").header("X-Forwarded-For", "203.0.113.24").send(),
                403, 1005);

        FilterHarness proxied = new FilterHarness();
        proxied.properties.setTrustedProxies(List.of("10.0.0.0/8"));
        App behind = proxied.app(E1, AccessEnv.PROD);
        proxied.replace(behind, AccessAppStatus.ENABLED, List.of("203.0.113.24"), null);
        assertAccepted(proxied.ping(behind).from("10.1.2.3").header("X-Forwarded-For", "203.0.113.24").send());
        // 最右边那个不是反向代理的地址才是真正的来源：对方在前面塞一个白名单里的地址没用
        assertRejected(proxied.ping(behind).from("10.1.2.3")
                .header("X-Forwarded-For", "203.0.113.24, 198.51.100.77").send(), 403, 1005);
        assertRejected(proxied.ping(behind).from("198.51.100.77").header("X-Forwarded-For", "203.0.113.24").send(),
                403, 1005);
    }

    // ---------------------------------------------------------------- 2001 大小、行数

    @Test
    void 收数据的接口请求体正好五兆可以_多一个字节是2001() {
        App app = h.app(E1, AccessEnv.PROD);
        byte[] exact = paddedBody(5 * 1024 * 1024);
        byte[] over = paddedBody(5 * 1024 * 1024 + 1);

        assertAccepted(h.post(app, "/openapi/v1/it/upload").body(exact).idempotencyKey("B1").send());
        Reply reply = h.post(app, "/openapi/v1/it/upload").body(over).idempotencyKey("B2").send();
        assertRejected(reply, 413, 2001);
        assertThat(reply.message()).startsWith("报文超限").contains("5 MB");
        assertThat(h.handled).hasValue(1);
        assertThat(h.store.operations.stream().filter(op -> op.contains("B2"))).as("超限的请求不占幂等键").isEmpty();
    }

    @Test
    void 不说请求体多长_分块传过来的_超了也是2001() {
        App app = h.app(E1, AccessEnv.PROD);

        assertRejected(h.post(app, "/openapi/v1/it/upload").body(paddedBody(5 * 1024 * 1024 + 1))
                .withoutContentLength().idempotencyKey("B1").send(), 413, 2001);
        assertAccepted(h.post(app, "/openapi/v1/it/upload").body(paddedBody(5 * 1024 * 1024))
                .withoutContentLength().idempotencyKey("B2").send());
    }

    @Test
    void 大小上限跟着平台参数走_不收数据的接口是64KB_接口自己声明了的用声明的() {
        App app = h.app(E1, AccessEnv.PROD);
        h.params.set(PlatformParams.INGEST_BATCH_MAX_MEGABYTES, "1");

        assertRejected(h.post(app, "/openapi/v1/it/upload").body(paddedBody(1024 * 1024 + 1)).idempotencyKey("B1")
                .send(), 413, 2001);
        assertAccepted(h.post(app, "/openapi/v1/it/upload").body(paddedBody(1024 * 1024)).idempotencyKey("B2")
                .send());

        assertAccepted(h.post(app, "/openapi/v1/it/query").body(paddedBody(64 * 1024)).send());
        assertRejected(h.post(app, "/openapi/v1/it/query").body(paddedBody(64 * 1024 + 1)).send(), 413, 2001);

        assertAccepted(h.post(app, "/openapi/v1/it/tiny").body("0123456789abcdef").send());
        Reply tiny = h.post(app, "/openapi/v1/it/tiny").body("0123456789abcdefg").send();
        assertRejected(tiny, 413, 2001);
        assertThat(tiny.message()).contains("16 字节");
    }

    @Test
    void 一千行可以_一千零一行是2001() {
        App app = h.app(E1, AccessEnv.PROD);
        h.enterprises.quota.put(E1, new QuotaOverride(60_000, null));

        assertAccepted(h.upload(app, 1000).send());
        Reply reply = h.upload(app, 1001).send();
        assertRejected(reply, 413, 2001);
        assertThat(reply.message()).startsWith("报文超限").contains("1000 行");
        assertThat(h.handled).hasValue(1);
        assertThat(h.calls.get(0).rowCount()).isEqualTo(1000);
    }

    @Test
    void 行数上限_运营给这家企业单独定了的用定的_没定的跟平台参数() {
        App limited = h.app(E1, AccessEnv.PROD);
        App normal = h.app(E2, AccessEnv.PROD);
        h.enterprises.quota.put(E1, new QuotaOverride(null, 10));
        h.params.set(PlatformParams.INGEST_BATCH_MAX_ROWS, "20");

        assertAccepted(h.upload(limited, 10).send());
        assertRejected(h.upload(limited, 11).send(), 413, 2001);
        assertAccepted(h.upload(normal, 20).send());
        assertRejected(h.upload(normal, 21).send(), 413, 2001);
    }

    @Test
    void 要数行的接口_请求体不是合法的JSON是2004_没有那个数组的放给处理方法自己校验() {
        App app = h.app(E1, AccessEnv.PROD);

        for (String bad : List.of("{\"rows\":[{\"a\":1}", "{\"rows\":[1,2]} 多余", "not json", "{\"rows\":[1,2],}")) {
            Reply reply = h.post(app, "/openapi/v1/it/upload").body(bad).idempotencyKey("B-bad").send();
            assertThat(reply.code()).as(bad).isEqualTo(2004);
            assertThat(reply.status()).isEqualTo(400);
        }
        assertThat(h.handled).hasValue(0);

        assertAccepted(h.post(app, "/openapi/v1/it/upload").body("{\"rows\":\"不是数组\"}").idempotencyKey("B1").send());
        assertAccepted(h.post(app, "/openapi/v1/it/upload").body("{\"other\":[1,2,3]}").idempotencyKey("B2").send());
        assertAccepted(h.post(app, "/openapi/v1/it/upload").body("[1,2,3]").idempotencyKey("B3").send());
        assertThat(h.calls).extracting(OpenCall::rowCount).containsExactly(null, null, null);
    }

    @Test
    void 行里面嵌的数组不算行() {
        App app = h.app(E1, AccessEnv.PROD);
        assertAccepted(h.post(app, "/openapi/v1/it/upload")
                .body("{\"meta\":{\"rows\":[1,2,3,4,5]},\"rows\":[{\"rows\":[1,2,3]},{\"x\":[[1],[2]]}]}")
                .idempotencyKey("B1").send());
        assertThat(h.calls.get(0).rowCount()).isEqualTo(2);
    }

    // ---------------------------------------------------------------- 4001 限流

    @Test
    void 默认每秒二十次_第二十一次是4001_带RetryAfter_过一会儿又可以() {
        App app = h.app(E1, AccessEnv.PROD);

        for (int i = 0; i < 20; i++) {
            assertAccepted(h.post(app, "/openapi/v1/it/query").send());
        }
        Reply reply = h.post(app, "/openapi/v1/it/query").send();
        assertRejected(reply, 429, 4001);
        assertThat(reply.message()).isEqualTo("调用过于频繁");
        assertThat(reply.headers().get("Retry-After")).isEqualTo("1");
        assertThat(h.handled).hasValue(20);

        // 每秒二十次，就是五十毫秒补一个
        h.advance(Duration.ofMillis(49));
        assertRejected(h.post(app, "/openapi/v1/it/query").send(), 429, 4001);
        h.advance(Duration.ofMillis(1));
        assertAccepted(h.post(app, "/openapi/v1/it/query").send());
        assertRejected(h.post(app, "/openapi/v1/it/query").send(), 429, 4001);
    }

    @Test
    void 运营给这家企业单独定的每分钟上限生效_RetryAfter按要等多久算() {
        App app = h.app(E1, AccessEnv.PROD);
        h.enterprises.quota.put(E1, new QuotaOverride(6, null));

        assertAccepted(h.post(app, "/openapi/v1/it/query").send());
        Reply reply = h.post(app, "/openapi/v1/it/query").send();
        assertRejected(reply, 429, 4001);
        // 每分钟六次：十秒补一个
        assertThat(reply.headers().get("Retry-After")).isEqualTo("10");
        h.advance(Duration.ofSeconds(10));
        assertAccepted(h.post(app, "/openapi/v1/it/query").send());
    }

    @Test
    void 限流按企业算_同一家企业的两个应用共用额度_别的企业不受影响() {
        h.enterprises.quota.put(E1, new QuotaOverride(120, null));
        App first = h.app(E1, AccessEnv.PROD);
        App second = h.app(E1, AccessEnv.PROD);
        App other = h.app(E2, AccessEnv.PROD);

        assertAccepted(h.post(first, "/openapi/v1/it/query").send());
        assertAccepted(h.post(second, "/openapi/v1/it/query").send());
        assertRejected(h.post(first, "/openapi/v1/it/query").send(), 429, 4001);
        assertRejected(h.post(second, "/openapi/v1/it/query").send(), 429, 4001);
        assertAccepted(h.post(other, "/openapi/v1/it/query").send());
    }

    @Test
    void 沙箱和正式的额度分开_沙箱调满了不影响正式() {
        h.enterprises.quota.put(E1, new QuotaOverride(60, null));
        App prod = h.app(E1, AccessEnv.PROD);
        App sandbox = h.app(E1, AccessEnv.SANDBOX);

        assertAccepted(h.post(sandbox, "/openapi/v1/it/query").send());
        assertRejected(h.post(sandbox, "/openapi/v1/it/query").send(), 429, 4001);
        assertAccepted(h.post(prod, "/openapi/v1/it/query").send());

        assertThat(h.keys("rate")).containsExactly(FilterHarness.PREFIX + "rate:prod:" + E1,
                FilterHarness.PREFIX + "rate:sandbox:" + E1);
    }

    @Test
    void 连通性检查不算限流_额度用完了也能调_它也不占额度() {
        h.enterprises.quota.put(E1, new QuotaOverride(60, null));
        App app = h.app(E1, AccessEnv.PROD);

        for (int i = 0; i < 5; i++) {
            assertAccepted(h.ping(app).send());
        }
        assertAccepted(h.post(app, "/openapi/v1/it/query").send());
        assertRejected(h.post(app, "/openapi/v1/it/query").send(), 429, 4001);
        assertAccepted(h.ping(app).send());
    }

    @Test
    void 被限流的请求不占幂等键_等一会儿用同一个批次号重发可以() {
        h.enterprises.quota.put(E1, new QuotaOverride(60, null));
        App app = h.app(E1, AccessEnv.PROD);
        assertAccepted(h.upload(app, 1).send());

        assertRejected(h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B-again")
                .send(), 429, 4001);
        h.advance(Duration.ofSeconds(1));
        assertAccepted(h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B-again")
                .send());
        assertThat(h.handled).hasValue(2);
    }

    // ---------------------------------------------------------------- 幂等键

    @Test
    void 同一个幂等键再来_原样返回第一次受理的响应_处理方法只进一次() {
        App app = h.app(E1, AccessEnv.PROD);

        Reply first = h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(2)).idempotencyKey("B1").send();
        Reply second = h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(2)).idempotencyKey("B1").send();
        // 第二次的请求体不一样也一样：认的是批次号
        Reply third = h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(5)).idempotencyKey("B1").send();

        assertAccepted(first);
        assertThat(second.status()).isEqualTo(202);
        assertThat(second.raw()).isEqualTo(first.raw());
        assertThat(third.raw()).isEqualTo(first.raw());
        assertThat(second.headers().get("Content-Type")).startsWith("application/json");
        assertThat(h.handled).as("处理方法只进了一次").hasValue(1);
    }

    @Test
    void 第一次受理的响应保留二十四小时_过了以后同一个键当成新的() {
        App app = h.app(E1, AccessEnv.PROD);
        assertAccepted(h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1").send());
        assertThat(h.store.ttls.get(h.keys("idem").get(0))).isEqualTo(Duration.ofHours(24));

        h.advance(Duration.ofHours(24).minusSeconds(1));
        h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1").send();
        assertThat(h.handled).hasValue(1);

        h.advance(Duration.ofSeconds(1));
        assertAccepted(h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1").send());
        assertThat(h.handled).hasValue(2);
    }

    @Test
    void 幂等键按环境_企业_应用_接口分开() {
        App prod = h.app(E1, AccessEnv.PROD);
        App sameEnterprise = h.app(E1, AccessEnv.PROD);
        App sandbox = h.app(E1, AccessEnv.SANDBOX);

        for (App app : List.of(prod, sameEnterprise, sandbox)) {
            assertAccepted(h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1")
                    .send());
        }

        assertThat(h.handled).hasValue(3);
        assertThat(h.keys("idem")).containsExactlyInAnyOrder(
                FilterHarness.PREFIX + "idem:prod:" + E1 + ":" + prod.appId() + ":POST /it/upload:B1",
                FilterHarness.PREFIX + "idem:prod:" + E1 + ":" + sameEnterprise.appId() + ":POST /it/upload:B1",
                FilterHarness.PREFIX + "idem:sandbox:" + E1 + ":" + sandbox.appId() + ":POST /it/upload:B1");
    }

    @Test
    void 要幂等键的接口没带是2002_格式不对是2003() {
        App app = h.app(E1, AccessEnv.PROD);

        Reply missing = h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).send();
        assertRejected(missing, 400, 2002);
        assertThat(missing.message()).contains("X-Idempotency-Key");
        for (String bad : List.of("B".repeat(65), "批次一", "B 1", "B/1")) {
            Reply reply = h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey(bad)
                    .send();
            assertThat(reply.code()).as(bad).isEqualTo(2003);
        }
        assertAccepted(h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1))
                .idempotencyKey("B".repeat(64)).send());
        assertThat(h.handled).hasValue(1);
    }

    @Test
    void 没受理成功的不占幂等键_对方改好以后用同一个批次号重发可以() {
        App app = h.app(E1, AccessEnv.PROD);
        h.handler = (request, response) -> {
            response.setStatus(422);
            response.getOutputStream().write("{\"code\":3003,\"message\":\"超出补传窗口\",\"requestId\":\"r\",\"data\":null}"
                    .getBytes(StandardCharsets.UTF_8));
        };
        Reply rejected = h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1")
                .send();
        assertThat(rejected.status()).isEqualTo(422);
        assertThat(rejected.code()).isEqualTo(3003);
        assertThat(h.keys("idem")).isEmpty();

        h.handler = (request, response) -> {
            response.setStatus(202);
            response.getOutputStream().write("{\"code\":0}".getBytes(StandardCharsets.UTF_8));
        };
        assertAccepted(h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1").send());
        assertThat(h.handled).hasValue(2);
    }

    @Test
    void 处理方法抛了异常_幂等键的占位也去掉() {
        App app = h.app(E1, AccessEnv.PROD);
        h.handler = (request, response) -> {
            throw new IllegalStateException("处理方法出错（测试里假装的）");
        };

        assertThatThrownBy(() -> h.post(app, "/openapi/v1/it/upload")
                .body(FilterHarness.rowsBody(1)).idempotencyKey("B1").send()).hasMessageContaining("处理方法出错");

        assertThat(h.keys("idem")).isEmpty();
        assertThat(h.callLog.records).hasSize(1);
        assertThat(h.callLog.records.get(0).resultCode()).isEqualTo(5001);
        assertThat(h.callLog.records.get(0).httpStatus()).isEqualTo(500);
    }

    @Test
    void 同一个幂等键的上一次请求还没处理完_这一次是5002带RetryAfter_不进处理方法() {
        App app = h.app(E1, AccessEnv.PROD);
        Reply[] inner = new Reply[1];
        h.handler = (request, response) -> {
            if (inner[0] == null) {
                // 第一次请求还在处理方法里的时候，同一个键又来了一次
                inner[0] = h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1")
                        .send();
            }
            response.setStatus(202);
            response.getOutputStream().write("{\"code\":0}".getBytes(StandardCharsets.UTF_8));
        };

        Reply outer = h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1").send();

        assertAccepted(outer);
        assertThat(inner[0].status()).isEqualTo(503);
        assertThat(inner[0].code()).isEqualTo(5002);
        assertThat(inner[0].headers().get("Retry-After")).isEqualTo("1");
        assertThat(h.handled).hasValue(1);
        // 里面那次被拒不能把外面那次的占位删掉：外面那次受理完，键里是第一次的响应
        assertThat(h.keys("idem")).hasSize(1);
        assertThat(h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1").send()
                .status()).isEqualTo(202);
        assertThat(h.handled).hasValue(1);
    }

    // ---------------------------------------------------------------- 3002 企业状态

    @Test
    void 企业已暂停_收数据的接口是3002_查询和连通性检查照常() {
        App app = h.app(E1, AccessEnv.PROD);
        h.enterprises.status.put(E1, "PAUSED");

        Reply reply = h.upload(app, 1).send();
        assertRejected(reply, 403, 3002);
        assertThat(reply.message()).isEqualTo("企业已暂停上传");
        assertAccepted(h.ping(app).send());
        assertAccepted(h.post(app, "/openapi/v1/it/query").send());
        assertThat(h.handled).hasValue(2);
        assertThat(h.keys("idem")).as("被拒的上传不占幂等键，恢复以后同一个批次号还能传").isEmpty();
    }

    @Test
    void 企业在退出冷静期_收数据的接口是3002_查询和连通性检查照常() {
        App app = h.app(E1, AccessEnv.PROD);
        h.enterprises.status.put(E1, "EXITING");

        assertRejected(h.upload(app, 1).send(), 403, 3002);
        assertAccepted(h.ping(app).send());
        assertAccepted(h.post(app, "/openapi/v1/it/query").send());
    }

    @Test
    void 企业已退出_所有开放接口都是3002() {
        App app = h.app(E1, AccessEnv.PROD);
        h.enterprises.status.put(E1, "EXITED");

        assertRejected(h.upload(app, 1).send(), 403, 3002);
        assertRejected(h.ping(app).send(), 403, 3002);
        assertRejected(h.post(app, "/openapi/v1/it/query").send(), 403, 3002);
        assertThat(h.handled).hasValue(0);
    }

    @Test
    void 企业没有板块状态_所有开放接口都是3002() {
        App app = h.app(E1, AccessEnv.PROD);
        h.enterprises.status.remove(E1);

        assertRejected(h.upload(app, 1).send(), 403, 3002);
        assertRejected(h.ping(app).send(), 403, 3002);
    }

    @Test
    void 入驻中和正常的企业都能传() {
        App onboarding = h.app(E1, AccessEnv.PROD);
        h.enterprises.status.put(E1, "ONBOARDING");
        App normal = h.app(E2, AccessEnv.PROD);

        assertAccepted(h.upload(onboarding, 1).send());
        assertAccepted(h.upload(normal, 1).send());
    }

    @Test
    void 不认识的状态当成不能传() {
        App app = h.app(E1, AccessEnv.PROD);
        h.enterprises.status.put(E1, "FROZEN");
        assertRejected(h.upload(app, 1).send(), 403, 3002);
    }

    @Test
    void 暂停以后最迟过一个缓存有效期生效_恢复也是() {
        App app = h.app(E1, AccessEnv.PROD);
        assertAccepted(h.upload(app, 1).send());

        h.enterprises.status.put(E1, "PAUSED");
        h.advance(Duration.ofMillis(4_999));
        assertAccepted(h.upload(app, 1).send());
        h.advance(Duration.ofMillis(1));
        assertRejected(h.upload(app, 1).send(), 403, 3002);

        h.enterprises.status.put(E1, "NORMAL");
        h.advance(Duration.ofSeconds(5));
        assertAccepted(h.upload(app, 1).send());
    }

    // ---------------------------------------------------------------- 检查的先后

    @Test
    void 几样同时不对时报的是排在前面的那一样() {
        App app = h.app(E1, AccessEnv.PROD);
        h.replace(app, AccessAppStatus.ENABLED, List.of("203.0.113.24"), null);
        h.enterprises.status.put(E1, "PAUSED");
        h.enterprises.quota.put(E1, new QuotaOverride(60, 1));
        long stale = h.clock.millis() - FIVE_MINUTES - 1;
        String wrongSignature = "0".repeat(64);

        // 时间戳过期 + 白名单外 + 签名错 + 行数超 + 企业暂停
        assertRejected(h.upload(app, 5).timestamp(stale).header(OpenApiFilter.HEADER_SIGNATURE, wrongSignature).send(),
                401, 1003);
        // 白名单外 + 签名错
        assertRejected(h.upload(app, 5).header(OpenApiFilter.HEADER_SIGNATURE, wrongSignature).send(), 403, 1005);
        // 签名错 + 行数超 + 企业暂停
        assertRejected(h.upload(app, 5).from("203.0.113.24").header(OpenApiFilter.HEADER_SIGNATURE, wrongSignature)
                .send(), 401, 1002);
        // 企业暂停 + 行数超：先看企业状态
        assertRejected(h.upload(app, 5).from("203.0.113.24").send(), 403, 3002);
        // 这时候限流的额度已经用掉了（每分钟六十次，桶里只有一个）：限流排在企业状态前面
        assertRejected(h.upload(app, 5).from("203.0.113.24").send(), 429, 4001);
        // 随机串重复排在限流前面
        h.advance(Duration.ofSeconds(1));
        assertAccepted(h.ping(app).from("203.0.113.24").nonce("n-0000000000000001").send());
        assertRejected(h.upload(app, 5).from("203.0.113.24").nonce("n-0000000000000001").send(), 401, 1004);
        assertThat(h.handled).hasValue(1);
    }

    // ---------------------------------------------------------------- 依赖的东西不可用

    @Test
    void Redis不可用_一律5002_不放行_内部的错误码不出现在响应里() {
        App app = h.app(E1, AccessEnv.PROD);
        h.store.down = true;

        Reply reply = h.ping(app).send();

        assertRejected(reply, 503, 5002);
        assertThat(reply.message()).isEqualTo("服务暂不可用");
        assertThat(reply.raw()).doesNotContain("5930").doesNotContain("Redis");
        assertThat(reply.headers().get("Retry-After")).isEqualTo("1");
        assertThat(h.handled).hasValue(0);

        h.store.down = false;
        assertAccepted(h.ping(app).send());
    }

    @Test
    void 读应用时业务库不可用_5002_缓存里有的应用也不放行() {
        App app = h.app(E1, AccessEnv.PROD);
        assertAccepted(h.ping(app).send());

        h.reader.down = true;
        h.advance(Duration.ofSeconds(5));
        Reply reply = h.ping(app).send();

        assertRejected(reply, 503, 5002);
        assertThat(reply.raw()).doesNotContain("5932").doesNotContain("业务库");
        assertThat(h.handled).hasValue(1);
    }

    @Test
    void 读企业状态时业务库不可用_5002() {
        App app = h.app(E1, AccessEnv.PROD);
        h.enterprises.down = true;

        assertRejected(h.ping(app).send(), 503, 5002);
        assertThat(h.handled).hasValue(0);
    }

    @Test
    void 网关没有主密钥来源_所有开放接口都是5002_一个也不放行() {
        h.withoutMasterKey();
        App app = h.app(E1, AccessEnv.PROD);

        Reply reply = h.ping(app).send();

        assertRejected(reply, 503, 5002);
        assertThat(reply.raw()).doesNotContain("5934").doesNotContain("主密钥");
        assertThat(h.handled).hasValue(0);
    }

    // ---------------------------------------------------------------- 缓存和 HMAC 次数

    @Test
    void 缓存命中时_一次调用只算一次HMAC_不读库() {
        App app = h.app(E1, AccessEnv.PROD);

        for (int i = 0; i < 50; i++) {
            assertAccepted(h.ping(app).send());
        }

        assertThat(app.key().uses()).as("五十次调用，五十次 HMAC").isEqualTo(50);
        assertThat(h.reader.finds).as("只有第一次读了库").hasValue(1);
        assertThat(h.reader.versionChecks).as("没到核对版本号的时间，一次库都不碰").hasValue(0);
        assertThat(h.enterprises.reads).as("企业状态也只读了一次").hasValue(1);
    }

    @Test
    void 轮换中有两把密钥_一次调用算两次HMAC() {
        App app = h.app(E1, AccessEnv.PROD);
        CountingKey current = new CountingKey("unit-secret-new");
        CountingKey retiring = new CountingKey(app.secret());
        h.replace(app, AccessAppStatus.ROTATING, null, List.of(
                GatewayFakes.key(2, current, LocalDateTime.of(2027, 6, 1, 0, 0)),
                GatewayFakes.key(1, retiring, LocalDateTime.of(2026, 12, 3, 0, 0))));

        for (int i = 0; i < 10; i++) {
            assertAccepted(h.ping(app).send());
        }

        assertThat(current.uses() + retiring.uses()).isEqualTo(20);
    }

    @Test
    void 应用停用以后_最迟过一个核对间隔生效_期间只多一次只取版本号的点查() {
        App app = h.app(E1, AccessEnv.PROD);
        assertAccepted(h.ping(app).send());

        h.replace(app, AccessAppStatus.DISABLED, null, List.of());
        h.advance(Duration.ofMillis(4_999));
        assertAccepted(h.ping(app).send());
        h.advance(Duration.ofMillis(1));
        assertRejected(h.ping(app).send(), 401, 1001);

        assertThat(h.reader.versionChecks).hasValue(1);
        assertThat(h.reader.finds).as("版本号变了才重读").hasValue(2);
    }

    // ---------------------------------------------------------------- 调用日志和计数

    @Test
    void 受理成功的调用_交出一条调用记录_各字段都对_没有请求和响应的内容() {
        App app = h.app(E1, AccessEnv.SANDBOX);

        h.post(app, "/openapi/v1/it/upload").query("x=1").body(FilterHarness.rowsBody(7)).idempotencyKey("B-7").send();

        assertThat(h.callLog.records).hasSize(1);
        AccessCallRecord record = h.callLog.records.get(0);
        assertThat(record.enterpriseId()).isEqualTo(E1);
        assertThat(record.env()).isEqualTo(AccessEnv.SANDBOX);
        assertThat(record.appId()).isEqualTo(app.appId());
        assertThat(record.sourceSystem()).isEqualTo("ERP-NC");
        assertThat(record.calledAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 0));
        assertThat(record.api()).as("不带查询串").isEqualTo("POST /it/upload");
        assertThat(record.batchNo()).isEqualTo("B-7");
        assertThat(record.rowCount()).isEqualTo(7);
        assertThat(record.httpStatus()).isEqualTo(202);
        assertThat(record.resultCode()).isZero();
        assertThat(record.resultMessage()).isEqualTo("已受理");
        assertThat(record.requestId()).isEqualTo("req-unit");
        assertThat(record.callId()).isPositive();
        assertThat(record.toString()).doesNotContain("lineNo").doesNotContain(app.secret());
    }

    @Test
    void 处理方法改了批次号_调用记录里是改过的() {
        App app = h.app(E1, AccessEnv.PROD);
        h.handler = (request, response) -> {
            OpenCall.of(request).batchNo("BATCH-FROM-BODY");
            response.setStatus(202);
            response.getOutputStream().write("{\"code\":0}".getBytes(StandardCharsets.UTF_8));
        };

        h.post(app, "/openapi/v1/it/query").send();

        assertThat(h.callLog.records.get(0).batchNo()).isEqualTo("BATCH-FROM-BODY");
    }

    @Test
    void 被拒的调用也交出记录_带错误码和提示() {
        App app = h.app(E1, AccessEnv.PROD);
        h.enterprises.status.put(E1, "PAUSED");

        h.upload(app, 3).send();
        h.ping(app).header(OpenApiFilter.HEADER_SIGNATURE, "0".repeat(64)).send();

        assertThat(h.callLog.records).extracting(AccessCallRecord::resultCode).containsExactly(3002, 1002);
        assertThat(h.callLog.records).extracting(AccessCallRecord::httpStatus).containsExactly(403, 401);
        assertThat(h.callLog.records.get(0).resultMessage()).isEqualTo("企业已暂停上传");
        assertThat(h.callLog.records.get(0).api()).isEqualTo("POST /it/upload");
        assertThat(h.callLog.records.get(1).api()).isEqualTo("GET /ping");
    }

    @Test
    void 重复提交的也记_提示里写明是重复提交() {
        App app = h.app(E1, AccessEnv.PROD);
        h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1").send();
        h.post(app, "/openapi/v1/it/upload").body(FilterHarness.rowsBody(1)).idempotencyKey("B1").send();

        assertThat(h.callLog.records).hasSize(2);
        assertThat(h.callLog.records.get(1).resultCode()).isZero();
        assertThat(h.callLog.records.get(1).resultMessage()).contains("重复提交");
        assertThat(h.callLog.records.get(1).batchNo()).isEqualTo("B1");
    }

    @Test
    void 没验过签的调用_每个应用每分钟最多记六十条_验过签的不受这个限制() {
        App app = h.app(E1, AccessEnv.PROD);
        App other = h.app(E2, AccessEnv.PROD);

        for (int i = 0; i < 100; i++) {
            h.ping(app).header(OpenApiFilter.HEADER_SIGNATURE, "0".repeat(64)).send();
        }
        assertThat(h.callLog.records).hasSize(60);

        h.ping(other).header(OpenApiFilter.HEADER_SIGNATURE, "0".repeat(64)).send();
        assertThat(h.callLog.records).as("别的应用有自己的额度").hasSize(61);
        for (int i = 0; i < 5; i++) {
            h.ping(app).send();
        }
        assertThat(h.callLog.records).as("验过签的照记").hasSize(66);

        h.advance(Duration.ofMinutes(1));
        h.ping(app).header(OpenApiFilter.HEADER_SIGNATURE, "0".repeat(64)).send();
        assertThat(h.callLog.records).as("下一分钟又能记").hasSize(67);
    }

    @Test
    void 调用记录交不出去_不影响已经给出去的结果_丢了的计数() {
        App app = h.app(E1, AccessEnv.PROD);
        h.callLog.broken = true;

        assertAccepted(h.ping(app).send());
        assertRejected(h.ping(app).header(OpenApiFilter.HEADER_SIGNATURE, "0".repeat(64)).send(), 401, 1002);

        assertThat(h.meter.callLogDropped()).isEqualTo(2);
    }

    @Test
    void 不是开放接口的地址不归这个过滤器管_原样放过去() {
        Reply reply = h.get(null, "/actuator/health").send();

        assertThat(reply.status()).isEqualTo(202);
        assertThat(h.handled).hasValue(1);
        assertThat(h.calls.get(0)).isNull();
        assertThat(h.store.operations).isEmpty();
        assertThat(h.meter.calls()).isEmpty();
    }

    @Test
    void 按错误码计数() {
        App app = h.app(E1, AccessEnv.PROD);
        h.ping(app).send();
        h.ping(app).send();
        h.ping(app).header(OpenApiFilter.HEADER_SIGNATURE, "0".repeat(64)).send();
        h.get(app, "/openapi/v1/no-such").send();

        assertThat(h.meter.calls()).containsEntry(0, 2L).containsEntry(1002, 1L).containsEntry(2101, 1L);
    }

    private static byte[] paddedBody(int bytes) {
        byte[] head = "{\"rows\":[{\"a\":1}],\"pad\":\"".getBytes(StandardCharsets.UTF_8);
        byte[] tail = "\"}".getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[bytes];
        Arrays.fill(body, (byte) 'x');
        System.arraycopy(head, 0, body, 0, head.length);
        System.arraycopy(tail, 0, body, bytes - tail.length, tail.length);
        return body;
    }
}
