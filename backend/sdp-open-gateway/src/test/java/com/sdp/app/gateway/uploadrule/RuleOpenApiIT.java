package com.sdp.app.gateway.uploadrule;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCallLogCodec;
import com.sdp.app.gateway.it.ItHttp;
import com.sdp.app.gateway.it.ItHttp.Reply;
import com.sdp.app.gateway.uploadrule.UploadRuleItStack.App;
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
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 生效规则拉取 GET /openapi/v1/rules/effective（T-M2-04，US-S02）：把网关真的起起来，用它自己的只读账号连测试环境的 TiDB，
 * 连真的 Redis 和 RocketMQ，带签名从 HTTP 走到库里的规则版本表再回来。
 *
 * <p>查的是：字段照原型“接口文档”页；企业只取自验签通过的应用（别家的看不到，请求里带什么都不看），规则不分环境、不分来源系统；
 * 执行哪个版本只看生效时间，不看状态标没标成已生效；草稿不算；erpOnly 跟着调用的来源系统今天的粒度走；
 * 这个接口照样验签、算限流、看企业的板块状态、记调用记录。
 *
 * <p>往共用环境里放的东西见 {@link UploadRuleItStack}，结束时都删掉。待生效的版本生效时间都在明天以后
 * （业务后台到期生效的任务读的也是这张表）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "sdp.gateway.credential-check-interval=0ms",
    "sdp.gateway.enterprise-cache-ttl=0ms",
    "sdp.gateway.call-log.flush-interval=100ms"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class RuleOpenApiIT {

    private static final String RULES = "/openapi/v1/rules/effective";
    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(UploadRuleItStack.FIRST);
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 21, 9, 5);
    private static final String CATEGORY_AND_DATE = "[{\"mode\":\"INCLUDE\",\"dim\":\"CATEGORY\",\"op\":\"IN\","
            + "\"values\":[\"CONSTRUCTION_STEEL\",\"HOT_ROLLED_COIL\"],\"labels\":[\"建筑钢材\",\"热轧板卷\"]},"
            + "{\"mode\":\"INCLUDE\",\"dim\":\"BIZ_DATE_FROM\",\"op\":\"GTE\",\"values\":[\"2025-10-01\"]},"
            + "{\"mode\":\"EXCLUDE\",\"dim\":\"LINE_WEIGHT\",\"op\":\"GT\",\"values\":[\"500\"]},"
            + "{\"mode\":\"EXCLUDE\",\"dim\":\"WAREHOUSE\",\"op\":\"IN\",\"values\":[\"WH-03\"]}]";
    private static final String ONLY_WAREHOUSE = "[{\"mode\":\"EXCLUDE\",\"dim\":\"WAREHOUSE\",\"op\":\"IN\","
            + "\"values\":[\"WH-09\"]}]";

    private static UploadRuleItStack stack;

    @LocalServerPort
    private int port;

    @BeforeAll
    static void prepare() {
        stack = new UploadRuleItStack();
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

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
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

    private JsonNode rules(App app, String query) {
        Reply reply = get(app, RULES + query);
        assertThat(reply.status()).as(reply.text()).isEqualTo(200);
        JsonNode body = reply.json();
        assertThat(body.get("code").asInt()).isZero();
        assertThat(body.size()).as("统一结构正好四个字段").isEqualTo(4);
        assertThat(body.get("requestId").asText()).matches("req-[0-9a-f]{16}").isEqualTo(reply.header("X-Request-Id"));
        assertThat(reply.text()).doesNotContain(app.secret());
        JsonNode data = body.get("data");
        assertThat(fieldNames(data)).containsExactly("version", "effectiveFrom", "dataType", "include", "exclude");
        return data;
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
    void 从来没有设过规则的企业_版本和生效时间写明是null_两组条件是空数组() {
        App app = app(enterprise(), AccessEnv.PROD, "SRC-HQ");

        for (String query : List.of("", "?dataType=SALES", "?dataType=INVENTORY")) {
            JsonNode data = rules(app, query);
            assertThat(data.get("version").isNull()).as("没有规则时版本号是 null").isTrue();
            assertThat(data.get("effectiveFrom").isNull()).isTrue();
            assertThat(data.get("dataType").asText()).isEqualTo(query.endsWith("INVENTORY") ? "INVENTORY" : "SALES");
            assertThat(data.get("include").isArray()).isTrue();
            assertThat(data.get("include")).isEmpty();
            assertThat(data.get("exclude").isArray()).isTrue();
            assertThat(data.get("exclude")).isEmpty();
        }
    }

    @Test
    void 有规则的企业_字段照原型_取值是字符串_有名称的带labels_销售和库存各是各的() {
        long enterpriseId = enterprise();
        App app = app(enterpriseId, AccessEnv.PROD, "SRC-HQ");
        stack.ruleVersion(enterpriseId, "SALES", 7, "ACTIVE", LocalDateTime.of(2026, 11, 10, 0, 0),
                CATEGORY_AND_DATE, 4);
        stack.ruleVersion(enterpriseId, "INVENTORY", 2, "ACTIVE", LocalDateTime.of(2026, 10, 8, 9, 30),
                ONLY_WAREHOUSE, 1);

        JsonNode sales = rules(app, "");

        assertThat(sales.get("version").asText()).isEqualTo("v7");
        assertThat(sales.get("effectiveFrom").asText()).isEqualTo("2026-11-10T00:00:00+08:00");
        assertThat(sales.get("dataType").asText()).isEqualTo("SALES");
        JsonNode include = sales.get("include");
        assertThat(include).hasSize(2);
        assertThat(fieldNames(include.get(0))).containsExactly("dim", "op", "values", "labels", "erpOnly");
        assertThat(include.get(0).get("dim").asText()).isEqualTo("category");
        assertThat(include.get(0).get("op").asText()).isEqualTo("IN");
        assertThat(include.get(0).get("values").toString()).isEqualTo("[\"CONSTRUCTION_STEEL\",\"HOT_ROLLED_COIL\"]");
        assertThat(include.get(0).get("labels").toString()).isEqualTo("[\"建筑钢材\",\"热轧板卷\"]");
        assertThat(include.get(0).get("erpOnly").asBoolean()).isFalse();
        assertThat(fieldNames(include.get(1))).as("没有名称的条件没有 labels").containsExactly("dim", "op", "values",
                "erpOnly");
        assertThat(include.get(1).get("dim").asText()).isEqualTo("bizDate");
        assertThat(include.get(1).get("op").asText()).isEqualTo("GTE");
        assertThat(include.get(1).get("values").toString()).isEqualTo("[\"2025-10-01\"]");
        JsonNode exclude = sales.get("exclude");
        assertThat(exclude).hasSize(2);
        assertThat(exclude.get(0).get("dim").asText()).isEqualTo("lineWeight");
        assertThat(exclude.get(0).get("op").asText()).isEqualTo("GT");
        assertThat(exclude.get(0).get("values").toString()).as("数字也写成字符串").isEqualTo("[\"500\"]");
        assertThat(exclude.get(0).get("erpOnly").asBoolean()).as("这个来源系统是行级上传，平台也能按单笔吨位过滤").isFalse();
        assertThat(exclude.get(1).get("dim").asText()).isEqualTo("warehouse");
        assertThat(exclude.get(1).get("values").toString()).isEqualTo("[\"WH-03\"]");

        JsonNode inventory = rules(app, "?dataType=INVENTORY");
        assertThat(inventory.get("version").asText()).isEqualTo("v2");
        assertThat(inventory.get("effectiveFrom").asText()).isEqualTo("2026-10-08T09:30:00+08:00");
        assertThat(inventory.get("include")).isEmpty();
        assertThat(inventory.get("exclude")).hasSize(1);
        assertThat(inventory.get("exclude").get(0).get("values").toString()).isEqualTo("[\"WH-09\"]");
    }

    @Test
    void 执行哪个版本只看生效时间_不看状态_草稿不算_at可以查过去和将来的某一刻() {
        long enterpriseId = enterprise();
        App app = app(enterpriseId, AccessEnv.PROD, "SRC-HQ");
        LocalDateTime second = now().minusDays(3).withNano(0);
        LocalDateTime third = now().plusDays(3).withNano(0);
        // 状态列不参与判断：第 1 版还标着生效中（标状态的任务没来得及把它标成已失效），第 2 版的生效时间更晚，按第 2 版答。
        // 不往正式表里放“已经到期的待生效”：业务后台到期生效的任务读的也是这张表
        stack.ruleVersion(enterpriseId, "SALES", 1, "ACTIVE", LocalDateTime.of(2026, 10, 1, 0, 0), "[]", 0);
        stack.ruleVersion(enterpriseId, "SALES", 2, "ACTIVE", second, ONLY_WAREHOUSE, 1);

        assertThat(rules(app, "").get("version").asText()).isEqualTo("v2");
        assertThat(rules(app, "").get("exclude")).hasSize(1);

        JsonNode before = rules(app, "?at=2026-10-05T12:00:00");
        assertThat(before.get("version").asText()).isEqualTo("v1");
        assertThat(before.get("effectiveFrom").asText()).isEqualTo("2026-10-01T00:00:00+08:00");
        assertThat(before.get("exclude")).as("第 1 版是空规则：全量上传").isEmpty();
        assertThat(rules(app, "?at=2026-09-30T23:59:59").get("version").isNull()).as("第 1 版生效以前没有规则").isTrue();
        // 带时区的写法：2026-09-30T16:00:00Z 就是东八区的 10 月 1 日零点，正好是第 1 版生效的那一刻
        assertThat(rules(app, "?at=2026-09-30T16:00:00Z").get("version").asText()).isEqualTo("v1");
        assertThat(rules(app, "?at=2026-09-30T15:59:59Z").get("version").isNull()).isTrue();
        assertThat(rules(app, "?at=2026-10-01T00:00:00%2B08:00").get("version").asText()).isEqualTo("v1");

        // 再放一个草稿：草稿没有生效时间，现在、将来都不算
        stack.draft(enterpriseId, "SALES", CATEGORY_AND_DATE, 4);

        assertThat(rules(app, "").get("version").asText()).isEqualTo("v2");
        assertThat(rules(app, "?at=" + third.plusHours(1)).get("version").asText()).isEqualTo("v2");

        // 草稿保存成三天后生效的第 3 版
        stack.admin().update("UPDATE upload_rule_version SET status = 'PENDING', version_no = 3, effective_at = ? "
                + "WHERE enterprise_id = ? AND status = 'DRAFT'", third, enterpriseId);

        assertThat(rules(app, "").get("version").asText()).as("待生效的版本现在不执行").isEqualTo("v2");
        JsonNode later = rules(app, "?at=" + third.plusHours(1));
        assertThat(later.get("version").asText()).as("问将来的某一刻，已保存、到那时会生效的版本也算").isEqualTo("v3");
        assertThat(later.get("effectiveFrom").asText()).startsWith(third.toLocalDate().toString());
        assertThat(later.get("include")).hasSize(2);
    }

    @Test
    void erpOnly跟着调用的来源系统今天的粒度走_日汇总的来源系统单笔吨位只能在ERP端过滤() {
        long enterpriseId = enterprise();
        App line = app(enterpriseId, AccessEnv.PROD, "SRC-HQ");
        App summary = app(enterpriseId, AccessEnv.PROD, "SRC-WX");
        stack.grainSwitch(summary, "LINE", "DAILY_SUMMARY", today().minusDays(10), "ACTIVE");
        stack.ruleVersion(enterpriseId, "SALES", 1, "ACTIVE", LocalDateTime.of(2026, 11, 10, 0, 0),
                CATEGORY_AND_DATE, 4);

        JsonNode forLine = rules(line, "");
        JsonNode forSummary = rules(summary, "");

        assertThat(forLine.get("exclude").get(0).get("erpOnly").asBoolean()).isFalse();
        assertThat(forSummary.get("version")).isEqualTo(forLine.get("version"));
        assertThat(forSummary.get("exclude").get(0).get("dim").asText()).isEqualTo("lineWeight");
        assertThat(forSummary.get("exclude").get(0).get("erpOnly").asBoolean())
                .as("日汇总记录里没有单笔吨位，平台入口没法再过滤").isTrue();
        assertThat(forSummary.get("exclude").get(1).get("erpOnly").asBoolean()).as("仓库条件平台照样能过滤").isFalse();
        assertThat(forSummary.get("include").get(0).get("erpOnly").asBoolean()).isFalse();
    }

    // ------------------------------------------------------------------ 只看得到自己的

    @Test
    void 企业只取自验签通过的应用_别家的看不到_请求里带什么都不看_规则不分环境() {
        long enterpriseId = enterprise();
        long other = enterprise();
        App mine = app(enterpriseId, AccessEnv.PROD, "SRC-HQ");
        App sandbox = app(enterpriseId, AccessEnv.SANDBOX, "SRC-HQ");
        App others = app(other, AccessEnv.PROD, "SRC-HQ");
        stack.ruleVersion(enterpriseId, "SALES", 4, "ACTIVE", LocalDateTime.of(2026, 11, 10, 0, 0),
                CATEGORY_AND_DATE, 4);
        stack.ruleVersion(other, "SALES", 9, "ACTIVE", LocalDateTime.of(2026, 11, 1, 0, 0), ONLY_WAREHOUSE, 1);

        JsonNode data = rules(mine, "");
        assertThat(data.get("version").asText()).isEqualTo("v4");
        assertThat(rules(others, "").get("version").asText()).isEqualTo("v9");
        assertThat(rules(sandbox, "")).as("规则按企业配置，沙箱的应用拿到的是同一份").isEqualTo(data);

        // 查询串、请求头里指别的企业：验签照过（签的是原样的路径），内容还是自己的
        Reply reply = get(mine, RULES + "?enterpriseId=" + other + "&sourceSystem=SRC-WX",
                Map.of("X-Enterprise-Id", String.valueOf(other)));
        assertThat(reply.status()).as(reply.text()).isEqualTo(200);
        assertThat(reply.json().get("data")).isEqualTo(data);
    }

    // ------------------------------------------------------------------ 参数和网关的公共检查

    @Test
    void 参数写得不对是2003_带出是哪个参数() {
        App app = app(enterprise(), AccessEnv.PROD, "SRC-HQ");

        assertRejected(get(app, RULES + "?dataType=PRICE"), 400, 2003, "字段类型或格式错误：dataType");
        assertRejected(get(app, RULES + "?dataType=sales"), 400, 2003, "字段类型或格式错误：dataType");
        assertRejected(get(app, RULES + "?at=2026-11-10"), 400, 2003, "字段类型或格式错误：at");
        assertRejected(get(app, RULES + "?at=tomorrow"), 400, 2003, "字段类型或格式错误：at");
        assertRejected(get(app, RULES + "?at="), 400, 2003, "字段类型或格式错误：at");
    }

    @Test
    void 签名不对是1002_企业已暂停照样能查_已退出是3002() {
        App app = app(enterprise(), AccessEnv.PROD, "SRC-HQ");

        assertRejected(get(app, RULES, Map.of("X-Signature", "0".repeat(64))), 401, 1002, "签名错误");
        assertRejected(get(app, RULES, Map.of("X-App-Key", "hy00000000000000")), 401, 1001, "密钥无效或应用已停用");

        stack.status(app.enterpriseId(), "PAUSED");
        assertThat(rules(app, "").get("version").isNull()).isTrue();

        stack.status(app.enterpriseId(), "EXITED");
        assertRejected(get(app, RULES), 403, 3002, "企业已退出或在退出冷静期");
    }

    @Test
    void 算限流_超了是4001_带RetryAfter() {
        long enterpriseId = enterprise();
        // 每分钟 120 次：桶里最多两个，半秒补一个
        stack.ratePerMinute(enterpriseId, 120);
        App app = app(enterpriseId, AccessEnv.PROD, "SRC-HQ");

        List<Reply> replies = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            replies.add(get(app, RULES));
        }

        long accepted = replies.stream().filter(reply -> reply.status() == 200).count();
        assertThat(accepted).isBetween(2L, 4L);
        Reply limited = replies.stream().filter(reply -> reply.status() != 200).findFirst().orElseThrow();
        assertRejected(limited, 429, 4001, "调用过于频繁");
        assertThat(limited.header("Retry-After")).isEqualTo("1");
    }

    @Test
    @Timeout(120)
    void 调用记录发到了消息队列_接口名是规则拉取_主题和键都带这条线的记号() {
        App app = app(enterprise(), AccessEnv.SANDBOX, "SRC-HQ");

        rules(app, "?dataType=INVENTORY");

        List<AccessCallRecord> mine = new ArrayList<>();
        long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
        while (mine.isEmpty() && System.nanoTime() < deadline) {
            List<MqDelivery> batch = stack.mqClient().poll(UploadRuleItStack.callLogTopic(),
                    UploadRuleItStack.callLogGroup(), 32, Duration.ofMillis(200));
            for (MqDelivery message : batch) {
                AccessCallLogCodec.decode(message.body()).stream()
                        .filter(record -> record.enterpriseId() == app.enterpriseId()).forEach(mine::add);
            }
            if (!batch.isEmpty()) {
                stack.mqClient().commit(UploadRuleItStack.callLogGroup(), batch);
            }
        }

        assertThat(mine).hasSize(1);
        AccessCallRecord record = mine.get(0);
        assertThat(record.success()).isTrue();
        assertThat(record.api()).isEqualTo("GET /rules/effective");
        assertThat(record.env()).isEqualTo(AccessEnv.SANDBOX);
        assertThat(record.appId()).isEqualTo(app.appId());
        assertThat(record.httpStatus()).isEqualTo(200);
        assertThat(record.rowCount()).as("这个接口不收数据，没有行数").isNull();

        assertThat(stack.redisPrefix()).startsWith("it:rul:");
        assertThat(UploadRuleItStack.topics()).as("主题名带这条线的记号和这个测试进程的记号").hasSize(3)
                .allMatch(topic -> topic.startsWith("IT_RUL_GW_"));
        assertThat(UploadRuleItStack.callLogGroup()).startsWith("GID_IT_RUL_GW_LOG_");
        assertThat(stack.redisKeys()).isNotEmpty().allMatch(key -> key.startsWith(stack.redisPrefix()));
    }
}
