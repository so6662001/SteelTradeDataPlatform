package com.sdp.app.biz.params;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.params.ParamApiClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.RequireAnyPermission;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.EffectiveContentReader;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamHistory;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.SingleObjectChangeType;
import com.sdp.common.params.event.ParamChangeEvent;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.common.params.event.ParamNoticeHandler;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.params.CachedParamReader;
import com.sdp.params.ParamActivator;
import com.sdp.params.ParamBeans;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamClock;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.params.ParamNoticeDispatcher;
import com.sdp.params.persistence.biz.ParamApiItTables;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 参数中心的页面接口，在真的应用上走：真的启动类和 application.yml、替身登录、权限检查、统一的出错响应、
 * 业务库（用业务后台自己的账号）。参数中心读写的三张表换成了照迁移脚本建的临时表（it_params_api_ 开头），
 * 不动整个环境共用的平台参数；审计放在内存里；生效任务关掉，由测试拨时钟以后手动跑一轮。
 * 通知发布器也换成内存里的（不往共用环境的发件箱里写），“全部下游企业”换成固定的三家。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "sdp.params.activation.enabled=false")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class, ParamApiTest.ItConfig.class})
class ParamApiTest {

    private static final ParamApiItTables TABLES = new ParamApiItTables("api");
    private static final MutableClock CLOCK = new MutableClock();
    private static final List<Long> AUDIENCE = List.of(9300003L, 9300002L, 9300001L);

    private static final String TYPES = "/api/biz/param-change-types";
    private static final String PARAMS = "/api/biz/params";
    private static final String CURRENT = "/api/biz/param-objects/current";
    private static final String VERSIONS = "/api/biz/param-objects/versions";
    private static final String CHANGES = "/api/biz/param-changes";
    private static final String K = "?paramType=PLATFORM_PARAM&objectKey=disclosure.k";

    /** 测试用的规则型变更：归“价格数据管控”管，运营只有“申请”，安全审计员只有“复核”。 */
    static final class ApiTestRule extends SingleObjectChangeType {

        static final String CODE = "IT_API_RULE";

        ApiTestRule() {
            super(CODE, "测试用的规则", "ITR", new ChangeAccess(Feature.OP_PRICE_CONTROL, FeatureAction.APPLY,
                    FeatureAction.REVIEW));
        }

        @Override
        protected String normalize(String rawValue) {
            if (!rawValue.strip().startsWith("{")) {
                throw new BizException(ParamErrorCode.VALUE_INVALID, "规则要写成 JSON 对象");
            }
            return rawValue.strip();
        }
    }

    /** 能拨的钟。起点是真实的现在。 */
    static final class MutableClock extends Clock {

        private volatile Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** 收 Spring 事件。 */
    static final class EventCollector {

        final List<ParamChangeEvent> events = new CopyOnWriteArrayList<>();

        @EventListener
        void on(ParamChangeEvent event) {
            events.add(event);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ItConfig {

        @Bean
        ParamChangeStore paramChangeStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate jdbc) {
            return TABLES.changeStore(jdbc);
        }

        @Bean(ParamBeans.PLATFORM_EFFECTIVE_STORE)
        ParamEffectiveStore paramEffectiveStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate jdbc) {
            return TABLES.platformStore(jdbc);
        }

        @Bean(ParamBeans.RULE_EFFECTIVE_STORE)
        ParamEffectiveStore paramRuleEffectiveStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate jdbc) {
            return TABLES.ruleStore(jdbc);
        }

        @Bean
        ParamClock paramClock() {
            return new ParamClock(CLOCK);
        }

        @Bean
        ApiTestRule apiTestRule() {
            return new ApiTestRule();
        }

        @Bean
        EventCollector paramEventCollector() {
            return new EventCollector();
        }

        /** “全部下游企业”固定成三家，不去读共用环境里的企业表。 */
        @Bean
        @Primary
        DownstreamAudience fixedDownstreamAudience() {
            return (batchSize, consumer) -> consumer.accept(AUDIENCE);
        }
    }

    @LocalServerPort
    private int port;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private ParamActivator activator;
    @Autowired
    private InMemoryAuditLogger audit;
    @Autowired
    private EventCollector collector;
    @Autowired
    private ParamReader paramReader;
    @Autowired
    private EffectiveContentReader contentReader;
    @Autowired
    private ParamHistory history;
    @Autowired
    private InMemoryNotificationPublisher notifications;
    @Autowired
    private ParamNoticeDispatcher noticeDispatcher;
    @Autowired
    @Qualifier(ParamBeans.PLATFORM_EFFECTIVE_STORE)
    private ParamEffectiveStore platformEffective;

    private ParamApiClient client;

    @BeforeAll
    static void createTables() {
        TABLES.create();
    }

    @AfterAll
    static void dropTables() {
        TABLES.drop();
    }

    @BeforeEach
    void setUp() {
        TABLES.truncate();
        audit.clear();
        collector.events.clear();
        notifications.clear();
        client = new ParamApiClient(port);
    }

    // ---------------------------------------------------------------- 辅助

    private static OffsetDateTime now() {
        return OffsetDateTime.ofInstant(CLOCK.instant(), ZoneId.of("Asia/Shanghai"));
    }

    /**
     * 给最小回补批量放一个已经生效的版本 10（直接写进生效表，不走提交和复核，所以不留变更记录、留痕和通知）。
     *
     * <p>需求文档 V0.14 起最小回补批量的默认值等于 k（都是 5），而约束是“最小回补批量不能小于 k”，所以在默认值上
     * k 一步也调不大。拿“把 k 调大”当例子看提交、复核、生效的用例先调这个方法给 k 留出余地；约束本身没有动。
     * 看默认值的用例（参数列表、规则型变更）不调。
     */
    private void backfillBatchHeadroom() {
        LocalDateTime since = now().toLocalDateTime().minusDays(30);
        platformEffective.put(new EffectiveContent(PlatformParams.CHANGE_TYPE,
                PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.code(), 1, "10", since, 0L), since);
    }

    /** 测试里关闭提前公告时填的原因。 */
    private static final String OFF_REASON = "测试：按监管要求尽快收紧，不提前公告";

