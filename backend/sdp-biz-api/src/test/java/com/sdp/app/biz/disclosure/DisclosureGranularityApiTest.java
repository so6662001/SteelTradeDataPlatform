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
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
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
import java.util.Arrays;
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
    private static final String IMPACT = "/api/biz/disclosure/whole-period/impact?defaultValue=";
    private static final String DEFAULT_PARAM = "disclosure.wholePeriod";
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

    /** 五项的取值；整周期不单独设（JSON 里是 null）的那一项是 null。 */
    private static List<String> valueOf(JsonNode value) {
        assertThat(value.has("wholePeriod")).as("整周期这一项总是给出来，不单独设的是 null").isTrue();
        return Arrays.asList(value.get("finestRegion").asText(), value.get("finestTime").asText(),
                value.get("specLevel").asText(), value.get("subProductRegion").asText(),
                value.get("wholePeriod").isNull() ? null : value.get("wholePeriod").asText());
    }

    /** 五个接口各调一次：前四个是看的，最后一个是提交。 */
    private List<Reply> callAll(String account) {
        return List.of(
                client.get(account, BASE),
                client.get(account, BASE + "/" + PIPE + "/versions"),
                client.get(account, at(PIPE, now())),
                client.get(account, IMPACT + "MONTH"),
                submit(account, PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"), null));
    }

    /** 让一个大类的一份配置生效：安全审计员提交（复核通过后即生效，关闭提前公告），超级管理员复核。只能用在收紧类上。 */
    private void takeEffect(String categoryCode, Map<String, Object> value) {
        JsonNode change = submit("op_auditor", categoryCode, value, null).ok();
        assertThat(change.get("direction").asText()).as("%s 的这份配置应当是收紧类", categoryCode)
                .isEqualTo("TIGHTEN");
        approve("op_super", change.get("changeId").asText()).ok();
    }

    /** 走参数中心的接口提交全平台默认值的变更；不指定生效时间的关闭提前公告。 */
    private Reply submitDefault(String account, String wholePeriod, OffsetDateTime effectiveAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paramType", PlatformParams.CHANGE_TYPE);
        body.put("objectKey", DEFAULT_PARAM);
        body.put("value", wholePeriod);
        body.put("reason", "T-M4-25 应用级测试");
        body.put("effectiveMode", effectiveAt == null ? "ON_APPROVAL" : "AT_TIME");
        if (effectiveAt == null) {
            body.put("announceOff", true);
            body.put("announceOffReason", OFF_REASON);
        } else {
            body.put("effectiveAt", effectiveAt.toString());
        }
        return client.post(account, PARAM_CHANGES, body);
    }

    /** 把全平台默认值改粗（收紧类）：提交、另一个人复核，当场生效。 */
    private void coarsenDefault(String wholePeriod) {
        JsonNode change = submitDefault("op_auditor", wholePeriod, null).ok().get("change");
        assertThat(change.get("direction").asText()).isEqualTo("TIGHTEN");
        approve("op_super", change.get("changeId").asText()).ok();
    }

    private static JsonNode impactItem(JsonNode impact, String categoryCode) {
        return item(impact, categoryCode);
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
        // 起步值不单独设整周期，实际执行的是全平台默认值（旬）；品名以下只到全国
        assertThat(hotRolled.granularity().wholePeriodSet()).isFalse();
        assertThat(hotRolled.granularity().subProductRegion()).isEqualTo(DisclosureSubProductRegion.NATIONAL);
        assertThat(reader.fresh().defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(reader.fresh().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(hotRolled.initial()).isTrue();
    }

    // ---------------------------------------------------------------- 谁能看、谁能提交

    @Test
    void 没有登录_五个接口都是1101() {
        assertThat(callAll(null)).hasSize(5).allSatisfy(reply -> reply.denied(401, 1101));
    }

    @Test
    void 上游和下游的人_没有防反推参数权限的平台人员_五个接口都是1102_变更没有进库() {
        for (String account : List.of("up_admin", "dn_admin", "op_finance", "op_conflict")) {
            assertThat(callAll(account)).as(account).allSatisfy(reply -> reply.denied(403, 1102));
        }
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).isEmpty();
    }

    @Test
    void 运营只能看_提交不了_安全审计员和超级管理员能提交() {
        List<Reply> replies = callAll("op_operator");
        replies.subList(0, 4).forEach(Reply::ok);
        replies.get(4).denied(403, 1102);
        JsonNode forOperator = client.get("op_operator", BASE).ok();
        assertThat(forOperator.get("items")).allSatisfy(item -> assertThat(item.get("canSubmit").asBoolean())
                .isFalse());
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).isEmpty();

        assertThat(item(client.get("op_auditor", BASE).ok(), PIPE).get("canSubmit").asBoolean()).isTrue();
        assertThat(item(client.get("op_super", BASE).ok(), PIPE).get("canSubmit").asBoolean()).isTrue();
    }

    // ---------------------------------------------------------------- 现行的配置

    @Test
    void 列表_九个大类的起步值_品名以下只到全国_整周期都不单独设_实际执行的是旬_可选的整周期只有旬月季年() {
        JsonNode list = client.get("op_auditor", BASE).ok();

        assertThat(texts(list.get("items"), "categoryCode")).containsAll(SEEDED).contains(DISABLED, UNCONFIGURED)
                .doesNotHaveDuplicates();
        for (String code : SEEDED) {
            JsonNode item = item(list, code);
            // 需求 21.21：品名以下可组合的地区只能是全国。需求 21.23：整周期不单独设，跟全平台默认值（旬）
            assertThat(item.get("value").get("subProductRegion").asText()).as(code).isEqualTo("NATIONAL");
            assertThat(item.get("value").get("wholePeriod").isNull()).as(code).isTrue();
            JsonNode status = item.get("wholePeriodStatus");
            assertThat(status.get("ownSet").asBoolean()).as(code).isFalse();
            assertThat(status.get("own").isNull()).as(code).isTrue();
            assertThat(status.get("defaultValue").asText()).as(code).isEqualTo("TEN_DAY");
            assertThat(status.get("effective").asText()).as(code).isEqualTo("TEN_DAY");
            assertThat(status.get("effectiveLabel").asText()).as(code).isEqualTo("旬");
            assertThat(status.get("basis").asText()).as(code).isEqualTo("DEFAULT");
            assertThat(status.get("ownFinerThanDefault").asBoolean()).as(code).isFalse();
            assertThat(item.get("versionNo").asInt()).as(code).isZero();
            assertThat(item.get("initial").asBoolean()).as(code).isTrue();
            assertThat(item.has("effectiveFrom")).as(code).isFalse();
            assertThat(item.has("inFlight")).as(code).isFalse();
            assertThat(item.get("categoryEnabled").asBoolean()).as(code).isTrue();
            assertThat(item.get("canSubmit").asBoolean()).as(code).isTrue();
            // 全平台的最细粒度是地级市、日，实际执行的前四项和配置的一样；整周期是实际执行的那个，一定有值
            assertThat(valueOf(item.get("effective")).subList(0, 4)).as(code)
                    .isEqualTo(valueOf(item.get("value")).subList(0, 4));
            assertThat(item.get("effective").get("wholePeriod").asText()).as(code).isEqualTo("TEN_DAY");
            // 起步值的规格层级都没有超出大类现在的标准化深度
            int specDepth = Map.of("PRODUCT", 2, "MATERIAL", 3, "SPEC_BAND", 4)
                    .get(item.get("value").get("specLevel").asText());
            assertThat(specDepth).as(code).isLessThanOrEqualTo(item.get("depth").asInt());
        }

        JsonNode hotRolled = item(list, HOT_ROLLED_COIL);
        assertThat(hotRolled.get("categoryName").asText()).isEqualTo("热轧板卷");
        assertThat(hotRolled.get("depth").asInt()).isEqualTo(4);
        assertThat(hotRolled.get("depthName").asText()).isEqualTo("规格段");
        assertThat(valueOf(hotRolled.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);
        assertThat(hotRolled.get("valueLabel").asText())
                .isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：全国、整周期跟全平台默认值");
        assertThat(hotRolled.get("specBandDrillOpen").asBoolean()).isTrue();

        JsonNode stainless = item(list, STAINLESS_STEEL);
        assertThat(valueOf(stainless.get("value")))
                .containsExactly("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", null);
        assertThat(stainless.get("specBandDrillOpen").asBoolean()).isFalse();

        // 品名以下可组合的地区只有全国一个选项，省、地级市不给选
        assertThat(texts(list.get("options").get("subProductRegion"), "value")).containsExactly("NATIONAL");
        assertThat(texts(list.get("options").get("subProductRegion"), "label")).containsExactly("全国");
        // 全平台默认值：平台参数 disclosure.wholePeriod，起步是旬，没有在途的变更
        JsonNode wholePeriodDefault = list.get("wholePeriodDefault");
        assertThat(wholePeriodDefault.get("paramCode").asText()).isEqualTo(DEFAULT_PARAM);
        assertThat(wholePeriodDefault.get("value").asText()).isEqualTo("TEN_DAY");
        assertThat(wholePeriodDefault.get("label").asText()).isEqualTo("旬");
        assertThat(wholePeriodDefault.has("inFlight")).isFalse();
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
                .containsExactly("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", null);
        assertThat(valueOf(unconfigured.get("effective")))
                .containsExactly("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", "TEN_DAY");
        assertThat(unconfigured.get("wholePeriodStatus").get("basis").asText()).isEqualTo("DEFAULT");
        assertThat(unconfigured.get("versionNo").asInt()).isZero();
        assertThat(unconfigured.get("initial").asBoolean()).isTrue();
        assertThat(unconfigured.get("canSubmit").asBoolean()).isTrue();
        assertThat(unconfigured.get("depthName").asText()).isEqualTo("材质");
    }

    // ---------------------------------------------------------------- 提交、复核、生效

    @Test
    void 收紧的变更_提交_另一人复核_当场生效_列表_历史版本_某个时刻的版本都对_通知各发一次() {
        JsonNode change = submit("op_auditor", HOT_ROLLED_COIL,
                value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"), null).ok();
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
                .containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
        assertThat(pending.get("canSubmit").asBoolean()).isFalse();
        assertThat(valueOf(pending.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);
        assertThat(pending.get("wholePeriodStatus").get("effective").asText()).isEqualTo("TEN_DAY");
        assertThat(item(client.get("op_super", BASE).ok(), HOT_ROLLED_COIL).get("inFlight").get("submittedByMe")
                .asBoolean()).isFalse();
        submit("op_super", HOT_ROLLED_COIL, value("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"), null)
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
        assertThat(valueOf(current.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
        assertThat(valueOf(current.get("effective")))
                .containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
        assertThat(current.get("wholePeriodStatus").get("ownSet").asBoolean()).isTrue();
        assertThat(current.get("wholePeriodStatus").get("own").asText()).isEqualTo("MONTH");
        assertThat(current.get("wholePeriodStatus").get("basis").asText()).isEqualTo("OWN");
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
                .containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);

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
        // 不锈钢的起步值是省、旬、品名、全国、整周期不单独设：把品名一级的最细地区从省放到地级市。
        // （品名以下可组合的地区只能是全国，不再有“从省放到地级市”这种放宽。）
        String code = STAINLESS_STEEL;
        Map<String, Object> looser = value("CITY", "TEN_DAY", "PRODUCT", "NATIONAL", null);
        // 复核通过后即生效：不行；生效时间离现在不到七天：不行；放宽的不能关闭提前公告
        submitRaw("op_auditor", code, plainBody(looser, null)).denied(400, 2531);
        submit("op_auditor", code, looser, now().plusDays(6)).denied(400, 2531);
        submit("op_auditor", code, looser, null).denied(400, 2532);
        Map<String, Object> offAtTime = plainBody(looser, now().plusDays(7));
        offAtTime.put("announceOff", true);
        offAtTime.put("announceOffReason", OFF_REASON);
        submitRaw("op_auditor", code, offAtTime).denied(400, 2532);

        OffsetDateTime effectiveAt = now().plusDays(7);
        JsonNode change = submit("op_auditor", code, looser, effectiveAt).ok();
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

        JsonNode pending = item(client.get("op_auditor", BASE).ok(), code);
        assertThat(pending.get("inFlight").get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(pending.get("inFlight").get("direction").asText()).isEqualTo("LOOSEN");
        assertThat(pending.get("value").get("finestRegion").asText()).isEqualTo("PROVINCE");
        assertThat(pending.get("versionNo").asInt()).isZero();
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).hasSize(AUDIENCE.size())
                .allSatisfy(request -> assertThat(request.variables())
                        .isEqualTo(Map.of("effectiveDate", effectiveAt.toLocalDate().toString())));

        // 没到时间不生效
        CLOCK.advance(Duration.ofDays(6));
        assertThat(activator.activateDue()).isZero();
        assertThat(item(client.get("op_auditor", BASE).ok(), code).get("versionNo").asInt()).isZero();
        // 到时间生效
        CLOCK.advance(Duration.ofDays(1));
        assertThat(activator.activateDue()).isEqualTo(1);
        JsonNode current = item(client.get("op_auditor", BASE).ok(), code);
        assertThat(current.get("value").get("finestRegion").asText()).isEqualTo("CITY");
        assertThat(current.get("value").get("subProductRegion").asText()).isEqualTo("NATIONAL");
        assertThat(current.get("versionNo").asInt()).isEqualTo(1);
        assertThat(current.has("inFlight")).isFalse();
        assertThat(client.get("op_auditor", at(code, effectiveAt.minusSeconds(1))).ok().get("version")
                .get("versionNo").asInt()).isZero();
        assertThat(client.get("op_auditor", at(code, effectiveAt)).ok().get("version").get("versionNo").asInt())
                .isEqualTo(1);
    }

    @Test
    void 收紧的变更_不填默认提前七天公告_到发出日才发_关闭提前公告必须填原因() {
        // 钢管：整周期原来不单独设（实际执行旬），单独设成季，只变粗，是收紧
        Map<String, Object> tighter = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER");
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
        String id = submit("op_auditor", UNCONFIGURED, value("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "MONTH"),
                effectiveAt).ok().get("changeId").asText();
        approve("op_super", id).ok();
        CLOCK.advance(Duration.ofDays(7));
        assertThat(activator.activateDue()).isEqualTo(1);

        assertThat(TABLES.granularityRows()).containsExactly(10, 10);
        JsonNode versions = client.get("op_auditor", BASE + "/" + UNCONFIGURED + "/versions").ok();
        assertThat(versions).hasSize(2);
        assertThat(valueOf(versions.get(0).get("value")))
                .containsExactly("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "MONTH");
        assertThat(valueOf(versions.get(1).get("value")))
                .containsExactly("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", null);
        assertThat(versions.get(1).get("initial").asBoolean()).isTrue();
    }

    // ---------------------------------------------------------------- 取值的合法范围

    @Test
    void 整周期配到日或周的_提交时就拒绝_2821() {
        Reply day = submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "DAY"), null);
        day.denied(400, 2821);
        assertThat(day.body().get("message").asText()).contains("旬、月、季、年");
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "WEEK"), null).denied(400, 2821);
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "HOUR"), null).denied(400, 2821);
        // 四档都收（月、季、年是收紧，可以复核通过后即生效；一个大类同时只能有一条在途，所以各用一个大类）
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"), null).ok();
        submit("op_auditor", "SECTION_STEEL", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "YEAR"), null).ok();
        submit("op_auditor", "MEDIUM_PLATE", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"), null).ok();
        // 旬：和全平台默认值一样，可以单独设（实际执行的没有变，不是放宽）
        JsonNode tenDay = submit("op_auditor", "CONSTRUCTION_STEEL",
                value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY"), null).ok();
        assertThat(tenDay.get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).hasSize(4);
    }

    @Test
    void 层级之间的约束和请求体的格式() {
        // 单独设的整周期不能比品名一级的最细时间粒度更细
        submit("op_auditor", PIPE, value("CITY", "MONTH", "SPEC_BAND", "NATIONAL", "TEN_DAY"), null)
                .denied(400, 2822);
        // 不认识的取值、缺项
        submit("op_auditor", PIPE, value("COUNTY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"), null).denied(400, 2003);
        Map<String, Object> missing = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
        missing.remove("specLevel");
        submit("op_auditor", PIPE, missing, null).denied(400, 2002);
        Map<String, Object> noReason = body(value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"), null);
        noReason.remove("reason");
        client.post("op_auditor", BASE + "/" + PIPE + "/changes", noReason).denied(400, 2002);
        // 和现行的一样：整周期给 null 和不给这一项是一回事，都是不单独设
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null), null).denied(409, 3532);
        Map<String, Object> absent = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);
        absent.remove("wholePeriod");
        submit("op_auditor", PIPE, absent, null).denied(409, 3532);
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).isEmpty();
    }

    @Test
    void 大类不存在3820_停用3821_规格层级超出标准化深度3822() {
        client.get("op_auditor", BASE + "/T_M4_03_NO_SUCH/versions").denied(404, 3820);
        client.get("op_auditor", at("T_M4_03_NO_SUCH", now())).denied(404, 3820);
        submit("op_auditor", "T_M4_03_NO_SUCH", value("PROVINCE", "DAY", "PRODUCT", "NATIONAL", "MONTH"), null)
                .denied(404, 3820);

        submit("op_auditor", DISABLED, value("PROVINCE", "MONTH", "PRODUCT", "NATIONAL", "YEAR"), null)
                .denied(409, 3821);
        assertThat(client.get("op_auditor", BASE + "/" + DISABLED + "/versions").ok()).hasSize(1);

        // 当前的标准化深度是启用的品名里最低的那个。不锈钢现在只到品名：配到材质、规格段都不收
        Reply tooDeep = submit("op_auditor", STAINLESS_STEEL,
                value("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "MONTH"), now().plusDays(7));
        tooDeep.denied(409, 3822);
        assertThat(tooDeep.body().get("message").asText()).contains("品名");
        submit("op_auditor", STAINLESS_STEEL, value("PROVINCE", "TEN_DAY", "SPEC_BAND", "NATIONAL", "MONTH"),
                now().plusDays(7)).denied(409, 3822);
        // 冷轧及涂镀现在到材质：配到规格段不收，在材质以内调整可以
        Reply beyondMaterial = submit("op_auditor", "COLD_ROLLED_COATED",
                value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"), now().plusDays(7));
        beyondMaterial.denied(409, 3822);
        assertThat(beyondMaterial.body().get("message").asText()).contains("材质");
        submit("op_auditor", "COLD_ROLLED_COATED", value("CITY", "DAY", "PRODUCT", "NATIONAL", "MONTH"), null).ok();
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
        assertThat(valueOf(hotRolled.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);
        assertThat(valueOf(hotRolled.get("effective")))
                .containsExactly("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY");
        assertThat(reader.fresh().effective(HOT_ROLLED_COIL).finestRegion().name()).isEqualTo("PROVINCE");

        Reply finer = submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"), null);
        finer.denied(409, 3823);
        assertThat(finer.body().get("message").asText()).contains("地区");
        submit("op_auditor", PIPE, value("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"), null).ok();
    }

    // ---------------------------------------------------------------- T-M4-24 品名以下可组合的地区固定为全国

    @Test
    void 品名以下可组合的地区带省或地级市的_提交时拒绝3980_说明原因_变更没有进库_也没有通知和成功的审计() {
        for (String region : List.of("PROVINCE", "CITY")) {
            Reply reply = submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", region, "MONTH"), null);
            reply.denied(409, 3980);
            assertThat(reply.body().get("message").asText()).as(region).contains("全国").contains("品名以下");
            // 指定生效时间、提前公告也一样：不是公告没做够的问题
            submit("op_super", PIPE, value("CITY", "DAY", "SPEC_BAND", region, null), now().plusDays(30))
                    .denied(409, 3980);
        }
        // 别的写法是格式错误，缺了是必填缺失
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "REGION", "MONTH"), null).denied(400, 2003);
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "SALES_REGION", "MONTH"), null)
                .denied(400, 2003);
        Map<String, Object> missing = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
        missing.remove("subProductRegion");
        submit("op_auditor", PIPE, missing, null).denied(400, 2002);

        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).isEmpty();
        assertThat(notifications.published()).isEmpty();
        assertThat(audit.of(AuditAction.PARAM_CHANGE)).filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS)
                .isEmpty();
        assertThat(item(client.get("op_auditor", BASE).ok(), PIPE).has("inFlight")).isFalse();
    }

    @Test
    void 走参数中心的通用提交入口带省或地级市的_一样拒绝3980() {
        // 不走这一页的接口，直接调参数中心的提交接口，查的是同一处
        for (String region : List.of("PROVINCE", "CITY")) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("paramType", CODE);
            body.put("objectKey", PIPE);
            body.put("value", "{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                    + "\"subProductRegion\":\"" + region + "\",\"wholePeriod\":\"MONTH\"}");
            body.put("reason", "T-M4-24 应用级测试");
            body.put("effectiveMode", "AT_TIME");
            body.put("effectiveAt", now().plusDays(30).toString());
            client.post("op_auditor", PARAM_CHANGES, body).denied(409, 3980);
        }
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).isEmpty();
    }

    @Test
    void 全平台的披露参数怎么调_品名以下实际执行的地区都是全国_省和地级市也提交不了() {
        // 全平台的最细地区粒度本来就是最细的一档（地级市）；再把别的全平台披露参数能放的都算上，这里看结果：
        JsonNode list = client.get("op_auditor", BASE).ok();
        assertThat(list.get("globalFinestRegion").asText()).isEqualTo("CITY");
        for (JsonNode item : list.get("items")) {
            assertThat(item.get("effective").get("subProductRegion").asText())
                    .as(item.get("categoryCode").asText()).isEqualTo("NATIONAL");
        }
        submit("op_super", HOT_ROLLED_COIL, value("CITY", "DAY", "SPEC_BAND", "CITY", null), now().plusDays(30))
                .denied(409, 3980);
        // 参数中心里没有哪一个平台参数管这一项：披露类的参数里找不到带“品名以下”“地区”的
        JsonNode params = client.get("op_super", "/api/biz/params").ok();
        for (JsonNode param : params.get("items")) {
            String name = param.get("name").asText();
            assertThat(name.contains("品名以下") && name.contains("地区")).as(name).isFalse();
            assertThat(param.get("code").asText()).doesNotContainIgnoringCase("subProduct");
        }
    }

    @Test
    void 表里留着2026年12月以前的省或地级市_配置和历史原样读得出来_实际执行的还是全国() {
        TABLES.legacySubProductRegion(PIPE, "PROVINCE");
        TABLES.legacySubProductRegion(HOT_ROLLED_COIL, "CITY");

        JsonNode list = client.get("op_auditor", BASE).ok();
        assertThat(valueOf(item(list, PIPE).get("value")))
                .containsExactly("CITY", "DAY", "SPEC_BAND", "PROVINCE", null);
        assertThat(item(list, PIPE).get("effective").get("subProductRegion").asText()).isEqualTo("NATIONAL");
        assertThat(item(list, HOT_ROLLED_COIL).get("value").get("subProductRegion").asText()).isEqualTo("CITY");
        assertThat(item(list, HOT_ROLLED_COIL).get("effective").get("subProductRegion").asText())
                .isEqualTo("NATIONAL");
        assertThat(reader.fresh().effective(PIPE).subProductRegion()).isEqualTo(DisclosureSubProductRegion.NATIONAL);
        assertThat(reader.fresh().effective(HOT_ROLLED_COIL).subProductRegion())
                .isEqualTo(DisclosureSubProductRegion.NATIONAL);

        JsonNode versions = client.get("op_auditor", BASE + "/" + PIPE + "/versions").ok();
        assertThat(versions.get(0).get("value").get("subProductRegion").asText()).isEqualTo("PROVINCE");
        assertThat(client.get("op_auditor", at(PIPE, now())).ok().get("version").get("value")
                .get("subProductRegion").asText()).isEqualTo("PROVINCE");

        // 照着老的配置原样再提交一遍也不收；改成全国的收，而且是收紧类（不用提前七天）
        submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "PROVINCE", null), null).denied(409, 3980);
        takeEffect(PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        JsonNode after = item(client.get("op_auditor", BASE).ok(), PIPE);
        assertThat(valueOf(after.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);
        assertThat(after.get("versionNo").asInt()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- T-M4-25 整周期：全平台默认值和按品类单独设

    @Test
    void 单独设的整周期比全平台默认值更细的_拒绝3981_说明现在的默认值_一样粗或更粗的收() {
        coarsenDefault("QUARTER");
        JsonNode list = client.get("op_auditor", BASE).ok();
        assertThat(list.get("wholePeriodDefault").get("value").asText()).isEqualTo("QUARTER");
        assertThat(list.get("wholePeriodDefault").get("label").asText()).isEqualTo("季");
        // 没有单独设的大类都跟着按季执行
        for (String code : SEEDED) {
            JsonNode status = item(list, code).get("wholePeriodStatus");
            assertThat(status.get("effective").asText()).as(code).isEqualTo("QUARTER");
            assertThat(status.get("basis").asText()).as(code).isEqualTo("DEFAULT");
            assertThat(item(list, code).get("effective").get("wholePeriod").asText()).as(code)
                    .isEqualTo("QUARTER");
            assertThat(item(list, code).get("versionNo").asInt()).as(code).isZero();
        }
        assertThat(reader.fresh().effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.QUARTER);

        for (String finer : List.of("TEN_DAY", "MONTH")) {
            Reply reply = submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", finer), null);
            reply.denied(409, 3981);
            assertThat(reply.body().get("message").asText()).as(finer).contains("默认值").contains("季");
            // 指定生效时间、提前公告也不收
            submit("op_auditor", PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", finer), now().plusDays(30))
                    .denied(409, 3981);
        }
        assertThat(client.get("op_super", PARAM_CHANGES + "?paramType=" + CODE).ok().get("items")).isEmpty();

        // 和默认值一样粗：收；比默认值更粗：收
        takeEffect(PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"));
        takeEffect("SECTION_STEEL", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "YEAR"));
        JsonNode after = client.get("op_auditor", BASE).ok();
        assertThat(item(after, PIPE).get("wholePeriodStatus").get("basis").asText()).isEqualTo("OWN");
        assertThat(item(after, PIPE).get("wholePeriodStatus").get("effective").asText()).isEqualTo("QUARTER");
        assertThat(item(after, "SECTION_STEEL").get("wholePeriodStatus").get("effective").asText())
                .isEqualTo("YEAR");
        assertThat(item(after, "SECTION_STEEL").get("wholePeriodStatus").get("basis").asText()).isEqualTo("OWN");
    }

    @Test
    void 单独设的整周期调细是放宽_至少提前七天不能关闭公告_调粗和改回不单独设按实际执行的值算() {
        takeEffect(PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"));

        // 季调到月：实际执行的变细，放宽
        Map<String, Object> month = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
        submit("op_auditor", PIPE, month, null).denied(400, 2532);
        submitRaw("op_auditor", PIPE, plainBody(month, null)).denied(400, 2531);
        submit("op_auditor", PIPE, month, now().plusDays(6)).denied(400, 2531);
        // 改回不单独设：实际执行的从季变成默认值旬，也是放宽
        Map<String, Object> follow = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);
        submit("op_auditor", PIPE, follow, null).denied(400, 2532);
        submit("op_auditor", PIPE, follow, now().plusDays(6)).denied(400, 2531);

        OffsetDateTime effectiveAt = now().plusDays(7);
        JsonNode change = submit("op_auditor", PIPE, follow, effectiveAt).ok();
        assertThat(change.get("direction").asText()).isEqualTo("LOOSEN");
        assertThat(change.get("announceDays").asInt()).isEqualTo(7);
        approve("op_super", change.get("changeId").asText()).ok();
        JsonNode pending = item(client.get("op_auditor", BASE).ok(), PIPE);
        assertThat(pending.get("inFlight").get("value").get("wholePeriod").isNull()).isTrue();
        assertThat(pending.get("inFlight").get("valueLabel").asText()).contains("整周期跟全平台默认值");
        assertThat(pending.get("wholePeriodStatus").get("effective").asText()).isEqualTo("QUARTER");
        CLOCK.advance(Duration.ofDays(7));
        assertThat(activator.activateDue()).isEqualTo(1);
        JsonNode current = item(client.get("op_auditor", BASE).ok(), PIPE);
        assertThat(current.get("wholePeriodStatus").get("ownSet").asBoolean()).isFalse();
        assertThat(current.get("wholePeriodStatus").get("effective").asText()).isEqualTo("TEN_DAY");
        assertThat(current.get("wholePeriodStatus").get("basis").asText()).isEqualTo("DEFAULT");
        assertThat(current.get("versionNo").asInt()).isEqualTo(2);

        // 调粗（不单独设 → 年）是收紧：默认提前七天，可以关闭公告并填原因
        Map<String, Object> year = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "YEAR");
        submitRaw("op_auditor", PIPE, plainBody(year, null)).denied(400, 2531);
        Map<String, Object> offNoReason = plainBody(year, null);
        offNoReason.put("announceOff", true);
        submitRaw("op_auditor", PIPE, offNoReason).denied(400, 2533);
        JsonNode tighten = submit("op_auditor", PIPE, year, null).ok();
        assertThat(tighten.get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(tighten.get("announceOff").asBoolean()).isTrue();
    }

    @Test
    void 默认值改粗的变更生效时_单独设得更细的大类随着变粗_仍算单独设_原来的值留在历史版本和审计里() {
        takeEffect(PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        takeEffect("SECTION_STEEL", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "YEAR"));
        int[] rowsBefore = TABLES.granularityRows();
        audit.clear();

        JsonNode change = submitDefault("op_auditor", "QUARTER", null).ok().get("change");
        String defaultChangeId = change.get("changeId").asText();
        // 提交时只算不写：钢管还是单独设月
        assertThat(item(client.get("op_auditor", BASE).ok(), PIPE).get("wholePeriodStatus").get("own").asText())
                .isEqualTo("MONTH");
        assertThat(TABLES.granularityRows()).containsExactly(rowsBefore[0], rowsBefore[1]);
        approve("op_super", defaultChangeId).ok();

        JsonNode list = client.get("op_auditor", BASE).ok();
        // 钢管单独设的月比新默认值季更细：随着变成单独设季（业务方 2026-12-03 确认），多一个版本
        JsonNode pipe = item(list, PIPE);
        assertThat(valueOf(pipe.get("value"))).containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER");
        assertThat(pipe.get("effective").get("wholePeriod").asText()).isEqualTo("QUARTER");
        JsonNode status = pipe.get("wholePeriodStatus");
        assertThat(status.get("ownSet").asBoolean()).isTrue();
        assertThat(status.get("own").asText()).isEqualTo("QUARTER");
        assertThat(status.get("defaultValue").asText()).isEqualTo("QUARTER");
        assertThat(status.get("effective").asText()).isEqualTo("QUARTER");
        assertThat(status.get("effectiveLabel").asText()).isEqualTo("季");
        assertThat(status.get("basis").asText()).isEqualTo("OWN");
        assertThat(status.get("ownFinerThanDefault").asBoolean()).isFalse();
        assertThat(pipe.get("versionNo").asInt()).isEqualTo(2);
        assertThat(reader.fresh().effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(reader.fresh().configured(PIPE).granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.QUARTER);
        // 型钢单独设的年比新默认值更粗：不动
        assertThat(item(list, "SECTION_STEEL").get("wholePeriodStatus").get("effective").asText())
                .isEqualTo("YEAR");
        assertThat(item(list, "SECTION_STEEL").get("wholePeriodStatus").get("basis").asText()).isEqualTo("OWN");
        assertThat(item(list, "SECTION_STEEL").get("versionNo").asInt()).isEqualTo(1);
        // 没有单独设的跟着变成季，表里不动
        assertThat(item(list, HOT_ROLLED_COIL).get("wholePeriodStatus").get("effective").asText())
                .isEqualTo("QUARTER");
        assertThat(item(list, HOT_ROLLED_COIL).get("wholePeriodStatus").get("ownSet").asBoolean()).isFalse();
        assertThat(item(list, HOT_ROLLED_COIL).get("versionNo").asInt()).isZero();
        // 现行表还是九行，版本表只多了钢管的一行
        assertThat(TABLES.granularityRows()).containsExactly(rowsBefore[0], rowsBefore[1] + 1);

        // 历史版本：最新的一版标着是随默认值的变更变粗的，编号是那条变更的；原来的月在上一个版本里
        JsonNode versions = client.get("op_operator", BASE + "/" + PIPE + "/versions").ok();
        assertThat(versions).hasSize(3);
        assertThat(versions.get(0).get("versionNo").asInt()).isEqualTo(2);
        assertThat(valueOf(versions.get(0).get("value")))
                .containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER");
        assertThat(versions.get(0).get("followUp").asBoolean()).isTrue();
        assertThat(versions.get(0).get("changeId").asText()).isEqualTo(defaultChangeId);
        assertThat(versions.get(0).get("changeNo").asText()).isEqualTo(change.get("changeNo").asText());
        assertThat(versions.get(1).get("versionNo").asInt()).isEqualTo(1);
        assertThat(valueOf(versions.get(1).get("value")))
                .containsExactly("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
        assertThat(versions.get(1).has("followUp")).isFalse();
        assertThat(client.get("op_operator", at(PIPE, now())).ok().get("version").get("followUp").asBoolean())
                .isTrue();

        // 审计：提交、复核、生效之外，钢管随着变粗单独一条（对象是钢管，编号是默认值那条变更的，前后的内容都在）
        List<InMemoryAuditLogger.Row> followUps = audit.of(AuditAction.PARAM_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS
                        && DisclosureGranularityChangeType.CODE.equals(row.event().objectType())).toList();
        assertThat(followUps).hasSize(1);
        assertThat(followUps.get(0).event().objectId()).isEqualTo(PIPE);
        assertThat(followUps.get(0).event().refNo()).isEqualTo(change.get("changeNo").asText());
        assertThat(followUps.get(0).event().summary()).contains("随全平台默认值变粗", "由月改成季");
        assertThat(followUps.get(0).event().before().asMap().get("content")).contains("\"wholePeriod\":\"MONTH\"");
        assertThat(followUps.get(0).event().after().asMap().get("content")).contains("\"wholePeriod\":\"QUARTER\"");
        assertThat(followUps.get(0).actor().name()).isNotEqualTo("op_auditor");

        // 这时候钢管别的项要调整：整周期带着月提交不了（比默认值细），带季或者不单独设可以；“变更前”是变粗后的那一版
        submit("op_auditor", PIPE, value("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"), null)
                .denied(409, 3981);
        takeEffect(PIPE, value("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"));
        JsonNode kept = item(client.get("op_auditor", BASE).ok(), PIPE);
        assertThat(kept.get("versionNo").asInt()).isEqualTo(3);
        assertThat(kept.get("wholePeriodStatus").get("own").asText()).isEqualTo("QUARTER");
    }

    @Test
    void 万一表里留着比默认值细的单独设的值_接口和读取入口给的实际执行的值仍然取更粗的_并标出来() {
        coarsenDefault("QUARTER");
        // 正常的流程留不下这样的一行，直接改表摆出来
        TABLES.ownWholePeriodBehindDefault(PIPE, "MONTH");

        JsonNode pipe = item(client.get("op_auditor", BASE).ok(), PIPE);
        assertThat(pipe.get("value").get("wholePeriod").asText()).isEqualTo("MONTH");
        assertThat(pipe.get("effective").get("wholePeriod").asText()).isEqualTo("QUARTER");
        JsonNode status = pipe.get("wholePeriodStatus");
        assertThat(status.get("ownSet").asBoolean()).isTrue();
        assertThat(status.get("own").asText()).isEqualTo("MONTH");
        assertThat(status.get("defaultValue").asText()).isEqualTo("QUARTER");
        assertThat(status.get("effective").asText()).isEqualTo("QUARTER");
        assertThat(status.get("effectiveLabel").asText()).isEqualTo("季");
        assertThat(status.get("basis").asText()).isEqualTo("DEFAULT_OVER_OWN");
        assertThat(status.get("ownFinerThanDefault").asBoolean()).isTrue();
        assertThat(reader.fresh().effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.QUARTER);
    }

    @Test
    void 默认值由旬改月再改回旬_随着变粗的大类不跟着变细_要变细得另提放宽类的变更单() {
        // 钢管单独设旬（默认值是旬，实际执行的不变，收紧类）
        takeEffect(PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY"));
        coarsenDefault("MONTH");
        JsonNode coarsened = item(client.get("op_auditor", BASE).ok(), PIPE).get("wholePeriodStatus");
        assertThat(coarsened.get("ownSet").asBoolean()).isTrue();
        assertThat(coarsened.get("own").asText()).isEqualTo("MONTH");

        // 默认值改回旬：放宽类，至少提前 7 天；清单是空的
        OffsetDateTime effectiveAt = now().plusDays(7);
        JsonNode back = submitDefault("op_auditor", "TEN_DAY", effectiveAt).ok().get("change");
        assertThat(back.get("direction").asText()).isEqualTo("LOOSEN");
        assertThat(back.get("impact").get("items")).isEmpty();
        approve("op_super", back.get("changeId").asText()).ok();
        CLOCK.advance(Duration.ofDays(7));
        assertThat(activator.activateDue()).isEqualTo(1);

        JsonNode list = client.get("op_auditor", BASE).ok();
        assertThat(list.get("wholePeriodDefault").get("value").asText()).isEqualTo("TEN_DAY");
        JsonNode pipe = item(list, PIPE);
        assertThat(pipe.get("wholePeriodStatus").get("ownSet").asBoolean()).isTrue();
        assertThat(pipe.get("wholePeriodStatus").get("own").asText()).isEqualTo("MONTH");
        assertThat(pipe.get("wholePeriodStatus").get("effective").asText()).isEqualTo("MONTH");
        assertThat(pipe.get("wholePeriodStatus").get("basis").asText()).isEqualTo("OWN");
        assertThat(pipe.get("versionNo").asInt()).isEqualTo(2);
        assertThat(reader.fresh().effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        // 没有单独设的跟回旬
        assertThat(reader.fresh().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);

        // 钢管要变细：另提它自己的变更单，放宽类，不能复核通过后即生效，至少提前 7 天
        Map<String, Object> ownTenDay = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY");
        submit("op_auditor", PIPE, ownTenDay, null).denied(400, 2532);
        JsonNode finer = submitRaw("op_auditor", PIPE, plainBody(ownTenDay, now().plusDays(7))).ok();
        assertThat(finer.get("direction").asText()).isEqualTo("LOOSEN");
        assertThat(finer.get("announceDays").asInt()).isEqualTo(7);
    }

    @Test
    void 默认值的变更单带着受影响的大类_待复核待生效变更历史三处都查得到_没有受影响的是空清单() {
        takeEffect(PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        takeEffect("MEDIUM_PLATE", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY"));
        takeEffect("SECTION_STEEL", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "YEAR"));
        String query = PARAM_CHANGES + "?paramType=" + PlatformParams.CHANGE_TYPE + "&objectKey=" + DEFAULT_PARAM
                + "&status=";

        // 改成季，三天后生效：钢管（月）、中厚板（旬）受影响；型钢（年）和没有单独设的不在清单里
        OffsetDateTime effectiveAt = now().plusDays(3);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paramType", PlatformParams.CHANGE_TYPE);
        body.put("objectKey", DEFAULT_PARAM);
        body.put("value", "QUARTER");
        body.put("reason", "T-M4-25 应用级测试");
        body.put("effectiveMode", "AT_TIME");
        body.put("effectiveAt", effectiveAt.toString());
        body.put("announceOff", true);
        body.put("announceOffReason", OFF_REASON);
        JsonNode submitted = client.post("op_auditor", PARAM_CHANGES, body).ok().get("change");
        String id = submitted.get("changeId").asText();
        assertImpact(submitted.get("impact"));

        // 待复核
        assertImpact(only(client.get("op_super", query + "IN_REVIEW").ok().get("items")).get("impact"));
        assertImpact(only(client.get("op_super", PARAM_CHANGES + "?scope=TO_REVIEW&paramType="
                + PlatformParams.CHANGE_TYPE).ok().get("items")).get("impact"));
        assertImpact(client.get("op_super", PARAM_CHANGES + "/" + id).ok().get("change").get("impact"));
        JsonNode inFlight = client.get("op_auditor", BASE).ok().get("wholePeriodDefault").get("inFlight");
        assertThat(inFlight.get("status").asText()).isEqualTo("IN_REVIEW");
        assertImpact(inFlight.get("impact"));

        // 待生效
        assertImpact(approve("op_super", id).ok().get("change").get("impact"));
        assertImpact(only(client.get("op_auditor", query + "PENDING_EFFECTIVE").ok().get("items")).get("impact"));
        assertImpact(client.get("op_auditor", BASE).ok().get("wholePeriodDefault").get("inFlight").get("impact"));
        // 还没生效：大类没有动
        assertThat(item(client.get("op_auditor", BASE).ok(), PIPE).get("wholePeriodStatus").get("own").asText())
                .isEqualTo("MONTH");

        // 变更历史
        CLOCK.advance(Duration.ofDays(3));
        assertThat(activator.activateDue()).isEqualTo(1);
        assertImpact(only(client.get("op_auditor", query + "EFFECTIVE").ok().get("items")).get("impact"));
        assertImpact(client.get("op_auditor", "/api/biz/param-objects/versions?paramType="
                + PlatformParams.CHANGE_TYPE + "&objectKey=" + DEFAULT_PARAM).ok().get(0).get("impact"));
        JsonNode list = client.get("op_auditor", BASE).ok();
        assertThat(item(list, PIPE).get("wholePeriodStatus").get("own").asText()).isEqualTo("QUARTER");
        assertThat(item(list, "MEDIUM_PLATE").get("wholePeriodStatus").get("own").asText()).isEqualTo("QUARTER");
        assertThat(item(list, "SECTION_STEEL").get("wholePeriodStatus").get("own").asText()).isEqualTo("YEAR");

        // 没有受影响的大类：明确给空清单。改成年以前先让型钢以外的都已经是季，改成季以上的“年”会影响它们；这里改回月（放宽）
        JsonNode none = submitDefault("op_auditor", "MONTH", now().plusDays(7)).ok().get("change");
        assertThat(none.has("impact")).isTrue();
        assertThat(none.get("impact").get("items").isArray()).isTrue();
        assertThat(none.get("impact").get("items")).isEmpty();
        // 别的参数、大类自己的变更没有这个字段
        JsonNode category = submit("op_auditor", HOT_ROLLED_COIL,
                value("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", null), null).ok();
        assertThat(client.get("op_super", PARAM_CHANGES + "/" + category.get("changeId").asText()).ok()
                .get("change").has("impact")).isFalse();
    }

    /** 默认值改成季的那张变更单上的清单：钢管月到季、中厚板旬到季，按大类编码的先后。 */
    private static void assertImpact(JsonNode impact) {
        assertThat(impact).as("变更单上应当带着受影响的大类").isNotNull();
        JsonNode items = impact.get("items");
        assertThat(texts(items, "objectKey")).containsExactly("MEDIUM_PLATE", PIPE);
        JsonNode plate = items.get(0);
        assertThat(plate.get("objectName").asText()).isNotBlank().isNotEqualTo("MEDIUM_PLATE");
        assertThat(plate.get("from").asText()).isEqualTo("TEN_DAY");
        assertThat(plate.get("fromLabel").asText()).isEqualTo("旬");
        assertThat(plate.get("to").asText()).isEqualTo("QUARTER");
        assertThat(plate.get("toLabel").asText()).isEqualTo("季");
        JsonNode pipe = items.get(1);
        assertThat(pipe.get("from").asText()).isEqualTo("MONTH");
        assertThat(pipe.get("fromLabel").asText()).isEqualTo("月");
        assertThat(pipe.get("to").asText()).isEqualTo("QUARTER");
    }

    private static JsonNode only(JsonNode items) {
        assertThat(items).hasSize(1);
        return items.get(0);
    }

    @Test
    void 品名一级的最细时间粒度比整周期还粗的大类_按它执行_列表上说明() {
        // 不锈钢把品名一级的最细时间粒度收到月：整周期不单独设，默认值是旬，实际执行的不能比月细
        takeEffect(STAINLESS_STEEL, value("PROVINCE", "MONTH", "PRODUCT", "NATIONAL", null));
        JsonNode stainless = item(client.get("op_auditor", BASE).ok(), STAINLESS_STEEL);
        assertThat(stainless.get("wholePeriodStatus").get("effective").asText()).isEqualTo("MONTH");
        assertThat(stainless.get("wholePeriodStatus").get("basis").asText()).isEqualTo("FINEST_TIME");
        assertThat(stainless.get("wholePeriodStatus").get("ownSet").asBoolean()).isFalse();
        assertThat(stainless.get("effective").get("wholePeriod").asText()).isEqualTo("MONTH");
    }

    @Test
    void 全平台默认值_走参数中心双人复核_调粗是收紧_调细是放宽至少提前七天_在途的变更列表上看得到() {
        // 只读的人提交不了；提交人自己复核不了
        submitDefault("op_operator", "MONTH", null).denied(403, 1102);
        // 不在四档里的值不收
        assertThat(submitDefault("op_auditor", "DAY", null).status()).isEqualTo(400);
        assertThat(submitDefault("op_auditor", "WEEK", null).status()).isEqualTo(400);

        JsonNode change = submitDefault("op_auditor", "MONTH", null).ok().get("change");
        String id = change.get("changeId").asText();
        assertThat(change.get("direction").asText()).isEqualTo("TIGHTEN");
        JsonNode pending = client.get("op_auditor", BASE).ok().get("wholePeriodDefault");
        assertThat(pending.get("value").asText()).isEqualTo("TEN_DAY");
        assertThat(pending.get("inFlight").get("changeId").asText()).isEqualTo(id);
        assertThat(pending.get("inFlight").get("status").asText()).isEqualTo("IN_REVIEW");
        assertThat(pending.get("inFlight").get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(pending.get("inFlight").get("value").asText()).isEqualTo("MONTH");
        assertThat(pending.get("inFlight").get("valueLabel").asText()).isEqualTo("月");
        assertThat(pending.get("inFlight").get("submittedByMe").asBoolean()).isTrue();
        assertThat(client.get("op_super", BASE).ok().get("wholePeriodDefault").get("inFlight")
                .get("submittedByMe").asBoolean()).isFalse();
        approve("op_auditor", id).denied(403, 1530);
        approve("op_super", id).ok();
        JsonNode after = client.get("op_auditor", BASE).ok().get("wholePeriodDefault");
        assertThat(after.get("value").asText()).isEqualTo("MONTH");
        assertThat(after.has("inFlight")).isFalse();

        // 调细（月 → 旬）是放宽：不能复核通过后即生效，不能关闭公告，至少提前七天
        submitDefault("op_auditor", "TEN_DAY", null).denied(400, 2532);
        submitDefault("op_auditor", "TEN_DAY", now().plusDays(6)).denied(400, 2531);
        OffsetDateTime effectiveAt = now().plusDays(7);
        JsonNode loosen = submitDefault("op_auditor", "TEN_DAY", effectiveAt).ok().get("change");
        assertThat(loosen.get("direction").asText()).isEqualTo("LOOSEN");
        approve("op_super", loosen.get("changeId").asText()).ok();
        JsonNode waiting = client.get("op_auditor", BASE).ok().get("wholePeriodDefault");
        assertThat(waiting.get("value").asText()).isEqualTo("MONTH");
        assertThat(waiting.get("inFlight").get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(OffsetDateTime.parse(waiting.get("inFlight").get("effectiveAt").asText()).toInstant())
                .isEqualTo(effectiveAt.toInstant());
        // 没到时间不生效，各大类还按月执行；到时间才变回旬
        CLOCK.advance(Duration.ofDays(6));
        assertThat(activator.activateDue()).isZero();
        assertThat(reader.fresh().effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        CLOCK.advance(Duration.ofDays(1));
        assertThat(activator.activateDue()).isEqualTo(1);
        assertThat(reader.fresh().effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(client.get("op_auditor", BASE).ok().get("wholePeriodDefault").get("value").asText())
                .isEqualTo("TEN_DAY");
    }

    @Test
    void 提交以前的预览_默认值改成另一档以后各大类怎么变_只算不写() {
        takeEffect(PIPE, value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"));
        takeEffect("MEDIUM_PLATE", value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        audit.clear();
        notifications.clear();
        int changesBefore = client.get("op_super", PARAM_CHANGES).ok().get("items").size();

        // 改成年（调粗）：全部大类都变；单独设的季、月比年细，默认值生效时随着变成单独设年
        JsonNode year = client.get("op_operator", IMPACT + "YEAR").ok();
        assertThat(year.get("currentDefault").asText()).isEqualTo("TEN_DAY");
        assertThat(year.get("currentDefaultLabel").asText()).isEqualTo("旬");
        assertThat(year.get("newDefault").asText()).isEqualTo("YEAR");
        assertThat(year.get("newDefaultLabel").asText()).isEqualTo("年");
        assertThat(year.get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(texts(year.get("items"), "categoryCode")).containsAll(SEEDED).contains(DISABLED, UNCONFIGURED)
                .doesNotHaveDuplicates();
        assertThat(year.get("items")).hasSize(SEEDED.size() + EXTRA.size());
        assertThat(year.get("changedCount").asInt()).isEqualTo(SEEDED.size() + EXTRA.size());
        assertThat(year.get("overriddenCount").asInt()).isEqualTo(2);
        JsonNode pipe = impactItem(year, PIPE);
        assertThat(pipe.get("categoryName").asText()).isNotBlank();
        assertThat(pipe.get("ownSet").asBoolean()).isTrue();
        assertThat(pipe.get("own").asText()).isEqualTo("QUARTER");
        assertThat(pipe.get("effectiveBefore").asText()).isEqualTo("QUARTER");
        assertThat(pipe.get("effectiveAfter").asText()).isEqualTo("YEAR");
        assertThat(pipe.get("changed").asBoolean()).isTrue();
        assertThat(pipe.get("overridden").asBoolean()).isTrue();
        assertThat(pipe.get("ownAfter").asText()).isEqualTo("YEAR");
        JsonNode hotRolled = impactItem(year, HOT_ROLLED_COIL);
        assertThat(hotRolled.get("ownSet").asBoolean()).isFalse();
        assertThat(hotRolled.get("own").isNull()).isTrue();
        assertThat(hotRolled.get("effectiveBefore").asText()).isEqualTo("TEN_DAY");
        assertThat(hotRolled.get("effectiveAfter").asText()).isEqualTo("YEAR");
        assertThat(hotRolled.get("changed").asBoolean()).isTrue();
        assertThat(hotRolled.get("overridden").asBoolean()).isFalse();
        assertThat(hotRolled.get("ownAfter").isNull()).isTrue();
        assertThat(impactItem(year, DISABLED).get("categoryEnabled").asBoolean()).isFalse();

        // 改成月：钢管单独设的季比月粗，不变；中厚板单独设的月和新默认值一样，不变也不算被盖过；没有单独设的变成月
        JsonNode month = client.get("op_auditor", IMPACT + "MONTH").ok();
        assertThat(month.get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(impactItem(month, PIPE).get("effectiveAfter").asText()).isEqualTo("QUARTER");
        assertThat(impactItem(month, PIPE).get("changed").asBoolean()).isFalse();
        assertThat(impactItem(month, PIPE).get("overridden").asBoolean()).isFalse();
        assertThat(impactItem(month, PIPE).get("ownAfter").asText()).isEqualTo("QUARTER");
        assertThat(impactItem(month, "MEDIUM_PLATE").get("effectiveAfter").asText()).isEqualTo("MONTH");
        assertThat(impactItem(month, "MEDIUM_PLATE").get("changed").asBoolean()).isFalse();
        assertThat(impactItem(month, "MEDIUM_PLATE").get("overridden").asBoolean()).isFalse();
        assertThat(impactItem(month, HOT_ROLLED_COIL).get("effectiveAfter").asText()).isEqualTo("MONTH");
        assertThat(month.get("overriddenCount").asInt()).isZero();
        assertThat(month.get("changedCount").asInt()).isEqualTo(SEEDED.size() + EXTRA.size() - 2);

        // 和现在的默认值一样：没有方向，谁都不变
        JsonNode same = client.get("op_auditor", IMPACT + "TEN_DAY").ok();
        assertThat(same.get("direction").isNull()).isTrue();
        assertThat(same.get("changedCount").asInt()).isZero();
        assertThat(same.get("overriddenCount").asInt()).isZero();

        // 默认值改粗到季以后再问“改回旬”：是放宽，没有单独设的会变细
        coarsenDefault("QUARTER");
        JsonNode back = client.get("op_auditor", IMPACT + "TEN_DAY").ok();
        assertThat(back.get("currentDefault").asText()).isEqualTo("QUARTER");
        assertThat(back.get("direction").asText()).isEqualTo("LOOSEN");
        assertThat(impactItem(back, HOT_ROLLED_COIL).get("effectiveBefore").asText()).isEqualTo("QUARTER");
        assertThat(impactItem(back, HOT_ROLLED_COIL).get("effectiveAfter").asText()).isEqualTo("TEN_DAY");
        // 中厚板单独设的月已经随默认值变成单独设季：默认值改回旬，它不跟着变细
        assertThat(impactItem(back, "MEDIUM_PLATE").get("own").asText()).isEqualTo("QUARTER");
        assertThat(impactItem(back, "MEDIUM_PLATE").get("effectiveBefore").asText()).isEqualTo("QUARTER");
        assertThat(impactItem(back, "MEDIUM_PLATE").get("effectiveAfter").asText()).isEqualTo("QUARTER");
        assertThat(impactItem(back, "MEDIUM_PLATE").get("changed").asBoolean()).isFalse();
        assertThat(impactItem(back, "MEDIUM_PLATE").get("overridden").asBoolean()).isFalse();
        assertThat(impactItem(back, PIPE).get("changed").asBoolean()).isFalse();

        // 写法不对、没有给
        client.get("op_auditor", IMPACT + "DAY").denied(400, 2821);
        client.get("op_auditor", IMPACT + "WEEK").denied(400, 2821);
        client.get("op_auditor", IMPACT + "month").denied(400, 2821);
        client.get("op_auditor", "/api/biz/disclosure/whole-period/impact").denied(400, 2002);

        // 只算不写：除了上面把默认值改到季的那一条，没有多出变更；查影响说明不发通知
        assertThat(client.get("op_super", PARAM_CHANGES).ok().get("items")).hasSize(changesBefore + 1);
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).isEmpty();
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
