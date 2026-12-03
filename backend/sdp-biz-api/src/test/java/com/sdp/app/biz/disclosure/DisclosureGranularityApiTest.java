package com.sdp.app.biz.disclosure;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.disclosure.DisclosureApiClient.Reply;
import com.sdp.app.biz.params.DownstreamAudience;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.EffectiveStores;
import com.sdp.params.ParamActivator;
import com.sdp.params.ParamBeans;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamClock;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.params.ParamNoticeDispatcher;
import com.sdp.params.disclosure.CachedDisclosureGranularityReader;
import com.sdp.params.disclosure.DisclosureCategory;
import com.sdp.params.disclosure.DisclosureCategoryLookup;
import com.sdp.params.disclosure.DisclosureGranularityChangeType;
import com.sdp.params.disclosure.DisclosureGranularityStore;
import com.sdp.params.disclosure.DisclosureParamBeans;
import com.sdp.params.disclosure.GranularityRecordingStore;
import com.sdp.params.disclosure.persistence.biz.DisclosureApiItTables;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 分品类披露粒度的页面接口，在真的应用上走：真的启动类和 application.yml、替身登录、权限检查、统一的出错响应、
 * 业务库（用业务后台自己的账号）、真的品类树（只读）。披露粒度的两张表和参数中心的三张表都换成了照迁移脚本建的
 * 临时表（it_dsc_api_ 开头），不动整个环境共用的现行配置；审计和通知放在内存里；生效任务关掉，由测试拨时钟以后手动跑一轮。
 * “全部下游企业”换成固定的三家。品类树外面另加两个认得出来的测试大类（编码以 T_M4_03_ 开头，不进库）：
 * 一个停用的，一个表里没有配置的。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "sdp.params.activation.enabled=false")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class, DisclosureGranularityApiTest.ItConfig.class})
class DisclosureGranularityApiTest {

    private static final DisclosureApiItTables TABLES = new DisclosureApiItTables("api");
    private static final MutableClock CLOCK = new MutableClock();
    private static final List<Long> AUDIENCE = List.of(9620003L, 9620002L, 9620001L);
    private static final String CODE = DisclosureGranularityChangeType.CODE;

    private static final String BASE = "/api/biz/disclosure/granularity";
    private static final String PARAM_CHANGES = "/api/biz/param-changes";
    private static final String HOT_ROLLED_COIL = "HOT_ROLLED_COIL";
    private static final String PIPE = "PIPE";
    private static final String STAINLESS_STEEL = "STAINLESS_STEEL";
    private static final String DISABLED = "T_M4_03_DISABLED";
    private static final String UNCONFIGURED = "T_M4_03_NEW";
    private static final List<DisclosureCategory> EXTRA = List.of(
            new DisclosureCategory(DISABLED, "T-M4-03 测试用的停用大类", false, 4),
            new DisclosureCategory(UNCONFIGURED, "T-M4-03 测试用的新大类", true, 3));
    private static final List<String> SEEDED = List.of("CONSTRUCTION_STEEL", HOT_ROLLED_COIL, "MEDIUM_PLATE",
            "COLD_ROLLED_COATED", PIPE, "SECTION_STEEL", "SPECIAL_STEEL", STAINLESS_STEEL, "AUX_MATERIAL");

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

        @Bean(DisclosureParamBeans.GRANULARITY_STORE)
        DisclosureGranularityStore disclosureGranularityStore(
                @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate jdbc) {
            return TABLES.granularityStore(jdbc);
        }

        @Bean
        ParamClock paramClock() {
            return new ParamClock(CLOCK);
        }

        /** “全部下游企业”固定成三家，不去读共用环境里的企业表。 */
        @Bean
        @Primary
        DownstreamAudience fixedDownstreamAudience() {
            return (batchSize, consumer) -> consumer.accept(AUDIENCE);
        }

