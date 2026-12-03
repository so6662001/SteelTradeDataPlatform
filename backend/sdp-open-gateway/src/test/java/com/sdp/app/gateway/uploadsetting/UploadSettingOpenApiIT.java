package com.sdp.app.gateway.uploadsetting;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCallLogCodec;
import com.sdp.app.gateway.it.ItHttp;
import com.sdp.app.gateway.it.ItHttp.Reply;
import com.sdp.app.gateway.uploadsetting.UploadSettingItStack.App;
import com.sdp.common.mq.MqDelivery;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 上传设置查询 GET /openapi/v1/settings（T-M2-03 第二步）：把网关真的起起来，用它自己的只读账号连测试环境的 TiDB，
 * 连真的 Redis 和 RocketMQ，带签名从 HTTP 走到库里的粒度切换表再回来。
 *
 * <p>查的是：字段照原型“接口文档”页；企业、环境、来源系统只取自验签通过的应用（别家的、别的环境的、别的来源系统的看不到，
 * 请求里带什么都不看）；按业务日期判断粒度，不看切换的状态标没标成已生效；返回里没有规格写法声明；
 * 这个接口照样验签、算限流、看企业的板块状态、记调用记录。
 *
 * <p>往共用环境里放的东西见 {@link UploadSettingItStack}，结束时都删掉。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "sdp.gateway.credential-check-interval=0ms",
    "sdp.gateway.enterprise-cache-ttl=0ms",
    "sdp.gateway.call-log.flush-interval=100ms"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class UploadSettingOpenApiIT {

    private static final String SETTINGS = "/openapi/v1/settings";
    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(UploadSettingItStack.FIRST);
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 21, 9, 5);

    private static UploadSettingItStack stack;

    @LocalServerPort
    private int port;

    @BeforeAll
    static void prepare() {
        stack = new UploadSettingItStack();
    }

    @AfterAll
    static void cleanUp() {
        if (stack != null) {
            try {
                stack.deleteOwnRows();
                assertThat(stack.ownRows()).as("测试企业的行删干净了").isZero();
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

    /** 一家状态正常的新企业。每个测试用自己的企业，限流互不影响。 */
    private static long enterprise() {
        long enterpriseId = NEXT_ENTERPRISE.getAndIncrement();
        stack.status(enterpriseId, "NORMAL");
        return enterpriseId;
    }

    private static App app(long enterpriseId, AccessEnv env, String sourceSystem) {
        return stack.app(enterpriseId, env, sourceSystem, CREATED_AT);
    }

    private static String newNonce() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 24);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Shanghai"));
    }

    private Reply get(App app, String pathWithQuery) {
        return get(app, pathWithQuery, Map.of());
    }

    private Reply get(App app, String pathWithQuery, Map<String, String> extra) {
        Map<String, String> headers = new LinkedHashMap<>(
                app.sign("GET", pathWithQuery, System.currentTimeMillis(), newNonce()));
        headers.putAll(extra);
        return ItHttp.send(port, "GET", pathWithQuery, headers, null, false);
    }

    private JsonNode settings(App app) {
        Reply reply = get(app, SETTINGS);
        assertThat(reply.status()).as(reply.text()).isEqualTo(200);
        JsonNode body = reply.json();
        assertThat(body.get("code").asInt()).isZero();
        assertThat(body.size()).as("统一结构正好四个字段").isEqualTo(4);
        assertThat(body.get("requestId").asText()).matches("req-[0-9a-f]{16}").isEqualTo(reply.header("X-Request-Id"));
        assertThat(reply.text()).doesNotContain(app.secret());
        return body.get("data");
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static void assertRejected(Reply reply, int httpStatus, int code, String message) {
        JsonNode body = reply.json();
        assertThat(body.path("code").asInt()).as(reply.text()).isEqualTo(code);
        assertThat(reply.status()).as(reply.text()).isEqualTo(httpStatus);
        assertThat(body.path("message").asText()).startsWith(message);
        assertThat(body.size()).as("统一结构正好四个字段").isEqualTo(4);
        assertThat(body.get("data").isNull()).isTrue();
    }

    // ------------------------------------------------------------------ 内容

    @Test
    void 没有切换过的来源系统_行级_从创建应用那天算起_字段正好是原型列的那几个_没有规格写法声明() {
        App app = app(enterprise(), AccessEnv.PROD, "SRC-HQ");

        JsonNode data = settings(app);

        assertThat(fieldNames(data)).containsExactly("sourceSystem", "grain", "grainEffectiveFrom", "pendingSwitch",
                "priceUpload");
        assertThat(data.get("sourceSystem").asText()).isEqualTo("SRC-HQ");
        assertThat(data.get("grain").asText()).isEqualTo("LINE");
        assertThat(data.get("grainEffectiveFrom").asText()).isEqualTo("2026-09-21");
        assertThat(data.get("pendingSwitch").isNull()).as("没有待生效的切换时写明是 null").isTrue();
        JsonNode price = data.get("priceUpload");
        assertThat(fieldNames(price)).containsExactly("enabled", "scope", "defaults");
        assertThat(price.get("enabled").asBoolean()).isFalse();
        assertThat(price.get("scope").isNull()).isTrue();
        assertThat(price.get("defaults").isNull()).isTrue();
        // 规格写法声明在开放接口里读不读得到还没有定（需求文档 N-93），定了以前不放；reporting 是原型里的“v1.2 计划”
        assertThat(data.toString()).doesNotContain("specWriting").doesNotContain("declaration")
                .doesNotContain("reporting");
    }

    /**
     * T-M2-05：价格上传开着的企业，priceUpload 给出开着、范围、口径默认值。网关用自己的只读账号读价格上传设置表
     * （T-M2-05 加的那条表级授权）。设置是企业一级的：正式、沙箱两个环境、不同来源系统的应用看到的一样。
     * 往价格上传设置表里放的两行用完就删。
     */
    @Test
    void 价格上传开着的企业_给出范围和口径默认值_关着的和没有设过的是未开启_不分环境和来源系统() {
        long open = enterprise();
        long closed = enterprise();
        String insert = "INSERT INTO price_upload_setting (enterprise_id, status, scope_categories, scope_products, "
                + "scope_mills, scope_warehouses, default_tax_included, default_price_term, default_weight_mode, "
                + "terms_confirmed_at, opened_at, opened_by, opened_by_name, closed_at, setting_version, created_at, "
                + "updated_at) VALUES (?, ?, ?, '[]', ?, ?, 0, 'DELIVERED', 'SCALE', NOW(3), NOW(3), 1, '自检', ?, 2, "
                + "NOW(3), NOW(3))";
        try {
            stack.admin().update(insert, open, "ON_SHARE", "[\"MEDIUM_PLATE\",\"PIPE\"]", "[\"730001\"]",
                    "[\"WH01\",\"WH02\"]", null);
            stack.admin().update(insert, closed, "OFF", "[\"PIPE\"]", "[]", "[]", CREATED_AT);

            JsonNode price = settings(app(open, AccessEnv.PROD, "SRC-HQ")).get("priceUpload");
            assertThat(fieldNames(price)).containsExactly("enabled", "scope", "defaults");
            assertThat(price.get("enabled").asBoolean()).isTrue();
            assertThat(fieldNames(price.get("scope"))).containsExactly("categories", "products", "mills",
                    "warehouses");
            assertThat(price.get("scope").get("categories")).extracting(JsonNode::asText)
                    .containsExactly("MEDIUM_PLATE", "PIPE");
            assertThat(price.get("scope").get("products")).as("不限的维度是空数组").isEmpty();
            assertThat(price.get("scope").get("mills")).extracting(JsonNode::asText).containsExactly("730001");
            assertThat(price.get("scope").get("warehouses")).extracting(JsonNode::asText)
                    .containsExactly("WH01", "WH02");
            assertThat(fieldNames(price.get("defaults"))).containsExactly("taxIncluded", "priceTerm", "weightMode");
            assertThat(price.get("defaults").get("taxIncluded").asBoolean()).isFalse();
            assertThat(price.get("defaults").get("priceTerm").asText()).isEqualTo("DELIVERED");
            assertThat(price.get("defaults").get("weightMode").asText()).isEqualTo("磅计");
            assertThat(settings(app(open, AccessEnv.SANDBOX, "SRC-BRANCH")).get("priceUpload"))
                    .as("企业一级的设置：换个环境、换个来源系统看到的一样").isEqualTo(price);

            JsonNode off = settings(app(closed, AccessEnv.PROD, "SRC-HQ")).get("priceUpload");
            assertThat(off.get("enabled").asBoolean()).as("关着的：不给范围和口径").isFalse();
            assertThat(off.get("scope").isNull()).isTrue();
            assertThat(off.get("defaults").isNull()).isTrue();
        } finally {
            stack.admin().update("DELETE FROM price_upload_setting WHERE enterprise_id IN (?, ?)", open, closed);
        }
    }

    @Test
    void 切换过的来源系统_现在的粒度和它的生效业务日期_还没生效的切换_取消了的不算() {
        App app = app(enterprise(), AccessEnv.PROD, "SRC-WX");
        LocalDate today = today();
        stack.grainSwitch(app, "LINE", "DAILY_SUMMARY", today.minusDays(10), "ACTIVE");
        stack.grainSwitch(app, "DAILY_SUMMARY", "LINE", today.plusDays(2), "CANCELLED");
        stack.grainSwitch(app, "DAILY_SUMMARY", "LINE", today.plusDays(5), "PENDING");

        JsonNode data = settings(app);

        assertThat(data.get("grain").asText()).isEqualTo("DAILY_SUMMARY");
        assertThat(data.get("grainEffectiveFrom").asText()).isEqualTo(today.minusDays(10).toString());
        JsonNode pending = data.get("pendingSwitch");
        assertThat(fieldNames(pending)).containsExactly("toGrain", "effectiveDate");
        assertThat(pending.get("toGrain").asText()).isEqualTo("LINE");
        assertThat(pending.get("effectiveDate").asText()).isEqualTo(today.plusDays(5).toString());
    }

    @Test
    void 生效业务日期到了今天_系统还没把它标成已生效_也按新粒度答_不再算待生效() {
        App app = app(enterprise(), AccessEnv.PROD, "SRC-HQ");
        stack.grainSwitch(app, "LINE", "DAILY_SUMMARY", today(), "PENDING");

        JsonNode data = settings(app);

        assertThat(data.get("grain").asText()).isEqualTo("DAILY_SUMMARY");
        assertThat(data.get("grainEffectiveFrom").asText()).isEqualTo(today().toString());
        assertThat(data.get("pendingSwitch").isNull()).isTrue();
    }

    // ------------------------------------------------------------------ 只看得到自己的

    @Test
    void 企业_环境_来源系统只取自验签通过的应用_别的看不到_请求里带什么都不看() {
        long enterpriseId = enterprise();
        long other = enterprise();
        LocalDate today = today();
        App hq = app(enterpriseId, AccessEnv.PROD, "SRC-HQ");
        App wx = app(enterpriseId, AccessEnv.PROD, "SRC-WX");
        App sandbox = app(enterpriseId, AccessEnv.SANDBOX, "SRC-HQ");
        App otherHq = app(other, AccessEnv.PROD, "SRC-HQ");
        stack.grainSwitch(wx, "LINE", "DAILY_SUMMARY", today.minusDays(3), "ACTIVE");
        stack.grainSwitch(sandbox, "LINE", "DAILY_SUMMARY", today.plusDays(1), "PENDING");
        stack.grainSwitch(otherHq, "LINE", "DAILY_SUMMARY", today.minusDays(7), "ACTIVE");

        JsonNode mine = settings(hq);
        assertThat(mine.get("sourceSystem").asText()).isEqualTo("SRC-HQ");
        assertThat(mine.get("grain").asText()).as("同一家企业别的来源系统、沙箱环境、别家企业的切换都不算").isEqualTo("LINE");
        assertThat(mine.get("pendingSwitch").isNull()).isTrue();

        assertThat(settings(wx).get("grain").asText()).isEqualTo("DAILY_SUMMARY");
        JsonNode sandboxData = settings(sandbox);
        assertThat(sandboxData.get("grain").asText()).isEqualTo("LINE");
        assertThat(sandboxData.get("pendingSwitch").get("effectiveDate").asText())
                .isEqualTo(today.plusDays(1).toString());
        assertThat(settings(otherHq).get("grainEffectiveFrom").asText()).isEqualTo(today.minusDays(7).toString());

        // 查询串、请求头里指别的企业、别的来源系统、别的环境：验签照过（签的是原样的路径），内容还是自己的
        String pointed = SETTINGS + "?sourceSystem=SRC-WX&enterpriseId=" + other + "&env=SANDBOX";
        Reply reply = get(hq, pointed, Map.of("X-Enterprise-Id", String.valueOf(other), "X-Source-System", "SRC-WX"));
        assertThat(reply.status()).as(reply.text()).isEqualTo(200);
        assertThat(reply.json().get("data")).isEqualTo(mine);
    }

    // ------------------------------------------------------------------ 网关的公共检查照样做

    @Test
    void 签名不对是1002_企业已暂停照样能查_已退出是3002() {
        App app = app(enterprise(), AccessEnv.PROD, "SRC-HQ");

        assertRejected(get(app, SETTINGS, Map.of("X-Signature", "0".repeat(64))), 401, 1002, "签名错误");
        assertRejected(get(app, SETTINGS, Map.of("X-App-Key", "hy00000000000000")), 401, 1001, "密钥无效或应用已停用");

        stack.status(app.enterpriseId(), "PAUSED");
        assertThat(settings(app).get("grain").asText()).isEqualTo("LINE");

        stack.status(app.enterpriseId(), "EXITED");
        assertRejected(get(app, SETTINGS), 403, 3002, "企业已退出或在退出冷静期");
    }

    @Test
    void 算限流_超了是4001_带RetryAfter() {
        long enterpriseId = enterprise();
        // 每分钟 120 次：桶里最多两个，半秒补一个
        stack.ratePerMinute(enterpriseId, 120);
        App app = app(enterpriseId, AccessEnv.PROD, "SRC-HQ");

        List<Reply> replies = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            replies.add(get(app, SETTINGS));
        }

        long accepted = replies.stream().filter(reply -> reply.status() == 200).count();
        assertThat(accepted).isBetween(2L, 4L);
        Reply limited = replies.stream().filter(reply -> reply.status() != 200).findFirst().orElseThrow();
        assertRejected(limited, 429, 4001, "调用过于频繁");
        assertThat(limited.header("Retry-After")).isEqualTo("1");
    }

    @Test
    void 调用记录发到了消息队列_接口名是设置查询_Redis里的键都在自己的前缀下() {
        App app = app(enterprise(), AccessEnv.SANDBOX, "SRC-HQ");

        settings(app);

        List<AccessCallRecord> mine = new ArrayList<>();
        long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
        while (mine.isEmpty() && System.nanoTime() < deadline) {
            List<MqDelivery> batch = stack.mqClient().poll(UploadSettingItStack.callLogTopic(),
                    UploadSettingItStack.callLogGroup(), 32, Duration.ofMillis(200));
            for (MqDelivery message : batch) {
                AccessCallLogCodec.decode(message.body()).stream()
                        .filter(record -> record.enterpriseId() == app.enterpriseId()).forEach(mine::add);
            }
            if (!batch.isEmpty()) {
                stack.mqClient().commit(UploadSettingItStack.callLogGroup(), batch);
            }
        }

        assertThat(mine).hasSize(1);
        AccessCallRecord record = mine.get(0);
        assertThat(record.success()).isTrue();
        assertThat(record.api()).isEqualTo("GET /settings");
        assertThat(record.env()).isEqualTo(AccessEnv.SANDBOX);
        assertThat(record.appId()).isEqualTo(app.appId());
        assertThat(record.sourceSystem()).isEqualTo("SRC-HQ");
        assertThat(record.httpStatus()).isEqualTo(200);
        assertThat(record.rowCount()).isNull();

        assertThat(stack.redisPrefix()).startsWith("it:ups:");
        assertThat(UploadSettingItStack.topics()).as("主题名带这条线的记号和这一次运行的随机串").hasSize(3)
                .allMatch(topic -> topic.matches("IT_UPS_GW_[0-9A-F]{8}_[A-Z_]+"));
        assertThat(UploadSettingItStack.callLogGroup()).matches("GID_IT_UPS_GW_[0-9A-F]{8}_LOG");
        assertThat(stack.redisKeys()).isNotEmpty().allMatch(key -> key.startsWith(stack.redisPrefix()));
    }
}
