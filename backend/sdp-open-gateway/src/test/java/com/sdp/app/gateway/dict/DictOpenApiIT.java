package com.sdp.app.gateway.dict;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCallLogCodec;
import com.sdp.app.gateway.dict.DictGatewayItStack.App;
import com.sdp.app.gateway.it.ItHttp;
import com.sdp.app.gateway.it.ItHttp.Reply;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.mq.MqDelivery;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictAssembler;
import com.sdp.masterdata.dict.DictContent;
import com.sdp.masterdata.dict.persistence.biz.JdbcDictSourceStore;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 字典下发 GET /openapi/v1/dicts/{type} 从头到尾走一遍：真的把网关起起来，网关用它自己的只读账号（sdp_gateway）
 * 连测试环境的 TiDB、连真的 Redis 和 RocketMQ，测试用真的 HTTP 请求带签名去调——验签、白名单、企业状态、限流都走过，
 * 一直到字典模块从业务库把字典读出来、放进两级缓存、返回给调用方。
 *
 * <p>字典的内容是测试环境里现有的（迁移里的初始数据加种子），这里一行主数据都不写。拿到的内容和契约、和独立读出来的一份对：
 * <ul>
 *   <li>和契约对：九种字典的每一条都按契约里对应的 OpenDict 开头的结构逐个字段核对（字段不能多、必填不能少、类型要对）；</li>
 *   <li>和独立读出来的一份对：测试用迁移账号另外装配一遍同一种字典，网关给的条目要和它一模一样。</li>
 * </ul>
 *
 * <p>往共用环境里放的东西见 {@link DictGatewayItStack}，结束时都删掉，最后一步查过没有留下。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "sdp.gateway.credential-check-interval=0ms",
    "sdp.gateway.enterprise-cache-ttl=0ms",
    "sdp.gateway.call-log.flush-interval=100ms"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class DictOpenApiIT {

    private static final String DICTS = "/openapi/v1/dicts/";
    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(DictGatewayItStack.FIRST);
    private static final OpenDictContract CONTRACT = OpenDictContract.load();

    private static DictGatewayItStack stack;
    /** 对照用：迁移账号独立装配字典（不经网关、不经缓存）。 */
    private static DictAssembler reference;

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper json;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate gatewayJdbc;

    @BeforeAll
    static void start() {
        stack = new DictGatewayItStack();
        reference = new DictAssembler(new JdbcDictSourceStore(stack.admin()),
                new TransactionTemplate(new DataSourceTransactionManager(stack.adminDataSource())));
    }

    @AfterAll
    static void stop() {
        if (stack == null) {
            return;
        }
        try {
            stack.cleanUp();
            assertThat(stack.ownRows()).as("这个测试的企业在正式表里留下的行").isZero();
            assertThat(stack.redisKeys()).as("这个测试在 Redis 里留下的键").isEmpty();
            assertThat(stack.mqLeftovers()).as("这个测试在消息服务里留下的主题和消费组").isEmpty();
        } finally {
            stack.close();
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        if (stack == null) {
            stack = new DictGatewayItStack();
        }
        stack.register(registry);
    }

    // ------------------------------------------------------------------ 辅助

    /** 一家状态正常的新企业。每个测试用自己的企业，限流互不影响。 */
    private static long enterprise() {
        long enterpriseId = NEXT_ENTERPRISE.getAndIncrement();
        stack.status(enterpriseId, "NORMAL");
        return enterpriseId;
    }

    private static App app(AccessEnv env) {
        return stack.app(enterprise(), env);
    }

    private static String newNonce() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 24);
    }

    private Reply get(App app, String pathWithQuery) {
        return ItHttp.send(port, "GET", pathWithQuery,
                app.sign("GET", pathWithQuery, System.currentTimeMillis(), newNonce()), null, false);
    }

    private Reply dict(App app, String type) {
        return get(app, DICTS + type);
    }

    private static void assertOk(Reply reply) {
        assertThat(reply.status()).as(reply.text()).isEqualTo(200);
        assertThat(reply.code()).as(reply.text()).isZero();
        assertThat(reply.json().path("requestId").asText()).matches("req-[0-9a-f]{16}");
    }

    private static void assertRejected(Reply reply, int status, int code, String message) {
        assertThat(reply.status()).as(reply.text()).isEqualTo(status);
        assertThat(reply.code()).as(reply.text()).isEqualTo(code);
        assertThat(reply.json().path("message").asText()).isEqualTo(message);
        assertThat(reply.json().path("data").isNull() || reply.json().path("data").isMissingNode())
                .as("出错时没有 data：" + reply.text()).isTrue();
        assertThat(reply.json().path("requestId").asText()).matches("req-[0-9a-f]{16}");
    }

    /** 独立装配出来的条目，按网关同一个 JSON 写法转成树。 */
    private JsonNode referenceItems(DictContent content) throws Exception {
        return json.readTree(json.writeValueAsString(content.items()));
    }

    // ------------------------------------------------------------------ 九种字典

    @ParameterizedTest
    @EnumSource(DictType.class)
    void 九种字典各查一次_签名通过_拿到现行版本和全部条目_每一条都符合契约_和独立读出来的一样(DictType type) throws Exception {
        App app = app(AccessEnv.PROD);
        DictContent expected = reference.load(type);

        Reply reply = dict(app, type.code());

        assertOk(reply);
        JsonNode data = reply.json().path("data");
        List<String> fields = new ArrayList<>();
        data.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly("type", "version", "changed", "items");
        assertThat(data.path("type").asText()).isEqualTo(type.code());
        assertThat(data.path("version").asText()).isEqualTo(expected.version()).isNotBlank();
        assertThat(data.path("changed").asBoolean()).isTrue();

        JsonNode items = data.path("items");
        assertThat(items.isArray()).isTrue();
        assertThat(items.size()).as(type.code() + " 的条目数").isEqualTo(expected.items().size()).isPositive();
        assertThat(json.readTree(json.writeValueAsString(items))).as(type.code() + " 的条目和独立读出来的一样")
                .isEqualTo(referenceItems(expected));

        List<String> problems = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            problems.addAll(CONTRACT.check(items.get(i), CONTRACT.itemSchema(type.code()),
                    type.code() + ".items[" + i + "]"));
        }
        assertThat(problems).as(type.code() + " 的条目不符合契约里的 "
                + OpenDictContract.ITEM_SCHEMAS.get(type.code()) + "：\n  "
                + String.join("\n  ", problems.subList(0, Math.min(20, problems.size()))) + "\n").isEmpty();
    }

    @Test
    void 生产厂家与品牌字典_不带品牌归属企业的信息_网关的账号也读不到那几列() {
        Reply reply = dict(app(AccessEnv.PROD), "mill");

        assertOk(reply);
        assertThat(reply.text()).doesNotContainIgnoringCase("owner").doesNotContain("linkNote")
                .doesNotContain("enterpriseId");
        assertThatThrownBy(() -> gatewayJdbc.queryForList(
                "SELECT brand_id, owner_enterprise_id FROM md_brand WHERE brand_id > 0 LIMIT 1"))
                .rootCause().hasMessageContaining("command denied").hasMessageContaining("owner_enterprise_id");
    }

    // ------------------------------------------------------------------ sinceVersion

    @Test
    void 带上现行的版本号_没有变化_不给条目_版本号不一样或者没带_给全部条目() {
        App app = app(AccessEnv.PROD);
        JsonNode first = dict(app, "bands").json().path("data");
        String version = first.path("version").asText();
        assertThat(first.path("items").size()).isPositive();

        Reply same = get(app, DICTS + "bands?sinceVersion=" + version);
        assertOk(same);
        JsonNode unchanged = same.json().path("data");
        assertThat(unchanged.path("type").asText()).isEqualTo("bands");
        assertThat(unchanged.path("version").asText()).isEqualTo(version);
        assertThat(unchanged.path("changed").asBoolean()).isFalse();
        assertThat(unchanged.path("items").isArray()).isTrue();
        assertThat(unchanged.path("items")).isEmpty();

        Reply older = get(app, DICTS + "bands?sinceVersion=2020.01.01");
        assertOk(older);
        assertThat(older.json().path("data").path("changed").asBoolean()).isTrue();
        assertThat(older.json().path("data").path("version").asText()).isEqualTo(version);
        assertThat(older.json().path("data").path("items")).isEqualTo(first.path("items"));
    }

    @Test
    void 拼了后缀的版本号原样带回来_也认得出没有变化() {
        App app = app(AccessEnv.SANDBOX);
        for (String type : List.of("region", "enum", "dimension-templates")) {
            String version = dict(app, type).json().path("data").path("version").asText();
            assertThat(version).as(type).matches("[0-9A-Za-z][0-9A-Za-z._-]*");

            JsonNode again = get(app, DICTS + type + "?sinceVersion=" + version).json().path("data");

            assertThat(again.path("changed").asBoolean()).as(type).isFalse();
            assertThat(again.path("items")).as(type).isEmpty();
        }
    }

    @Test
    void 字典是平台级的_沙箱和正式环境_两家企业拿到的一样() {
        JsonNode prod = dict(app(AccessEnv.PROD), "category").json().path("data");
        JsonNode sandbox = dict(app(AccessEnv.SANDBOX), "category").json().path("data");

        assertThat(prod.path("items").size()).isPositive();
        assertThat(sandbox).isEqualTo(prod);
    }

    // ------------------------------------------------------------------ 参数不对

    @Test
    void 字典类型不对_2003_不带字典模块自己的错误码() {
        App app = app(AccessEnv.PROD);

        for (String type : List.of("nope", "BANDS", "band", "dimension_values")) {
            Reply reply = dict(app, type);

            assertRejected(reply, 400, 2003, "字段类型或格式错误：type");
            assertThat(reply.text()).as(type).doesNotContain("2901").doesNotContain("字典类型不对");
        }
    }

    @Test
    void 版本号的写法不对_2003_不带字典模块自己的错误码() {
        App app = app(AccessEnv.PROD);

        for (String query : List.of("sinceVersion=", "sinceVersion=2026%2F11%2F01", "sinceVersion=.2026",
                "sinceVersion=" + "1".repeat(41), "sinceVersion=2026.11.01%20")) {
            Reply reply = get(app, DICTS + "category?" + query);

            assertRejected(reply, 400, 2003, "字段类型或格式错误：sinceVersion");
            assertThat(reply.text()).as(query).doesNotContain("2902").doesNotContain("版本号");
        }
        // 写法对、只是没有过这一版的版本号不算错：就是“和现行的不一样”
        assertOk(get(app, DICTS + "category?sinceVersion=" + "1".repeat(40)));
    }

    // ------------------------------------------------------------------ 验签、企业状态

    @Test
    void 签名不对_1002_没有带签名的请求头_1002_拿不到字典() {
        App app = app(AccessEnv.PROD);
        String path = DICTS + "category";

        Map<String, String> wrong = new LinkedHashMap<>(app.sign("GET", path, System.currentTimeMillis(), newNonce()));
        wrong.put("X-Signature", "0".repeat(64));
        Reply rejected = ItHttp.send(port, "GET", path, wrong, null, false);
        assertRejected(rejected, 401, 1002, "签名错误");
        assertThat(rejected.text()).doesNotContain("items");

        // 签的是另一种字典的地址，拿来查这一种
        Reply other = ItHttp.send(port, "GET", path,
                app.sign("GET", DICTS + "material", System.currentTimeMillis(), newNonce()), null, false);
        assertRejected(other, 401, 1002, "签名错误");

        Map<String, String> missing = new LinkedHashMap<>(app.sign("GET", path, System.currentTimeMillis(),
                newNonce()));
        missing.remove("X-Signature");
        assertThat(ItHttp.send(port, "GET", path, missing, null, false).code()).isEqualTo(1002);
    }

    @Test
    void 企业已暂停上传_在退出冷静期_仍然可以查字典_已退出的不行() {
        long enterpriseId = enterprise();
        App app = stack.app(enterpriseId, AccessEnv.PROD);

        stack.status(enterpriseId, "PAUSED");
        assertOk(dict(app, "units"));
        stack.status(enterpriseId, "EXITING");
        assertOk(dict(app, "units"));
        stack.status(enterpriseId, "EXITED");
        Reply exited = dict(app, "units");
        assertThat(exited.status()).isEqualTo(403);
        assertThat(exited.code()).isEqualTo(3002);
        assertThat(exited.text()).doesNotContain("items");
    }

    // ------------------------------------------------------------------ 限流

    @Test
    void 查字典算限流_超过了_4001_带RetryAfter() {
        long enterpriseId = enterprise();
        // 每分钟 120 次：桶里最多两个，半秒补一个
        stack.ratePerMinute(enterpriseId, 120);
        App app = stack.app(enterpriseId, AccessEnv.PROD);

        List<Reply> replies = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            replies.add(dict(app, "units"));
        }

        long accepted = replies.stream().filter(reply -> reply.status() == 200).count();
        // 六次请求前后不到一秒半，最多放行“桶里的两个加上这期间补的两个”
        assertThat(accepted).isBetween(2L, 4L);
        Reply limited = replies.stream().filter(reply -> reply.status() != 200).findFirst().orElseThrow();
        assertRejected(limited, 429, 4001, "调用过于频繁");
        assertThat(limited.header("Retry-After")).isEqualTo("1");
        assertThat(stack.redisKeys()).contains(stack.redisPrefix() + "rate:prod:" + enterpriseId);
    }

    // ------------------------------------------------------------------ 调用日志

    @Test
    void 调用记录发到了消息队列_查到的和参数不对的都有_接口名是带占位的地址() {
        App app = app(AccessEnv.SANDBOX);

        assertOk(dict(app, "material"));
        assertThat(dict(app, "nope").code()).isEqualTo(2003);

        List<AccessCallRecord> mine = new ArrayList<>();
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (mine.size() < 2 && System.nanoTime() < deadline) {
            for (MqDelivery message : stack.take(stack.callLogTopic(), "LOG", Duration.ofMillis(300))) {
                assertThat(new String(message.body(), StandardCharsets.UTF_8)).doesNotContain(app.secret());
                AccessCallLogCodec.decode(message.body()).stream()
                        .filter(record -> record.enterpriseId() == app.enterpriseId()).forEach(mine::add);
            }
        }

        assertThat(mine).hasSize(2);
        AccessCallRecord found = mine.stream().filter(AccessCallRecord::success).findFirst().orElseThrow();
        assertThat(found.api()).isEqualTo("GET /dicts/{type}");
        assertThat(found.env()).isEqualTo(AccessEnv.SANDBOX);
        assertThat(found.appId()).isEqualTo(app.appId());
        assertThat(found.sourceSystem()).isEqualTo(app.sourceSystem());
        assertThat(found.httpStatus()).isEqualTo(200);
        assertThat(found.resultCode()).isZero();
        assertThat(found.batchNo()).isNull();
        assertThat(found.rowCount()).isNull();
        assertThat(found.requestId()).matches("req-[0-9a-f]{16}");
        AccessCallRecord rejected = mine.stream().filter(record -> !record.success()).findFirst().orElseThrow();
        assertThat(rejected.api()).isEqualTo("GET /dicts/{type}");
        assertThat(rejected.httpStatus()).isEqualTo(400);
        assertThat(rejected.resultCode()).isEqualTo(2003);
        assertThat(rejected.resultMessage()).isEqualTo("字段类型或格式错误：type");
        assertThat(rejected.callId()).isNotEqualTo(found.callId());
    }

    // ------------------------------------------------------------------ 缓存

    @Test
    void 字典内容放进了网关配的那个Redis_键在字典自己的前缀下_和网关的键分开() {
        App app = app(AccessEnv.PROD);
        String version = dict(app, "mill").json().path("data").path("version").asText();

        List<String> dictKeys = stack.redisKeys().stream()
                .filter(key -> key.startsWith(stack.dictRedisPrefix())).toList();

        assertThat(dictKeys).anyMatch(key -> key.endsWith(":mill:" + version));
        assertThat(dictKeys).allMatch(key -> key.startsWith(stack.dictRedisPrefix() + "data:"));
        assertThat(stack.redisKeys()).contains(stack.redisPrefix() + "rate:prod:" + app.enterpriseId());
    }
}