    /**
     * 一条提交的请求。
     *
     * <p>收紧类的披露、价格参数现在默认提前 7 天公告。这里大量用“把 k 调大、不提前、马上生效”来看提交、复核、生效，
     * 所以约定：要公告的平台参数、公告天数又没填（null 或 0）的，按“关闭提前公告并填了原因”提交；
     * 要看默认 7 天、看关闭公告本身的用例用 {@link #plainBody}，它不替调用的人填这两项。
     */
    private static Map<String, Object> submitBody(String paramType, String objectKey, String value,
            OffsetDateTime effectiveAt, Integer announceDays) {
        Map<String, Object> body = plainBody(paramType, objectKey, value, effectiveAt);
        if (announceDays != null && announceDays != 0) {
            body.put("announceDays", announceDays);
        } else if (PlatformParams.CHANGE_TYPE.equals(paramType)
                && PlatformParams.find(objectKey).map(ParamDefinition::announce).orElse(false)) {
            body.put("announceOff", true);
            body.put("announceOffReason", OFF_REASON);
        }
        return body;
    }

    /** 一条提交的请求，提前公告的三项（天数、关闭、关闭原因）都不填。 */
    private static Map<String, Object> plainBody(String paramType, String objectKey, String value,
            OffsetDateTime effectiveAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paramType", paramType);
        body.put("objectKey", objectKey);
        body.put("value", value);
        body.put("reason", "应用级测试提交的变更");
        body.put("effectiveMode", effectiveAt == null ? "ON_APPROVAL" : "AT_TIME");
        if (effectiveAt != null) {
            body.put("effectiveAt", effectiveAt.toString());
        }
        return body;
    }

    private static Map<String, Object> plainK(String value, OffsetDateTime effectiveAt) {
        return plainBody(PlatformParams.CHANGE_TYPE, "disclosure.k", value, effectiveAt);
    }

    private static Map<String, Object> platform(String code, String value) {
        return submitBody(PlatformParams.CHANGE_TYPE, code, value, null, null);
    }

    private Reply submit(String account, Map<String, Object> body) {
        return client.post(account, CHANGES, body);
    }

    private String submitted(String account, Map<String, Object> body) {
        return submit(account, body).ok().get("change").get("changeId").asText();
    }