        /** 真的品类树外面再加两个测试大类。 */
        @Bean
        @Primary
        DisclosureCategoryLookup categoriesWithTestOnes(
                @Qualifier("disclosureCategoryLookup") DisclosureCategoryLookup real) {
            return new DisclosureCategoryLookup() {

                @Override
                public Optional<DisclosureCategory> find(String categoryCode) {
                    return EXTRA.stream().filter(category -> category.code().equals(categoryCode)).findFirst()
                            .or(() -> real.find(categoryCode));
                }

                @Override
                public List<DisclosureCategory> all() {
                    List<DisclosureCategory> all = new ArrayList<>(real.all());
                    all.addAll(EXTRA);
                    return all;
                }
            };
        }
    }

    @LocalServerPort
    private int port;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private ParamActivator activator;
    @Autowired
    private ParamNoticeDispatcher noticeDispatcher;
    @Autowired
    private InMemoryAuditLogger audit;
    @Autowired
    private InMemoryNotificationPublisher notifications;
    @Autowired
    private DisclosureGranularityReader reader;

    private DisclosureApiClient client;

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
        TABLES.reset();
        audit.clear();
        notifications.clear();
        client = new DisclosureApiClient(port);
    }

    // ---------------------------------------------------------------- 辅助

    private static OffsetDateTime now() {
        return OffsetDateTime.ofInstant(CLOCK.instant(), ZoneId.of("Asia/Shanghai"));
    }

    private static Map<String, Object> value(String finestRegion, String finestTime, String specLevel,
            String subProductRegion, String wholePeriod) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("finestRegion", finestRegion);
        value.put("finestTime", finestTime);
        value.put("specLevel", specLevel);
        value.put("subProductRegion", subProductRegion);
        value.put("wholePeriod", wholePeriod);
        return value;
    }

    /** 测试里关闭提前公告时填的原因。 */
    private static final String OFF_REASON = "测试：按监管要求尽快收紧，不提前公告";

    /**
     * 一条提交的请求。
     *
     * <p>T-M0-12 返工以后收紧类的变更默认提前 7 天公告，不提前的要关闭提前公告并填原因。这里约定：
     * 复核通过后即生效的（effectiveAt 为 null）按“关闭提前公告并填了原因”提交；指定了生效时间的，公告的几项都不填
     * （收紧默认 7 天，放宽至少 7 天）。公告的几项都不填的请求用 {@link #plainBody}。
     */
    private static Map<String, Object> body(Map<String, Object> value, OffsetDateTime effectiveAt) {
        Map<String, Object> body = plainBody(value, effectiveAt);
        if (effectiveAt == null) {
            body.put("announceOff", true);
            body.put("announceOffReason", OFF_REASON);
        }
        return body;
    }

    private static Map<String, Object> plainBody(Map<String, Object> value, OffsetDateTime effectiveAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("value", value);
        body.put("reason", "T-M4-03 应用级测试提交的变更");
        body.put("effectiveMode", effectiveAt == null ? "ON_APPROVAL" : "AT_TIME");
        if (effectiveAt != null) {
            body.put("effectiveAt", effectiveAt.toString());
        }
        return body;
    }

    private Reply submit(String account, String categoryCode, Map<String, Object> value, OffsetDateTime effectiveAt) {
        return client.post(account, BASE + "/" + categoryCode + "/changes", body(value, effectiveAt));
    }

    private Reply submitRaw(String account, String categoryCode, Map<String, Object> body) {
        return client.post(account, BASE + "/" + categoryCode + "/changes", body);
    }

    private Reply approve(String account, String changeId) {
        return client.post(account, PARAM_CHANGES + "/" + changeId + "/approve", "{}");
    }

    private static String at(String categoryCode, OffsetDateTime time) {
        return BASE + "/" + categoryCode + "/at?time=" + URLEncoder.encode(time.toString(), StandardCharsets.UTF_8);
    }

    private static JsonNode item(JsonNode list, String categoryCode) {
        for (JsonNode item : list.get("items")) {
            if (item.get("categoryCode").asText().equals(categoryCode)) {
                return item;
            }
        }
        throw new AssertionError("列表里没有大类 " + categoryCode);
    }

    private static List<String> texts(JsonNode array, String field) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.get(field).asText()));
        return values;
    }

    private static List<String> valueOf(JsonNode value) {
        return List.of(value.get("finestRegion").asText(), value.get("finestTime").asText(),
                value.get("specLevel").asText(), value.get("subProductRegion").asText(),
                value.get("wholePeriod").asText());
    }

    /** 四个接口各调一次。 */
    private List<Reply> callAll(String account) {
        return List.of(
                client.get(account, BASE),
                client.get(account, BASE + "/" + PIPE + "/versions"),
                client.get(account, at(PIPE, now())),
                submit(account, PIPE, value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER"), null));
    }

    // ---------------------------------------------------------------- 接线

    @Test
    void 接线_规则内容的存取外面包了披露粒度的写入_变更类型登记了_读取入口读得到() {
        EffectiveStores stores = context.getBean(EffectiveStores.class);
        assertThat(context.getBeansOfType(EffectiveStores.class)).hasSize(1);
        assertThat(stores.rules()).isInstanceOf(GranularityRecordingStore.class);
        assertThat(stores.platform()).isNotInstanceOf(GranularityRecordingStore.class);
        assertThat(stores.of(CODE)).isSameAs(stores.rules());
        assertThat(context.getBeansOfType(ReviewableChangeType.class).values())
                .extracting(ReviewableChangeType::code).contains(PlatformParams.CHANGE_TYPE, CODE)
                .doesNotHaveDuplicates();

        assertThat(reader).isInstanceOf(CachedDisclosureGranularityReader.class);
        CategoryDisclosureGranularity hotRolled = reader.fresh().configured(HOT_ROLLED_COIL);
        assertThat(hotRolled.granularity().wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(hotRolled.initial()).isTrue();
    }

    // ---------------------------------------------------------------- 谁能看、谁能提交

    @Test
    void 没有登录_四个接口都是1101() {
        assertThat(callAll(null)).hasSize(4).allSatisfy(reply -> reply.denied(401, 1101));
    }

    @Test
    void 上游和下游的人_没有防反推参数权限的平台人员_四个接口都是1102_变更没有进库() {
        for (String account : List.of("up_admin", "dn_admin", "op_finance", "op_conflict")) {
            assertThat(callAll(account)).as(account).allSatisfy(reply -> reply.denied(403, 1102));
        }
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).isEmpty();
    }

    @Test
    void 运营只能看_提交不了_安全审计员和超级管理员能提交() {
        List<Reply> replies = callAll("op_operator");
        replies.subList(0, 3).forEach(Reply::ok);
        replies.get(3).denied(403, 1102);
        JsonNode forOperator = client.get("op_operator", BASE).ok();
        assertThat(forOperator.get("items")).allSatisfy(item -> assertThat(item.get("canSubmit").asBoolean())
                .isFalse());
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).isEmpty();

        assertThat(item(client.get("op_auditor", BASE).ok(), PIPE).get("canSubmit").asBoolean()).isTrue();
        assertThat(item(client.get("op_super", BASE).ok(), PIPE).get("canSubmit").asBoolean()).isTrue();
    }

    // ---------------------------------------------------------------- 现行的配置

    @Test
    void 列表_九个大类的起步值_整周期都是旬_可选的整周期只有旬月季年() {
        JsonNode list = client.get("op_auditor", BASE).ok();

        assertThat(texts(list.get("items"), "categoryCode")).containsAll(SEEDED).contains(DISABLED, UNCONFIGURED)
                .doesNotHaveDuplicates();
        for (String code : SEEDED) {
            JsonNode item = item(list, code);
            // 需求文档 V0.14（业务方 2026-12-01 确认）：所有大类的整周期都是旬
            assertThat(item.get("value").get("wholePeriod").asText()).as(code).isEqualTo("TEN_DAY");
            assertThat(item.get("versionNo").asInt()).as(code).isZero();
            assertThat(item.get("initial").asBoolean()).as(code).isTrue();
            assertThat(item.has("effectiveFrom")).as(code).isFalse();
            assertThat(item.has("inFlight")).as(code).isFalse();
            assertThat(item.get("categoryEnabled").asBoolean()).as(code).isTrue();
            assertThat(item.get("canSubmit").asBoolean()).as(code).isTrue();
            // 全平台的最细粒度是地级市、日，实际生效的和配置的一样
            assertThat(valueOf(item.get("effective"))).as(code).isEqualTo(valueOf(item.get("value")));
            // 起步值的规格层级都没有超出大类现在的标准化深度
            int specDepth = Map.of("PRODUCT", 2, "MATERIAL", 3, "SPEC_BAND", 4)
                    .get(item.get("value").get("specLevel").asText());
            assertThat(specDepth).as(code).isLessThanOrEqualTo(item.get("depth").asInt());
        }

        JsonNode hotRolled = item(list, HOT_ROLLED_COIL);
        assertThat(hotRolled.get("categoryName").asText()).isEqualTo("热轧板卷");
        assertThat(hotRolled.get("depth").asInt()).isEqualTo(4);
        assertThat(hotRolled.get("depthName").asText()).isEqualTo("规格段");
        assertThat(valueOf(hotRolled.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY");
        assertThat(hotRolled.get("valueLabel").asText())
                .isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：地级市、整旬");
        assertThat(hotRolled.get("specBandDrillOpen").asBoolean()).isTrue();

        JsonNode stainless = item(list, STAINLESS_STEEL);
        assertThat(valueOf(stainless.get("value")))
                .containsExactly("PROVINCE", "TEN_DAY", "PRODUCT", "PROVINCE", "TEN_DAY");
        assertThat(stainless.get("specBandDrillOpen").asBoolean()).isFalse();

        assertThat(texts(list.get("options").get("wholePeriod"), "value"))
                .containsExactly("TEN_DAY", "MONTH", "QUARTER", "YEAR");
        assertThat(texts(list.get("options").get("wholePeriod"), "label")).containsExactly("旬", "月", "季", "年");
        assertThat(texts(list.get("options").get("finestTime"), "value"))
                .containsExactly("DAY", "WEEK", "TEN_DAY", "MONTH");
        // 可选的取值从细到粗
        assertThat(texts(list.get("options").get("specLevel"), "value"))
                .containsExactly("SPEC_BAND", "MATERIAL", "PRODUCT");
        assertThat(list.get("globalFinestRegion").asText()).isEqualTo("CITY");
        assertThat(list.get("globalFinestTime").asText()).isEqualTo("DAY");
        assertThat(list.get("loosenAnnounceMinDays").asInt()).isEqualTo(7);
        assertThat(list.get("revision").asInt()).isZero();
    }

    @Test
    void 列表_停用的大类看得到但不能提交_表里没有配置的大类按最粗的一组() {
        JsonNode list = client.get("op_auditor", BASE).ok();

        JsonNode disabled = item(list, DISABLED);
        assertThat(disabled.get("categoryEnabled").asBoolean()).isFalse();
        assertThat(disabled.get("canSubmit").asBoolean()).isFalse();
        JsonNode unconfigured = item(list, UNCONFIGURED);
        assertThat(valueOf(unconfigured.get("value")))
                .containsExactly("PROVINCE", "TEN_DAY", "PRODUCT", "PROVINCE", "TEN_DAY");
        assertThat(unconfigured.get("versionNo").asInt()).isZero();
        assertThat(unconfigured.get("initial").asBoolean()).isTrue();
        assertThat(unconfigured.get("canSubmit").asBoolean()).isTrue();
        assertThat(unconfigured.get("depthName").asText()).isEqualTo("材质");
    }

    // ---------------------------------------------------------------- 提交、复核、生效

    @Test
    void 收紧的变更_提交_另一人复核_当场生效_列表_历史版本_某个时刻的版本都对_通知各发一次() {
        JsonNode change = submit("op_auditor", HOT_ROLLED_COIL,
                value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"), null).ok();
        String id = change.get("changeId").asText();
        assertThat(change.get("status").asText()).isEqualTo("IN_REVIEW");
        assertThat(change.get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(change.get("changeNo").asText()).startsWith("DSG-");
        // 关闭了提前公告：天数是 0，没有排公告
        assertThat(change.get("announceDays").asInt()).isZero();
        assertThat(change.get("announceOff").asBoolean()).isTrue();
        assertThat(change.has("announcePlannedAt")).isFalse();
        assertThat(change.has("effectiveAt")).isFalse();
        // 待复核通知发给安全审计员（PRD 08 第 8.3 节“安全类待复核事项”）
        assertThat(notifications.published()).extracting(NotificationRequest::event)
                .containsExactly(NotifyEvent.OP_SECURITY_REVIEW_PENDING);

        // 在途：列表上看得到，现行的还是旧的，这个大类不能再提交
        JsonNode pending = item(client.get("op_auditor", BASE).ok(), HOT_ROLLED_COIL);
        assertThat(pending.get("inFlight").get("changeId").asText()).isEqualTo(id);
        assertThat(pending.get("inFlight").get("status").asText()).isEqualTo("IN_REVIEW");
        assertThat(pending.get("inFlight").get("submittedByMe").asBoolean()).isTrue();
        assertThat(valueOf(pending.get("inFlight").get("value")))
                .containsExactly("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH");
        assertThat(pending.get("canSubmit").asBoolean()).isFalse();
        assertThat(valueOf(pending.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY");
        assertThat(item(client.get("op_super", BASE).ok(), HOT_ROLLED_COIL).get("inFlight").get("submittedByMe")
                .asBoolean()).isFalse();
        submit("op_super", HOT_ROLLED_COIL, value("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"), null)
                .denied(409, 3531);

        // 提交人自己复核不了；运营没有操作权限也复核不了；换一个人复核，收紧的当场生效
        approve("op_auditor", id).denied(403, 1530);
        approve("op_operator", id).denied(403, 1102);
        CLOCK.advance(Duration.ofHours(2));
        approve("op_super", id).ok();
        assertThat(client.get("op_super", PARAM_CHANGES + "/" + id).ok().get("change").get("status").asText())
                .isEqualTo("EFFECTIVE");

        JsonNode list = client.get("op_auditor", BASE).ok();
        JsonNode current = item(list, HOT_ROLLED_COIL);
        assertThat(valueOf(current.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH");
        assertThat(current.get("versionNo").asInt()).isEqualTo(1);
        assertThat(current.get("initial").asBoolean()).isFalse();
        assertThat(OffsetDateTime.parse(current.get("effectiveFrom").asText()).toInstant())
                .isEqualTo(CLOCK.instant());
        assertThat(current.has("inFlight")).isFalse();
        assertThat(current.get("canSubmit").asBoolean()).isTrue();
        assertThat(list.get("revision").asInt()).isEqualTo(1);
        assertThat(item(list, PIPE).get("versionNo").asInt()).isZero();
        // 读取入口（给查询引擎用的）现查也是新的
        assertThat(reader.fresh().configured(HOT_ROLLED_COIL).versionNo()).isEqualTo(1);
        assertThat(TABLES.granularityRows()).containsExactly(9, 10);

        // 历史版本：新的在前，最后是起步值
        JsonNode versions = client.get("op_operator", BASE + "/" + HOT_ROLLED_COIL + "/versions").ok();
        assertThat(versions).hasSize(2);
        assertThat(versions.get(0).get("versionNo").asInt()).isEqualTo(1);
        assertThat(versions.get(0).get("changeId").asText()).isEqualTo(id);
        assertThat(versions.get(0).get("changeNo").asText()).isEqualTo(change.get("changeNo").asText());
        assertThat(versions.get(0).get("initial").asBoolean()).isFalse();
        assertThat(versions.get(1).get("versionNo").asInt()).isZero();
        assertThat(versions.get(1).get("initial").asBoolean()).isTrue();
        assertThat(versions.get(1).has("changeNo")).isFalse();
        assertThat(versions.get(1).has("effectiveFrom")).isFalse();
        assertThat(valueOf(versions.get(1).get("value")))
                .containsExactly("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY");

        // 某个时刻生效的是哪一版：生效以前是起步值，生效那一刻起是新的一版
        JsonNode before = client.get("op_operator", at(HOT_ROLLED_COIL, now().minusHours(1))).ok();
        assertThat(before.get("categoryCode").asText()).isEqualTo(HOT_ROLLED_COIL);
        assertThat(before.get("version").get("versionNo").asInt()).isZero();
        JsonNode after = client.get("op_operator", at(HOT_ROLLED_COIL, now())).ok();
        assertThat(after.get("version").get("versionNo").asInt()).isEqualTo(1);
        assertThat(after.get("version").get("changeNo").asText()).isEqualTo(change.get("changeNo").asText());

        // 关闭了提前公告的，生效以后由定时任务通知全部下游企业（PRD 08 第 8.2 节“披露参数已调整（未提前公告）”），
        // 只发一次；没有“披露参数将调整”的公告
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_CHANGED)).isEmpty();
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_CHANGED))
                .extracting(NotificationRequest::enterpriseId).containsExactlyElementsOf(AUDIENCE);
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).isEmpty();
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.published()).hasSize(1 + AUDIENCE.size());
        // 审计：提交、复核、生效各一条
        assertThat(audit.of(AuditAction.PARAM_CHANGE)).filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS)
                .hasSize(3);
    }

    @Test
    void 放宽的变更_要指定生效时间并至少提前七天公告_到时间才生效() {
        // 钢管的起步值是地级市、日、规格段、省、旬（整周期已经是最细的一档）：把品名以下可组合的地区从省放到地级市
        Map<String, Object> looser = value("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY");
        // 复核通过后即生效：不行；生效时间离现在不到七天：不行；放宽的不能关闭提前公告
        submitRaw("op_auditor", PIPE, plainBody(looser, null)).denied(400, 2531);
        submit("op_auditor", PIPE, looser, now().plusDays(6)).denied(400, 2531);
        submit("op_auditor", PIPE, looser, null).denied(400, 2532);
        Map<String, Object> offAtTime = plainBody(looser, now().plusDays(7));
        offAtTime.put("announceOff", true);
        offAtTime.put("announceOffReason", OFF_REASON);
        submitRaw("op_auditor", PIPE, offAtTime).denied(400, 2532);

        OffsetDateTime effectiveAt = now().plusDays(7);
        JsonNode change = submit("op_auditor", PIPE, looser, effectiveAt).ok();
        assertThat(change.get("direction").asText()).isEqualTo("LOOSEN");
        assertThat(change.get("announceDays").asInt()).isEqualTo(7);
        assertThat(change.get("announceOff").asBoolean()).isFalse();
        // 公告排在生效时间减 7 天，也就是现在
        assertThat(OffsetDateTime.parse(change.get("announcePlannedAt").asText()).toInstant())
                .isEqualTo(effectiveAt.minusDays(7).toInstant());
        assertThat(OffsetDateTime.parse(change.get("effectiveAt").asText()).toInstant())
                .isEqualTo(effectiveAt.toInstant());
        String id = change.get("changeId").asText();
        approve("op_super", id).ok();

        JsonNode pending = item(client.get("op_auditor", BASE).ok(), PIPE);
        assertThat(pending.get("inFlight").get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(pending.get("inFlight").get("direction").asText()).isEqualTo("LOOSEN");
        assertThat(pending.get("value").get("subProductRegion").asText()).isEqualTo("PROVINCE");
        assertThat(pending.get("versionNo").asInt()).isZero();
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).hasSize(AUDIENCE.size())
                .allSatisfy(request -> assertThat(request.variables())
                        .isEqualTo(Map.of("effectiveDate", effectiveAt.toLocalDate().toString())));

        // 没到时间不生效
        CLOCK.advance(Duration.ofDays(6));
        assertThat(activator.activateDue()).isZero();
        assertThat(item(client.get("op_auditor", BASE).ok(), PIPE).get("versionNo").asInt()).isZero();
        // 到时间生效
        CLOCK.advance(Duration.ofDays(1));
        assertThat(activator.activateDue()).isEqualTo(1);
        JsonNode current = item(client.get("op_auditor", BASE).ok(), PIPE);
        assertThat(current.get("value").get("subProductRegion").asText()).isEqualTo("CITY");
        assertThat(current.get("versionNo").asInt()).isEqualTo(1);
        assertThat(current.has("inFlight")).isFalse();
        assertThat(client.get("op_auditor", at(PIPE, effectiveAt.minusSeconds(1))).ok().get("version")
                .get("versionNo").asInt()).isZero();
        assertThat(client.get("op_auditor", at(PIPE, effectiveAt)).ok().get("version").get("versionNo").asInt())
                .isEqualTo(1);
    }

    @Test
    void 收紧的变更_不填默认提前七天公告_到发出日才发_关闭提前公告必须填原因() {
        // 钢管：整周期从旬收到季，只变粗，是收紧
        Map<String, Object> tighter = value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER");
        // 公告的几项都不填：默认提前 7 天，所以复核通过后即生效、生效时间不到 7 天的都不收
        submitRaw("op_auditor", PIPE, plainBody(tighter, null)).denied(400, 2531);
        submitRaw("op_auditor", PIPE, plainBody(tighter, now().plusDays(3))).denied(400, 2531);
        // 关闭提前公告必须填原因；天数填 0 不是关闭
        Map<String, Object> offWithoutReason = plainBody(tighter, null);
        offWithoutReason.put("announceOff", true);
        submitRaw("op_auditor", PIPE, offWithoutReason).denied(400, 2533);
        Map<String, Object> zeroDays = plainBody(tighter, now().plusDays(10));
        zeroDays.put("announceDays", 0);
        submitRaw("op_auditor", PIPE, zeroDays).denied(400, 2003);
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).isEmpty();

        OffsetDateTime effectiveAt = now().plusDays(8);
        JsonNode change = submitRaw("op_auditor", PIPE, plainBody(tighter, effectiveAt)).ok();
        assertThat(change.get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(change.get("announceDays").asInt()).isEqualTo(7);
        assertThat(change.get("announceOff").asBoolean()).isFalse();
        assertThat(OffsetDateTime.parse(change.get("announcePlannedAt").asText()).toInstant())
                .isEqualTo(effectiveAt.minusDays(7).toInstant());
        approve("op_super", change.get("changeId").asText()).ok();

        // 发出日（生效时间减 7 天）以前不发，到了才发
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).isEmpty();
        CLOCK.advance(Duration.ofDays(1));
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).hasSize(AUDIENCE.size())
                .allSatisfy(request -> assertThat(request.variables())
                        .isEqualTo(Map.of("effectiveDate", effectiveAt.toLocalDate().toString())));
        assertThat(noticeDispatcher.dispatchPending()).isZero();
    }

    @Test
    void 表里没有配置的大类_生效一版以后表里有了它_历史里是新的一版加最粗的那一组() {
        OffsetDateTime effectiveAt = now().plusDays(7);
        String id = submit("op_auditor", UNCONFIGURED, value("PROVINCE", "TEN_DAY", "MATERIAL", "PROVINCE", "MONTH"),
                effectiveAt).ok().get("changeId").asText();
        approve("op_super", id).ok();
        CLOCK.advance(Duration.ofDays(7));
        assertThat(activator.activateDue()).isEqualTo(1);

        assertThat(TABLES.granularityRows()).containsExactly(10, 10);
        JsonNode versions = client.get("op_auditor", BASE + "/" + UNCONFIGURED + "/versions").ok();
        assertThat(versions).hasSize(2);
        assertThat(valueOf(versions.get(0).get("value")))
                .containsExactly("PROVINCE", "TEN_DAY", "MATERIAL", "PROVINCE", "MONTH");
        assertThat(valueOf(versions.get(1).get("value")))
                .containsExactly("PROVINCE", "TEN_DAY", "PRODUCT", "PROVINCE", "TEN_DAY");
        assertThat(versions.get(1).get("initial").asBoolean()).isTrue();
    }

    // ---------------------------------------------------------------- 取值的合法范围

    @Test
    void 整周期配到日或周的_提交时就拒绝_2821() {
        Reply day = submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "DAY"), null);
        day.denied(400, 2821);
        assertThat(day.body().get("message").asText()).contains("旬、月、季、年");
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "WEEK"), null).denied(400, 2821);
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "HOUR"), null).denied(400, 2821);
        // 四档都收（月、季、年是收紧，可以复核通过后即生效；一个大类同时只能有一条在途，所以各用一个大类）
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER"), null).ok();
        submit("op_auditor", "SECTION_STEEL", value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "YEAR"), null).ok();
        submit("op_auditor", "MEDIUM_PLATE", value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"), null).ok();
        // 旬：起步值的整周期已经是旬，换一项来改（品名以下可组合的地区放到地级市，是放宽，要提前七天）
        submit("op_auditor", "CONSTRUCTION_STEEL", value("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY"),
                now().plusDays(7)).ok();
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).hasSize(4);
    }

    @Test
    void 层级之间的约束和请求体的格式() {
        // 品名以下的地区不能比品名一级的更细
        submit("op_auditor", PIPE, value("PROVINCE", "DAY", "SPEC_BAND", "CITY", "MONTH"), null).denied(400, 2822);
        // 整周期不能比品名一级的最细时间粒度更细
        submit("op_auditor", PIPE, value("CITY", "MONTH", "SPEC_BAND", "PROVINCE", "TEN_DAY"), null)
                .denied(400, 2822);
        // 不认识的取值、缺项
        submit("op_auditor", PIPE, value("COUNTY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"), null).denied(400, 2003);
        Map<String, Object> missing = value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH");
        missing.remove("specLevel");
        submit("op_auditor", PIPE, missing, null).denied(400, 2002);
        Map<String, Object> noReason = body(value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER"), null);
        noReason.remove("reason");
        client.post("op_auditor", BASE + "/" + PIPE + "/changes", noReason).denied(400, 2002);
        // 和现行的一样
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "TEN_DAY"), null).denied(409, 3532);
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).isEmpty();
    }

    @Test
    void 大类不存在3820_停用3821_规格层级超出标准化深度3822() {
        client.get("op_auditor", BASE + "/T_M4_03_NO_SUCH/versions").denied(404, 3820);
        client.get("op_auditor", at("T_M4_03_NO_SUCH", now())).denied(404, 3820);
        submit("op_auditor", "T_M4_03_NO_SUCH", value("PROVINCE", "DAY", "PRODUCT", "PROVINCE", "MONTH"), null)
                .denied(404, 3820);

        submit("op_auditor", DISABLED, value("PROVINCE", "MONTH", "PRODUCT", "PROVINCE", "YEAR"), null)
                .denied(409, 3821);
        assertThat(client.get("op_auditor", BASE + "/" + DISABLED + "/versions").ok()).hasSize(1);

        // 当前的标准化深度是启用的品名里最低的那个。不锈钢现在只到品名：配到材质、规格段都不收
        Reply tooDeep = submit("op_auditor", STAINLESS_STEEL,
                value("PROVINCE", "TEN_DAY", "MATERIAL", "PROVINCE", "MONTH"), now().plusDays(7));
        tooDeep.denied(409, 3822);
        assertThat(tooDeep.body().get("message").asText()).contains("品名");
        submit("op_auditor", STAINLESS_STEEL, value("PROVINCE", "TEN_DAY", "SPEC_BAND", "PROVINCE", "MONTH"),
                now().plusDays(7)).denied(409, 3822);
        // 冷轧及涂镀现在到材质：配到规格段不收，在材质以内调整可以
        Reply beyondMaterial = submit("op_auditor", "COLD_ROLLED_COATED",
                value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"), now().plusDays(7));
        beyondMaterial.denied(409, 3822);
        assertThat(beyondMaterial.body().get("message").asText()).contains("材质");
        submit("op_auditor", "COLD_ROLLED_COATED", value("CITY", "DAY", "PRODUCT", "PROVINCE", "MONTH"), null).ok();
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).hasSize(1);
    }

    @Test
    void 全平台的最细地区粒度收到省以后_实际生效的跟着变粗_大类不能再配地级市3823() {
        // 走参数中心的接口把全平台的最细地区粒度收紧到省（收紧的复核通过后即生效）
        Map<String, Object> global = new LinkedHashMap<>();
        global.put("paramType", PlatformParams.CHANGE_TYPE);
        global.put("objectKey", "disclosure.finestRegion");
        global.put("value", "PROVINCE");
        global.put("reason", "T-M4-03 应用级测试");
        global.put("effectiveMode", "ON_APPROVAL");
        global.put("announceOff", true);
        global.put("announceOffReason", OFF_REASON);
        String id = client.post("op_auditor", PARAM_CHANGES, global).ok().get("change").get("changeId").asText();
        approve("op_super", id).ok();

        JsonNode list = client.get("op_auditor", BASE).ok();
        assertThat(list.get("globalFinestRegion").asText()).isEqualTo("PROVINCE");
        JsonNode hotRolled = item(list, HOT_ROLLED_COIL);
        // 配置的还是地级市，实际生效的按全平台的收到省
        assertThat(valueOf(hotRolled.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY");
        assertThat(valueOf(hotRolled.get("effective")))
                .containsExactly("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "TEN_DAY");
        assertThat(reader.fresh().effective(HOT_ROLLED_COIL).finestRegion().name()).isEqualTo("PROVINCE");

        Reply finer = submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER"), null);
        finer.denied(409, 3823);
        assertThat(finer.body().get("message").asText()).contains("地区");
        submit("op_auditor", PIPE, value("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER"), null).ok();
    }

    @Test
    void 查某个时刻的版本_时刻晚于现在2823_没给或者写错的是格式错误() {
        client.get("op_auditor", at(PIPE, now().plusSeconds(1))).denied(400, 2823);
        client.get("op_auditor", BASE + "/" + PIPE + "/at").denied(400, 2002);
        client.get("op_auditor", BASE + "/" + PIPE + "/at?time=yesterday").denied(400, 2003);
        JsonNode at = client.get("op_auditor", at(PIPE, now())).ok();
        assertThat(at.get("version").get("versionNo").asInt()).isZero();
        assertThat(OffsetDateTime.parse(at.get("time").asText()).toInstant()).isEqualTo(CLOCK.instant());
    }
}