    private static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        Iterator<String> iterator = object.fieldNames();
        iterator.forEachRemaining(names::add);
        return names;
    }

    private static JsonNode item(JsonNode list, String code) {
        for (JsonNode item : list.get("items")) {
            if (item.get("code").asText().equals(code)) {
                return item;
            }
        }
        throw new AssertionError("列表里没有参数 " + code);
    }

    private static List<String> texts(JsonNode array, String field) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.get(field).asText()));
        return values;
    }

    /** 十三个接口各调一次（变更标识随便给一个）。“一起改”的那一个在 ParamPairApiTest 里。 */
    private List<Reply> callAll(String account) {
        Map<String, Object> body = submitBody(PlatformParams.CHANGE_TYPE, "disclosure.k", "6", null, null);
        return List.of(
                client.get(account, TYPES),
                client.get(account, PARAMS),
                client.get(account, CURRENT + K),
                client.get(account, VERSIONS + K),
                client.get(account, CHANGES),
                client.post(account, CHANGES, body),
                client.get(account, CHANGES + "/1"),
                client.post(account, CHANGES + "/1/approve", "{}"),
                client.post(account, CHANGES + "/1/reject", "{\"comment\":\"x\"}"),
                client.post(account, CHANGES + "/1/withdraw", "{}"),
                client.post(account, CHANGES + "/1/cancel", "{\"reason\":\"x\"}"),
                client.post(account, CHANGES + "/1/cancel/approve", "{}"),
                client.post(account, CHANGES + "/1/cancel/reject", "{\"comment\":\"x\"}"));
    }

    // ---------------------------------------------------------------- 接线

    @Test
    void 接线_业务后台里有读参数_读规则_查历史版本的组件_读的是同一套表() {
        assertThat(paramReader).isInstanceOf(CachedParamReader.class);
        assertThat(paramReader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        assertThat(contentReader.current(ApiTestRule.CODE, "default")).isEmpty();
        assertThat(history.versions(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();
        // 登记的变更类型：平台参数，加上测试配置里登记的那一种；各业务模块自己登记的规则型变更（如规模档分界值）也在里面，这里不逐个列
        assertThat(context.getBeansOfType(ReviewableChangeType.class).values())
                .extracting(ReviewableChangeType::code)
                .contains(PlatformParams.CHANGE_TYPE, ApiTestRule.CODE)
                .doesNotHaveDuplicates();
    }

    @Test
    void 权限声明_只管平台参数的那个接口声明的功能_和登记的参数所属的功能一致_其余接口只声明登录() {
        Set<Feature> declared = new TreeSet<>();
        int loginOnly = 0;
        for (Method method : ParamController.class.getDeclaredMethods()) {
            if (method.getAnnotation(GetMapping.class) == null && method.getAnnotation(PostMapping.class) == null) {
                continue;
            }
            RequireAnyPermission any = method.getAnnotation(RequireAnyPermission.class);
            if (any != null) {
                assertThat(method.getName()).isEqualTo("listParams");
                Arrays.stream(any.value()).map(RequirePermission::feature).forEach(declared::add);
            } else {
                assertThat(method.getAnnotation(RequireLogin.class)).as(method.getName()).isNotNull();
                loginOnly++;
            }
        }
        assertThat(loginOnly).isEqualTo(13);
        assertThat(declared).isEqualTo(PlatformParams.all().stream().map(ParamDefinition::feature)
                .collect(Collectors.toCollection(TreeSet::new)));
    }

    // ---------------------------------------------------------------- 谁进得来

    @Test
    void 没有登录_十三个接口都是1101() {
        assertThat(callAll(null)).hasSize(13).allSatisfy(reply -> reply.denied(401, 1101));
    }

    @Test
    void 上游和下游的人_十三个接口都是1102_提交的变更没有进库() {
        for (String account : List.of("up_admin", "dn_admin")) {
            assertThat(callAll(account)).as(account).hasSize(13).allSatisfy(reply -> reply.denied(403, 1102));
        }
        assertThat(client.get("op_super", CHANGES).ok().get("items")).isEmpty();
    }

    @Test
    void 互斥的两个角色都不生效的人_什么都看不到也提交不了() {
        client.get("op_conflict", PARAMS).denied(403, 1102);
        assertThat(client.get("op_conflict", TYPES).ok()).isEmpty();
        assertThat(client.get("op_conflict", CHANGES).ok().get("items")).isEmpty();
        submit("op_conflict", platform("disclosure.k", "6")).denied(403, 1102);
        client.get("op_conflict", CURRENT + K).denied(403, 1102);
    }

    @Test
    void 平台的人只看得到归自己看的参数_改不了只读的() {
        // 财务：计费的参数看得到也能改；防反推参数看不到
        JsonNode forFinance = client.get("op_finance", PARAMS).ok();
        assertThat(texts(forFinance.get("items"), "group")).contains("TRADE").doesNotContain("DISCLOSURE", "PRICE");
        client.get("op_finance", PARAMS + "?group=DISCLOSURE").denied(403, 1102);
        client.get("op_finance", CURRENT + K).denied(403, 1102);
        client.get("op_finance", VERSIONS + K).denied(403, 1102);
        submit("op_finance", platform("disclosure.k", "6")).denied(403, 1102);

        // 运营：防反推参数只读
        JsonNode k = item(client.get("op_operator", PARAMS + "?group=DISCLOSURE").ok(), "disclosure.k");
        assertThat(k.get("canSubmit").asBoolean()).isFalse();
        submit("op_operator", platform("disclosure.k", "6")).denied(403, 1102);
        assertThat(client.get("op_super", CHANGES).ok().get("items")).isEmpty();
    }

    // ---------------------------------------------------------------- 参数列表

    @Test
    void 参数列表_字段和契约一致_取值是默认值() {
        JsonNode list = client.get("op_super", PARAMS).ok();
        assertThat(fieldNames(list)).containsExactly("revision", "items");
        assertThat(list.get("revision").asInt()).isZero();
        assertThat(list.get("items")).hasSize(PlatformParams.all().size());

        JsonNode k = item(list, "disclosure.k");
        assertThat(fieldNames(k)).containsExactly("code", "group", "groupName", "name", "valueType", "value",
                "valueLabel", "defaultValue", "unit", "min", "max", "reviewRequired", "announceBeforeEffective",
                "effect", "tentative", "usingDefault", "versionNo", "canSubmit");
        assertThat(k.get("group").asText()).isEqualTo("DISCLOSURE");
        assertThat(k.get("groupName").asText()).isEqualTo("披露参数");
        assertThat(k.get("name").asText()).isEqualTo("单元格最小贡献企业数");
        assertThat(k.get("valueType").asText()).isEqualTo("INTEGER");
        assertThat(k.get("value").asText()).isEqualTo("5");
        assertThat(k.get("defaultValue").asText()).isEqualTo("5");
        assertThat(k.get("min").asText()).isEqualTo("3");
        assertThat(k.get("max").asText()).isEqualTo("50");
        assertThat(k.get("reviewRequired").asBoolean()).isTrue();
        assertThat(k.get("announceBeforeEffective").asBoolean()).isTrue();
        assertThat(k.get("effect").asText()).isEqualTo("NEXT_PUBLISH_BATCH");
        assertThat(k.get("usingDefault").asBoolean()).isTrue();
        assertThat(k.get("versionNo").asInt()).isZero();
        assertThat(k.get("canSubmit").asBoolean()).isTrue();

        // 选项类的参数带选项，没有取值范围
        JsonNode finest = item(list, "disclosure.finestTime");
        assertThat(finest.get("valueType").asText()).isEqualTo("CHOICE");
        assertThat(texts(finest.get("options"), "value")).contains("DAY_T1", "MONTH");
        assertThat(finest.has("min")).isFalse();

        client.get("op_super", PARAMS + "?group=NO_SUCH").denied(400, 2003);
    }

    @Test
    void 变更类型_平台参数和登记的规则型变更() {
        JsonNode types = client.get("op_super", TYPES).ok();
        // 平台参数排第一；业务模块登记的规则型变更跟在后面（有几种看应用里装了哪些模块），这里只看测试登记的那一种
        assertThat(texts(types, "paramType")).startsWith(PlatformParams.CHANGE_TYPE).contains(ApiTestRule.CODE)
                .doesNotHaveDuplicates();
        assertThat(fieldNames(types.get(0))).containsExactly("paramType", "name", "kind", "canSubmit", "canReview");
        assertThat(types.get(0).get("kind").asText()).isEqualTo("KEY_VALUE");
        JsonNode testRule = typeOf(types, ApiTestRule.CODE);
        assertThat(testRule.get("kind").asText()).isEqualTo("RULE");
        assertThat(testRule.get("name").asText()).isEqualTo("测试用的规则");

        // 运营对测试用的规则只有“申请”；安全审计员只有“复核”
        JsonNode forOperator = typeOf(client.get("op_operator", TYPES).ok(), ApiTestRule.CODE);
        assertThat(forOperator.get("canSubmit").asBoolean()).isTrue();
        assertThat(forOperator.get("canReview").asBoolean()).isFalse();
        JsonNode forAuditor = typeOf(client.get("op_auditor", TYPES).ok(), ApiTestRule.CODE);
        assertThat(forAuditor.get("canSubmit").asBoolean()).isFalse();
        assertThat(forAuditor.get("canReview").asBoolean()).isTrue();
    }

    private static JsonNode typeOf(JsonNode types, String paramType) {
        for (JsonNode type : types) {
            if (paramType.equals(type.get("paramType").asText())) {
                return type;
            }
        }
        throw new AssertionError("变更类型里没有 " + paramType);
    }

    // ---------------------------------------------------------------- 整条链路

    @Test
    void 提交_另一人复核_到时间生效_各个接口看到的都对_留痕和事件都有() {
        backfillBatchHeadroom();
        OffsetDateTime effectiveAt = now().plusDays(2);
        JsonNode detail = submit("op_auditor", submitBody(PlatformParams.CHANGE_TYPE, "disclosure.k", " 6 ",
                effectiveAt, 0)).ok();
        assertThat(fieldNames(detail)).containsExactly("change", "beforeValue", "afterValue");
        assertThat(detail.get("beforeValue").asText()).isEqualTo("5");
        assertThat(detail.get("afterValue").asText()).isEqualTo("6");
        JsonNode change = detail.get("change");
        assertThat(fieldNames(change)).containsExactly("changeId", "changeNo", "paramType", "paramTypeName",
                "objectKey", "objectName", "status", "direction", "beforeLabel", "afterLabel", "reason",
                "effectiveMode", "effectiveAt", "announceDays", "reviewRequired", "submitterName", "submittedAt",
                "submittedByMe", "canApprove", "canWithdraw", "canCancel", "announceOff", "announceOffReason",
                "announced", "canReviewCancel");
        // 关闭了提前公告：天数是 0，原因随变更单给复核人看；没有排公告
        assertThat(change.get("announceDays").asInt()).isZero();
        assertThat(change.get("announceOff").asBoolean()).isTrue();
        assertThat(change.get("announceOffReason").asText()).isEqualTo(OFF_REASON);
        assertThat(change.get("announced").asBoolean()).isFalse();
        assertThat(change.get("canReviewCancel").asBoolean()).isFalse();
        String id = change.get("changeId").asText();
        assertThat(id).matches("\\d{15,19}");
        assertThat(change.get("changeNo").asText()).matches("CHG-\\d{8}-01");
        assertThat(change.get("paramTypeName").asText()).isEqualTo("平台参数");
        assertThat(change.get("status").asText()).isEqualTo("IN_REVIEW");
        assertThat(change.get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(change.get("effectiveMode").asText()).isEqualTo("AT_TIME");
        assertThat(OffsetDateTime.parse(change.get("effectiveAt").asText()).toInstant())
                .isEqualTo(effectiveAt.toInstant());
        assertThat(change.get("effectiveAt").asText()).endsWith("+08:00");
        assertThat(change.get("submitterName").asText()).isEqualTo("虚构用户35");
        assertThat(change.get("submittedByMe").asBoolean()).isTrue();
        assertThat(change.get("canApprove").asBoolean()).isFalse();
        assertThat(change.get("canWithdraw").asBoolean()).isTrue();
        // 响应里不带账号和用户标识
        assertThat(detail.toString()).doesNotContain("op_auditor").doesNotContain("9100035");

        // 提交人自己复核：1530；没有复核权限的运营：1102；状态都没变
        client.post("op_auditor", CHANGES + "/" + id + "/approve", "{}").denied(403, 1530);
        client.post("op_auditor", CHANGES + "/" + id + "/reject", "{\"comment\":\"x\"}").denied(403, 1530);
        client.post("op_operator", CHANGES + "/" + id + "/approve", "{}").denied(403, 1102);
        assertThat(client.get("op_super", CHANGES + "/" + id).ok().get("change").get("status").asText())
                .isEqualTo("IN_REVIEW");

        // 待我复核：超级管理员有，提交人自己没有
        assertThat(texts(client.get("op_super", CHANGES + "?scope=TO_REVIEW").ok().get("items"), "changeId"))
                .containsExactly(id);
        assertThat(client.get("op_auditor", CHANGES + "?scope=TO_REVIEW").ok().get("items")).isEmpty();
        assertThat(texts(client.get("op_auditor", CHANGES + "?scope=MINE").ok().get("items"), "changeId"))
                .containsExactly(id);

        // 另一个人复核通过
        JsonNode approved = client.post("op_super", CHANGES + "/" + id + "/approve", "{\"comment\":\"同意\"}").ok()
                .get("change");
        assertThat(approved.get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(approved.get("reviewerName").asText()).isEqualTo("虚构用户36");
        assertThat(approved.get("reviewComment").asText()).isEqualTo("同意");
        assertThat(approved.get("canCancel").asBoolean()).isTrue();
        assertThat(approved.get("announceOffReason").asText()).isEqualTo(OFF_REASON);
        client.post("op_super", CHANGES + "/" + id + "/approve", "{}").denied(409, 3102);

        // 还没到生效时间：现行值不变，列表里带着在途的变更
        JsonNode pending = item(client.get("op_super", PARAMS).ok(), "disclosure.k");
        assertThat(pending.get("value").asText()).isEqualTo("5");
        assertThat(fieldNames(pending.get("inFlight"))).containsExactly("changeId", "changeNo", "status",
                "afterValue", "afterLabel", "effectiveAt", "submittedByMe");
        assertThat(pending.get("inFlight").get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(activator.activateDue()).isZero();
        assertThat(paramReader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);

        // 到时间以后生效任务跑一轮
        CLOCK.advance(Duration.ofDays(2));
        assertThat(activator.activateDue()).isEqualTo(1);
        JsonNode list = client.get("op_super", PARAMS).ok();
        // 生效表里本来有一条最小回补批量的余地（版本 1），加上 k 的版本 1
        assertThat(list.get("revision").asInt()).isEqualTo(2);
        JsonNode effective = item(list, "disclosure.k");
        assertThat(effective.get("value").asText()).isEqualTo("6");
        assertThat(effective.get("versionNo").asInt()).isEqualTo(1);
        assertThat(effective.get("usingDefault").asBoolean()).isFalse();
        assertThat(effective.has("inFlight")).isFalse();
        assertThat(effective.has("effectiveFrom")).isTrue();
        assertThat(paramReader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);

        JsonNode object = client.get("op_operator", CURRENT + K).ok();
        assertThat(fieldNames(object)).containsExactly("paramType", "objectKey", "objectName", "versionNo", "value",
                "valueLabel", "effectiveFrom");
        assertThat(object.get("value").asText()).isEqualTo("6");

        JsonNode versions = client.get("op_operator", VERSIONS + K).ok();
        assertThat(versions).hasSize(1);
        assertThat(fieldNames(versions.get(0))).containsExactly("versionNo", "value", "valueLabel", "status",
                "effectiveFrom", "changeId", "changeNo");
        assertThat(versions.get(0).get("status").asText()).isEqualTo("EFFECTIVE");
        assertThat(versions.get(0).get("changeId").asText()).isEqualTo(id);

        // 生效以后撤销不了、撤回不了
        client.post("op_auditor", CHANGES + "/" + id + "/cancel", "{\"reason\":\"想撤销\"}").denied(409, 3102);
        client.post("op_auditor", CHANGES + "/" + id + "/withdraw", "{}").denied(409, 3102);
        client.post("op_auditor", CHANGES + "/" + id + "/cancel/approve", "{}").denied(409, 3102);

        // 事件经 Spring 的事件机制发出来了；关闭了提前公告的没有“公告已排定”
        assertThat(collector.events).extracting(ParamChangeEvent::type).containsExactly(
                ParamChangeEventType.SUBMITTED, ParamChangeEventType.APPROVED, ParamChangeEventType.ACTIVATED);
        // 留痕：提交、复核通过、生效各有一条成功的；提交人自己复核的两次尝试是失败的
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.PARAM_CHANGE);
        assertThat(rows.stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS)).hasSize(3);
        assertThat(rows.stream().filter(row -> row.outcome() == AuditOutcome.FAILURE)
                .map(InMemoryAuditLogger.Row::errorCode)).containsExactly(1530, 1530);
    }

    @Test
    void 驳回要填意见_撤回只有提交人能做_撤销要填原因并由另一人复核() {
        backfillBatchHeadroom();
        String rejected = submitted("op_auditor", platform("disclosure.k", "6"));
        client.post("op_super", CHANGES + "/" + rejected + "/reject", "{}").denied(400, 2002);
        client.post("op_super", CHANGES + "/" + rejected + "/reject", "{\"comment\":\"  \"}").denied(400, 2002);
        JsonNode change = client.post("op_super", CHANGES + "/" + rejected + "/reject", "{\"comment\":\"依据不足\"}")
                .ok().get("change");
        assertThat(change.get("status").asText()).isEqualTo("REJECTED");
        assertThat(change.get("reviewComment").asText()).isEqualTo("依据不足");

        String withdrawn = submitted("op_auditor", platform("disclosure.k", "7"));
        client.post("op_super", CHANGES + "/" + withdrawn + "/withdraw", "{}").denied(403, 1102);
        JsonNode after = client.post("op_auditor", CHANGES + "/" + withdrawn + "/withdraw", "{}").ok().get("change");
        assertThat(after.get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(after.get("withdrawnByName").asText()).isEqualTo("虚构用户35");

        String cancelled = submitted("op_auditor", submitBody(PlatformParams.CHANGE_TYPE, "disclosure.k", "8",
                now().plusDays(3), null));
        client.post("op_super", CHANGES + "/" + cancelled + "/approve", "{}").ok();
        client.post("op_super", CHANGES + "/" + cancelled + "/cancel", "{}").denied(400, 2002);
        client.post("op_operator", CHANGES + "/" + cancelled + "/cancel", "{\"reason\":\"x\"}").denied(403, 1102);
        String cancelPath = CHANGES + "/" + cancelled + "/cancel";
        JsonNode requested = client.post("op_super", cancelPath, "{\"reason\":\"暂缓\"}").ok().get("change");
        // 申请撤销以后是“撤销待复核”，还没有撤销
        assertThat(requested.get("status").asText()).isEqualTo("CANCEL_REVIEW");
        assertThat(requested.get("cancelStatus").asText()).isEqualTo("APPLIED");
        assertThat(requested.get("cancelApplicantName").asText()).isEqualTo("虚构用户36");
        assertThat(requested.get("cancelReason").asText()).isEqualTo("暂缓");
        assertThat(requested.has("cancelAppliedAt")).isTrue();
        assertThat(requested.has("cancelReviewerName")).isFalse();
        assertThat(requested.get("canCancel").asBoolean()).isFalse();
        assertThat(requested.get("canReviewCancel").asBoolean()).isFalse();
        assertThat(requested.has("withdrawnByName")).isFalse();
        assertThat(requested.toString()).doesNotContain("op_super").doesNotContain("9100036");
        client.post("op_auditor", cancelPath, "{\"reason\":\"再申请一次\"}").denied(409, 3102);

        // 申请撤销的人自己复核：1530；没有复核权限的运营：1102；驳回撤销要填意见：2002。状态都没变
        client.post("op_super", cancelPath + "/approve", "{}").denied(403, 1530);
        client.post("op_super", cancelPath + "/reject", "{\"comment\":\"x\"}").denied(403, 1530);
        client.post("op_operator", cancelPath + "/approve", "{}").denied(403, 1102);
        client.post("op_operator", cancelPath + "/reject", "{\"comment\":\"x\"}").denied(403, 1102);
        client.post("op_auditor", cancelPath + "/reject", "{}").denied(400, 2002);
        client.post("op_auditor", cancelPath + "/reject", "{\"comment\":\"  \"}").denied(400, 2002);
        JsonNode forOther = client.get("op_auditor", CHANGES + "/" + cancelled).ok().get("change");
        assertThat(forOther.get("status").asText()).isEqualTo("CANCEL_REVIEW");
        assertThat(forOther.get("canReviewCancel").asBoolean()).isTrue();

        // 待我复核里有它（对不是申请人的那个人）；按“待生效”筛带着它，按“撤销待复核”筛只有它
        assertThat(texts(client.get("op_auditor", CHANGES + "?scope=TO_REVIEW").ok().get("items"), "changeId"))
                .containsExactly(cancelled);
        assertThat(client.get("op_super", CHANGES + "?scope=TO_REVIEW").ok().get("items")).isEmpty();
        assertThat(texts(client.get("op_super", CHANGES + "?status=PENDING_EFFECTIVE").ok().get("items"), "changeId"))
                .containsExactly(cancelled);
        assertThat(texts(client.get("op_super", CHANGES + "?status=CANCEL_REVIEW").ok().get("items"), "changeId"))
                .containsExactly(cancelled);
        // 撤销待复核仍是在途：这个参数不能再提交新的变更
        submit("op_super", platform("disclosure.k", "9")).denied(409, 3531);

        // 另一人驳回撤销：回到待生效，生效时间不变，申请的记录留着
        JsonNode back = client.post("op_auditor", cancelPath + "/reject", "{\"comment\":\"还是按原计划\"}").ok()
                .get("change");
        assertThat(back.get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(back.get("effectiveAt").asText()).isEqualTo(requested.get("effectiveAt").asText());
        assertThat(back.get("cancelStatus").asText()).isEqualTo("REJECTED");
        assertThat(back.get("cancelReviewerName").asText()).isEqualTo("虚构用户35");
        assertThat(back.get("cancelReviewComment").asText()).isEqualTo("还是按原计划");
        assertThat(back.get("canCancel").asBoolean()).isTrue();
        client.post("op_auditor", cancelPath + "/approve", "{}").denied(409, 3102);

        // 再申请一次（这次是原提交人申请），另一人复核通过：这才撤销，撤销人记的是申请的人
        client.post("op_auditor", cancelPath, "{\"reason\":\"确定暂缓\"}").ok();
        JsonNode done = client.post("op_super", cancelPath + "/approve", "{\"comment\":\"同意撤销\"}").ok()
                .get("change");
        assertThat(done.get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(done.get("withdrawReason").asText()).isEqualTo("确定暂缓");
        assertThat(done.get("withdrawnByName").asText()).isEqualTo("虚构用户35");
        assertThat(done.get("cancelStatus").asText()).isEqualTo("APPROVED");
        assertThat(done.get("cancelReviewerName").asText()).isEqualTo("虚构用户36");
        assertThat(done.get("cancelReviewComment").asText()).isEqualTo("同意撤销");
        assertThat(done.get("canReviewCancel").asBoolean()).isFalse();
        client.post("op_super", cancelPath + "/approve", "{}").denied(409, 3102);
        client.post("op_super", cancelPath + "/reject", "{\"comment\":\"x\"}").denied(409, 3102);

        // 三条都结束了，这个参数的现行值没有变
        assertThat(item(client.get("op_super", PARAMS).ok(), "disclosure.k").get("value").asText()).isEqualTo("5");
        JsonNode all = client.get("op_super", CHANGES + "?paramType=PLATFORM_PARAM&objectKey=disclosure.k").ok();
        assertThat(texts(all.get("items"), "status")).containsExactly("WITHDRAWN", "WITHDRAWN", "REJECTED");
        assertThat(texts(client.get("op_super", CHANGES + "?status=REJECTED").ok().get("items"), "changeId"))
                .containsExactly(rejected);
    }

    @Test
    void 提交时的各种拒绝_错误码和HTTP状态() {
        backfillBatchHeadroom();
        // 没填必填项
        Map<String, Object> noReason = platform("disclosure.k", "6");
        noReason.remove("reason");
        submit("op_super", noReason).denied(400, 2002);
        Map<String, Object> noMode = platform("disclosure.k", "6");
        noMode.remove("effectiveMode");
        submit("op_super", noMode).denied(400, 2002);
        client.post("op_super", CHANGES, "not json").denied(400, 2004);
        Map<String, Object> badMode = platform("disclosure.k", "6");
        badMode.put("effectiveMode", "NO_SUCH");
        submit("op_super", badMode).denied(400, 2003);
        Map<String, Object> badTime = platform("disclosure.k", "6");
        badTime.put("effectiveAt", "明天");
        submit("op_super", badTime).denied(400, 2003);
        // 取值不合要求
        submit("op_super", platform("disclosure.k", "2")).denied(400, 2530);
        submit("op_super", platform("disclosure.k", "abc")).denied(400, 2530);
        // 生效时间不合要求
        submit("op_super", submitBody(PlatformParams.CHANGE_TYPE, "disclosure.k", "6", now().minusMinutes(1), null))
                .denied(400, 2531);
        // 放宽披露要提前公告
        submit("op_super", submitBody(PlatformParams.CHANGE_TYPE, "disclosure.k", "4", now().plusDays(10), 3))
                .denied(400, 2532);
        // 收紧类不填天数默认提前 7 天：生效时间不够 7 天、复核通过后即生效的都不收
        submit("op_super", plainK("6", now().plusDays(3))).denied(400, 2531);
        submit("op_super", plainK("6", null)).denied(400, 2531);
        // 关闭提前公告必须填原因
        Map<String, Object> offWithoutReason = plainK("6", null);
        offWithoutReason.put("announceOff", true);
        submit("op_super", offWithoutReason).denied(400, 2533);
        offWithoutReason.put("announceOffReason", "   ");
        submit("op_super", offWithoutReason).denied(400, 2533);
        // 天数 1 到 60；填 0 不是关闭
        Map<String, Object> zeroDays = plainK("6", now().plusDays(10));
        zeroDays.put("announceDays", 0);
        submit("op_super", zeroDays).denied(400, 2003);
        Map<String, Object> tooManyDays = plainK("6", now().plusDays(70));
        tooManyDays.put("announceDays", 61);
        submit("op_super", tooManyDays).denied(400, 2003);
        // 放宽类不能关闭提前公告
        Map<String, Object> loosenOff = plainK("4", null);
        loosenOff.put("announceOff", true);
        loosenOff.put("announceOffReason", OFF_REASON);
        submit("op_super", loosenOff).denied(400, 2532);
        // 不用公告的参数填了关闭
        Map<String, Object> offOnPlain = platform("ingest.batchMaxRows", "2000");
        offOnPlain.put("announceOff", true);
        submit("op_quality", offOnPlain).denied(400, 2003);
        assertThat(client.get("op_super", CHANGES).ok().get("items")).isEmpty();
        // 没有这个类型、这个参数
        submit("op_super", submitBody("NO_SUCH_TYPE", "x", "1", null, null)).denied(404, 3530);
        submit("op_super", platform("disclosure.noSuch", "1")).denied(404, 3530);
        // 和现行值相同
        submit("op_super", platform("disclosure.k", "5")).denied(409, 3532);
        // 和别的参数冲突：k 不能大于 N_min（20）
        submit("op_super", platform("disclosure.k", "21")).denied(409, 3533);
        // 已有在途的变更
        submitted("op_super", platform("disclosure.k", "6"));
        submit("op_auditor", platform("disclosure.k", "7")).denied(409, 3531);
        assertThat(client.get("op_super", CHANGES).ok().get("items")).hasSize(1);
    }

    @Test
    void 查询时的各种拒绝() {
        client.get("op_super", CHANGES + "/abc").denied(404, 3101);
        client.get("op_super", CHANGES + "/123456789").denied(404, 3101);
        client.post("op_super", CHANGES + "/123456789/approve", "{}").denied(404, 3101);
        client.get("op_super", CHANGES + "?status=NO_SUCH").denied(400, 2003);
        client.get("op_super", CHANGES + "?scope=NO_SUCH").denied(400, 2003);
        client.get("op_super", CHANGES + "?pageSize=0").denied(400, 2003);
        client.get("op_super", CHANGES + "?pageSize=101").denied(400, 2003);
        client.get("op_super", CHANGES + "?cursor=xyz").denied(400, 2003);
        client.get("op_super", CHANGES + "?objectKey=disclosure.k").denied(400, 2002);
        client.get("op_super", CURRENT + "?paramType=PLATFORM_PARAM").denied(400, 2002);
        client.get("op_super", CURRENT + "?paramType=PLATFORM_PARAM&objectKey=disclosure.noSuch").denied(404, 3530);
        client.get("op_super", VERSIONS + "?paramType=NO_SUCH&objectKey=x").denied(404, 3530);
    }

    @Test
    void 分页_带着游标一页一页取() {
        backfillBatchHeadroom();
        List<String> ids = new ArrayList<>();
        for (String code : List.of("disclosure.k", "disclosure.nMin", "price.kPrice", "disclosure.minChangeBatch",
                "price.otherBrandMinBrands")) {
            int current = Integer.parseInt(PlatformParams.find(code).orElseThrow().defaultValue());
            ids.add(0, submitted("op_auditor", platform(code, Integer.toString(current + 1))));
        }
        List<String> collected = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = client.get("op_super", CHANGES + "?pageSize=2" + (cursor == null ? ""
                    : "&cursor=" + cursor)).ok();
            assertThat(page.get("items").size()).isLessThanOrEqualTo(2);
            collected.addAll(texts(page.get("items"), "changeId"));
            cursor = page.has("nextCursor") ? page.get("nextCursor").asText() : null;
            pages++;
        } while (cursor != null && pages < 10);
        assertThat(collected).containsExactlyElementsOf(ids);
        assertThat(pages).isEqualTo(3);
    }

    // ---------------------------------------------------------------- 规则型变更

    @Test
    void 规则型变更走同一套接口_带限定的格子只认对应的动作_生效的内容读得到() {
        Map<String, Object> body = submitBody(ApiTestRule.CODE, "default", "{\"gate\":\"open\"}", null, null);
        // 安全审计员只有“复核”，不能提交；数据质量专员只有“隔离处置”，也不能
        submit("op_auditor", body).denied(403, 1102);
        submit("op_quality", body).denied(403, 1102);
        submit("op_operator", submitBody(ApiTestRule.CODE, "default", "不是 JSON", null, null)).denied(400, 2530);

        JsonNode change = submit("op_operator", body).ok().get("change");
        String id = change.get("changeId").asText();
        assertThat(change.get("changeNo").asText()).matches("ITR-\\d{8}-01");
        assertThat(change.get("paramTypeName").asText()).isEqualTo("测试用的规则");
        assertThat(change.has("beforeLabel")).isFalse();

        // 运营（提交人）没有“复核”这个动作；数据质量专员也没有
        client.post("op_operator", CHANGES + "/" + id + "/approve", "{}").denied(403, 1102);
        client.post("op_quality", CHANGES + "/" + id + "/approve", "{}").denied(403, 1102);
        // 财务在矩阵里看不到这项功能
        client.get("op_finance", CHANGES + "/" + id).denied(403, 1102);

        assertThat(contentReader.current(ApiTestRule.CODE, "default")).isEmpty();
        JsonNode approved = client.post("op_auditor", CHANGES + "/" + id + "/approve", "{}").ok().get("change");
        assertThat(approved.get("status").asText()).isEqualTo("EFFECTIVE");
        assertThat(approved.get("versionNo").asInt()).isEqualTo(1);

        assertThat(contentReader.current(ApiTestRule.CODE, "default").orElseThrow().value())
                .isEqualTo("{\"gate\":\"open\"}");
        JsonNode object = client.get("op_auditor", CURRENT + "?paramType=" + ApiTestRule.CODE + "&objectKey=default")
                .ok();
        assertThat(object.get("versionNo").asInt()).isEqualTo(1);
        assertThat(object.get("value").asText()).isEqualTo("{\"gate\":\"open\"}");
        assertThat(history.versions(ApiTestRule.CODE, "default")).hasSize(1);
        // 规则的内容不进平台参数那张表：读平台参数的一方读不到它
        assertThat(paramReader.fresh().revision()).isZero();
    }

    @Test
    void 不须复核的参数_提交即生效_没有待复核这一步() {
        JsonNode change = submit("op_quality", platform("ingest.batchMaxRows", "2000")).ok().get("change");
        assertThat(change.get("status").asText()).isEqualTo("EFFECTIVE");
        assertThat(change.get("reviewRequired").asBoolean()).isFalse();
        assertThat(change.get("versionNo").asInt()).isEqualTo(1);
        assertThat(change.has("reviewerName")).isFalse();
        assertThat(paramReader.fresh().intValue(PlatformParams.INGEST_BATCH_MAX_ROWS)).isEqualTo(2000);
        assertThat(collector.events).extracting(ParamChangeEvent::type)
                .containsExactly(ParamChangeEventType.ACTIVATED);
    }

    // ---------------------------------------------------------------- 通知

    @Test
    void 接通知的是业务后台里接通知组件的实现_只写日志的那个没有装() {
        assertThat(context.getBeansOfType(ParamNoticeHandler.class).values()).hasSize(1)
                .allSatisfy(handler -> assertThat(handler).isInstanceOf(ParamNotifications.class));
        assertThat(context.getBeansOfType(DownstreamAudience.class).values())
                .anySatisfy(audience -> assertThat(audience).isInstanceOf(SectorDownstreamAudience.class));
    }

    @Test
    void 提交须复核的披露参数_安全审计员收到待复核通知_公告到发出日才发给全部下游企业_都只发一次() {
        backfillBatchHeadroom();
        OffsetDateTime effectiveAt = now().plusDays(8);
        // 收紧类不填天数：默认提前 7 天，公告排在生效时间减 7 天
        JsonNode change = submit("op_auditor", plainK("6", effectiveAt)).ok().get("change");
        String id = change.get("changeId").asText();
        assertThat(change.get("announceDays").asInt()).isEqualTo(7);
        assertThat(change.get("announceOff").asBoolean()).isFalse();
        assertThat(change.has("announceOffReason")).isFalse();
        assertThat(OffsetDateTime.parse(change.get("announcePlannedAt").asText()).toInstant())
                .isEqualTo(effectiveAt.minusDays(7).toInstant());
        assertThat(change.get("announced").asBoolean()).isFalse();

        // 提交的请求里就发了待复核通知
        assertThat(notifications.published()).hasSize(1);
        NotificationRequest review = notifications.published().get(0);
        assertThat(review.event()).isEqualTo(NotifyEvent.OP_SECURITY_REVIEW_PENDING);
        assertThat(review.enterpriseId()).isNull();
        assertThat(review.dedupKey()).isEqualTo("param-review-" + id);
        assertThat(review.occurredOn()).isEqualTo(now().toLocalDate());
        assertThat(review.variables()).isEqualTo(Map.of("item", "参数变更待复核"));
        assertThat(noticeDispatcher.dispatchPending()).isZero();

        client.post("op_super", CHANGES + "/" + id + "/approve", "{}").ok();
        // 复核通过了，公告的发出日还没到：定时任务跑几轮都不发
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).isEmpty();
        CLOCK.advance(Duration.ofDays(1).minusMinutes(1));
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).isEmpty();

        // 到了发出日，定时任务的一轮
        CLOCK.advance(Duration.ofMinutes(1));
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        List<NotificationRequest> announced = notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE);
        assertThat(announced).extracting(NotificationRequest::enterpriseId).containsExactlyElementsOf(AUDIENCE);
        assertThat(announced).allSatisfy(request -> {
            assertThat(request.dedupKey()).isEqualTo("param-announce-" + id);
            assertThat(request.occurredOn()).isEqualTo(effectiveAt.minusDays(7).toLocalDate());
            assertThat(request.variables())
                    .isEqualTo(Map.of("effectiveDate", effectiveAt.toLocalDate().toString()));
        });
        JsonNode after = client.get("op_super", CHANGES + "/" + id).ok().get("change");
        assertThat(after.get("announced").asBoolean()).isTrue();
        assertThat(after.has("announcedAt")).isTrue();
        // 再跑几轮都没有可发的
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.published()).hasSize(1 + AUDIENCE.size());
    }

    @Test
    void 关闭了提前公告的变更_生效以后通知全部下游企业_不在复核的请求里发_只发一次() {
        backfillBatchHeadroom();
        String id = submitted("op_auditor", platform("disclosure.k", "6"));
        notifications.clear();

        // 复核通过后即生效
        JsonNode approved = client.post("op_super", CHANGES + "/" + id + "/approve", "{}").ok().get("change");
        assertThat(approved.get("status").asText()).isEqualTo("EFFECTIVE");
        assertThat(notifications.published()).isEmpty();

        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        List<NotificationRequest> changed = notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_CHANGED);
        assertThat(changed).extracting(NotificationRequest::enterpriseId).containsExactlyElementsOf(AUDIENCE);
        assertThat(changed).allSatisfy(request -> {
            assertThat(request.dedupKey()).isEqualTo("param-effective-" + id);
            assertThat(request.occurredOn()).isEqualTo(now().toLocalDate());
            assertThat(request.variables()).isEqualTo(Map.of("effectiveDate", now().toLocalDate().toString()));
        });
        // 没有“将调整”的公告
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).isEmpty();
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.published()).hasSize(AUDIENCE.size());
    }

    @Test
    void 申请撤销_安全审计员收到撤销申请待复核的通知_公告发过以后撤销的_通知全部下游企业原公告作废() {
        backfillBatchHeadroom();
        OffsetDateTime effectiveAt = now().plusDays(8);
        String id = submitted("op_auditor", plainK("6", effectiveAt));
        client.post("op_super", CHANGES + "/" + id + "/approve", "{}").ok();
        CLOCK.advance(Duration.ofDays(1));
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).hasSize(AUDIENCE.size());
        notifications.clear();

        // 申请撤销的请求里就通知了复核人；还没有撤销，不通知下游
        client.post("op_super", CHANGES + "/" + id + "/cancel", "{\"reason\":\"暂缓\"}").ok();
        assertThat(notifications.published()).hasSize(1);
        NotificationRequest cancelReview = notifications.published().get(0);
        assertThat(cancelReview.event()).isEqualTo(NotifyEvent.OP_SECURITY_REVIEW_PENDING);
        assertThat(cancelReview.enterpriseId()).isNull();
        assertThat(cancelReview.dedupKey()).matches("param-cancel-review-" + id + "-\\d{17}");
        assertThat(cancelReview.variables()).isEqualTo(Map.of("item", "参数变更的撤销申请待复核"));
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.published()).hasSize(1);

        // 另一人复核通过撤销：公告已经发过，通知下游原公告作废
        client.post("op_auditor", CHANGES + "/" + id + "/cancel/approve", "{}").ok();
        assertThat(notifications.published()).hasSize(1);
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        List<NotificationRequest> voided = notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE_VOID);
        assertThat(voided).extracting(NotificationRequest::enterpriseId).containsExactlyElementsOf(AUDIENCE);
        assertThat(voided).allSatisfy(request -> {
            assertThat(request.dedupKey()).isEqualTo("param-announce-void-" + id);
            assertThat(request.occurredOn()).isEqualTo(now().toLocalDate());
            // 和公告一样只有日期，不说是哪一项
            assertThat(request.variables())
                    .isEqualTo(Map.of("effectiveDate", effectiveAt.toLocalDate().toString()));
        });
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.published()).hasSize(1 + AUDIENCE.size());
    }

    @Test
    void 公告还没到发出日就撤销了的_公告不发_也不通知作废() {
        backfillBatchHeadroom();
        OffsetDateTime effectiveAt = now().plusDays(8);
        String id = submitted("op_auditor", plainK("6", effectiveAt));
        client.post("op_super", CHANGES + "/" + id + "/approve", "{}").ok();
        client.post("op_super", CHANGES + "/" + id + "/cancel", "{\"reason\":\"暂缓\"}").ok();
        client.post("op_auditor", CHANGES + "/" + id + "/cancel/approve", "{}").ok();

        // 过了原定的发出日、生效时间，都没有给下游的通知
        CLOCK.advance(Duration.ofDays(9));
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(activator.activateDue()).isZero();
        assertThat(notifications.published()).extracting(NotificationRequest::event)
                .containsExactly(NotifyEvent.OP_SECURITY_REVIEW_PENDING, NotifyEvent.OP_SECURITY_REVIEW_PENDING);
        assertThat(paramReader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
    }

    @Test
    void 撤销待复核时到了生效时间_照常生效_撤销申请关闭_之后复核撤销不了() {
        backfillBatchHeadroom();
        String id = submitted("op_auditor", submitBody(PlatformParams.CHANGE_TYPE, "disclosure.k", "6",
                now().plusDays(2), null));
        client.post("op_super", CHANGES + "/" + id + "/approve", "{}").ok();
        client.post("op_super", CHANGES + "/" + id + "/cancel", "{\"reason\":\"暂缓\"}").ok();

        CLOCK.advance(Duration.ofDays(2));
        assertThat(activator.activateDue()).isEqualTo(1);
        JsonNode change = client.get("op_auditor", CHANGES + "/" + id).ok().get("change");
        assertThat(change.get("status").asText()).isEqualTo("EFFECTIVE");
        assertThat(change.get("cancelStatus").asText()).isEqualTo("CLOSED");
        assertThat(change.get("cancelReviewComment").asText()).isEqualTo("变更已按原定时间生效，撤销申请关闭");
        assertThat(change.has("cancelReviewerName")).isFalse();
        assertThat(change.get("canReviewCancel").asBoolean()).isFalse();
        assertThat(paramReader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        client.post("op_auditor", CHANGES + "/" + id + "/cancel/approve", "{}").denied(409, 3102);
        client.post("op_auditor", CHANGES + "/" + id + "/cancel/reject", "{\"comment\":\"x\"}").denied(409, 3102);
    }

    @Test
    void 不公告的规则型变更_只有待复核通知_驳回了的不再有别的通知() {
        String id = submitted("op_operator", submitBody(ApiTestRule.CODE, "default", "{\"gate\":\"open\"}", null, null));
        assertThat(notifications.published()).extracting(NotificationRequest::event)
                .containsExactly(NotifyEvent.OP_SECURITY_REVIEW_PENDING);

        client.post("op_auditor", CHANGES + "/" + id + "/reject", "{\"comment\":\"依据不足\"}").ok();
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.published()).hasSize(1);
    }
}
