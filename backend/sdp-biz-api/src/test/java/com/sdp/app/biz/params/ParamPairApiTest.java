package com.sdp.app.biz.params;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.params.ParamApiClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamChangeEvent;
import com.sdp.common.params.event.ParamChangeEventType;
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
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * “一起改”（一张变更单把格子阈值 k 和 k_价、最小回补批量一起调大，OQ-206、OQ-282）的页面接口，在真的应用上走真的 HTTP：
 * 真的启动类和 application.yml、替身登录、权限检查、统一的出错响应、业务库（用业务后台自己的账号）。
 * 和 {@link ParamApiTest} 一样，参数中心读写的三张表换成照迁移脚本建的临时表（这里是 it_par_api_ 开头的），
 * 不动整个环境共用的平台参数；审计、通知放在内存里；生效任务关掉，由测试拨时钟以后手动跑一轮。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "sdp.params.activation.enabled=false")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class, ParamPairApiTest.ItConfig.class})
class ParamPairApiTest {

    private static final ParamApiItTables TABLES = ParamApiItTables.par("api");
    private static final ParamApiTest.MutableClock CLOCK = new ParamApiTest.MutableClock();
    private static final List<Long> AUDIENCE = List.of(9300003L, 9300002L, 9300001L);

    private static final String PAIRS = "/api/biz/param-change-pairs";
    private static final String PARAMS = "/api/biz/params";
    private static final String CURRENT = "/api/biz/param-objects/current";
    private static final String VERSIONS = "/api/biz/param-objects/versions";
    private static final String CHANGES = "/api/biz/param-changes";
    private static final String K = "disclosure.k";
    private static final String BATCH = "disclosure.minBackfillBatch";
    private static final String PRICE_K = "price.kPrice";
    /** 测试里关闭提前公告时填的原因。 */
    private static final String OFF_REASON = "测试：按监管要求尽快收紧，不提前公告";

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
        ParamApiTest.EventCollector paramEventCollector() {
            return new ParamApiTest.EventCollector();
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
    private ParamActivator activator;
    @Autowired
    private InMemoryAuditLogger audit;
    @Autowired
    private ParamApiTest.EventCollector collector;
    @Autowired
    private ParamReader paramReader;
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
     * 一张变更单的请求：k 和最小回补批量。
     *
     * <p>一起改都是收紧类，现在默认提前 7 天公告。这里大量用“不提前、复核通过后即生效”来看提交、复核、生效，
     * 所以约定：公告天数没填（null 或 0）的按“关闭提前公告并填了原因”提交；要看默认 7 天、看关闭公告本身的用例
     * 自己把这两项拿掉再填。
     */
    private static Map<String, Object> pairBody(String k, String batch, OffsetDateTime effectiveAt,
            Integer announceDays) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kValue", k);
        body.put("minBackfillBatchValue", batch);
        body.put("reason", "应用级测试提交的一起改");
        body.put("effectiveMode", effectiveAt == null ? "ON_APPROVAL" : "AT_TIME");
        if (effectiveAt != null) {
            body.put("effectiveAt", effectiveAt.toString());
        }
        if (announceDays != null && announceDays != 0) {
            body.put("announceDays", announceDays);
        } else {
            body.put("announceOff", true);
            body.put("announceOffReason", OFF_REASON);
        }
        return body;
    }

    /** 三项一起改：k、k_价、最小回补批量；后两项给 null 是不放进变更单。 */
    private static Map<String, Object> sheetBody(String k, String priceK, String batch) {
        Map<String, Object> body = pairBody(k, batch);
        if (batch == null) {
            body.remove("minBackfillBatchValue");
        }
        if (priceK != null) {
            body.put("kPriceValue", priceK);
        }
        return body;
    }

    private static Map<String, Object> pairBody(String k, String batch) {
        return pairBody(k, batch, null, null);
    }

    /** 一条单项变更，收紧类的：关闭提前公告并填了原因，复核通过后即生效。 */
    private static Map<String, Object> single(String code, String value) {
        Map<String, Object> body = plainSingle(code, value);
        body.put("announceOff", true);
        body.put("announceOffReason", OFF_REASON);
        return body;
    }

    /** 一条单项变更，提前公告的几项都不填（收紧类默认提前 7 天，放宽类至少 7 天）。 */
    private static Map<String, Object> plainSingle(String code, String value) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paramType", PlatformParams.CHANGE_TYPE);
        body.put("objectKey", code);
        body.put("value", value);
        body.put("reason", "应用级测试提交的单项变更");
        body.put("effectiveMode", "ON_APPROVAL");
        return body;
    }

    private Reply submitPair(String account, Map<String, Object> body) {
        return client.post(account, PAIRS, body);
    }

    /** 提交一张变更单，返回两条变更的标识：主的一条（k）在前。 */
    private String[] submittedPair(String account, Map<String, Object> body) {
        JsonNode change = submitPair(account, body).ok().get("change");
        return new String[] {change.get("changeId").asText(),
                change.get("pair").get("partner").get("changeId").asText()};
    }

    private JsonNode change(String id) {
        return client.get("op_super", CHANGES + "/" + id).ok().get("change");
    }

    private String status(String id) {
        return change(id).get("status").asText();
    }

    private static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        Iterator<String> iterator = object.fieldNames();
        iterator.forEachRemaining(names::add);
        return names;
    }

    private JsonNode item(String code) {
        for (JsonNode item : client.get("op_super", PARAMS).ok().get("items")) {
            if (item.get("code").asText().equals(code)) {
                return item;
            }
        }
        throw new AssertionError("列表里没有参数 " + code);
    }

    private static String object(String code) {
        return "?paramType=PLATFORM_PARAM&objectKey=" + code;
    }

    private JsonNode allChanges() {
        return client.get("op_super", CHANGES).ok().get("items");
    }

    /** 被拒绝，并且提示语里有这句话。 */
    private static void denied(Reply reply, int httpStatus, int code, String messagePart) {
        reply.denied(httpStatus, code);
        assertThat(reply.body().get("message").asText()).contains(messagePart);
    }

    // ---------------------------------------------------------------- 谁进得来

    @Test
    void 没有登录1101_上下游的人和没有防反推参数申请权限的人1102_都没有进库() {
        submitPair(null, pairBody("8", "8")).denied(401, 1101);
        for (String account : List.of("up_admin", "dn_admin", "op_operator", "op_finance", "op_conflict")) {
            Reply reply = submitPair(account, pairBody("8", "8"));
            assertThat(reply.status()).as(account).isEqualTo(403);
            assertThat(reply.code()).as(account).isEqualTo(1102);
        }
        assertThat(allChanges()).isEmpty();
        assertThat(audit.of(AuditAction.PARAM_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS)).isEmpty();
    }

    // ---------------------------------------------------------------- 整条链路

    @Test
    void 默认值上一张变更单把两项一起调到8_另一人复核通过即生效_各个接口看到的都对_留痕事件通知都有() {
        JsonNode detail = submitPair("op_auditor", pairBody(" 8 ", "8")).ok();
        assertThat(fieldNames(detail)).containsExactly("change", "beforeValue", "afterValue");
        assertThat(detail.get("beforeValue").asText()).isEqualTo("5");
        assertThat(detail.get("afterValue").asText()).isEqualTo("8");
        JsonNode lead = detail.get("change");
        assertThat(fieldNames(lead)).containsExactly("changeId", "changeNo", "paramType", "paramTypeName",
                "objectKey", "objectName", "status", "direction", "beforeLabel", "afterLabel", "reason",
                "effectiveMode", "announceDays", "reviewRequired", "submitterName", "submittedAt",
                "submittedByMe", "canApprove", "canWithdraw", "canCancel", "pair", "announceOff",
                "announceOffReason", "announced", "canReviewCancel");
        String leadId = lead.get("changeId").asText();
        assertThat(lead.get("objectKey").asText()).isEqualTo(K);
        assertThat(lead.get("changeNo").asText()).matches("CHG-\\d{8}-01");
        assertThat(lead.get("status").asText()).isEqualTo("IN_REVIEW");
        assertThat(lead.get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(lead.get("reviewRequired").asBoolean()).isTrue();
        assertThat(lead.get("submittedByMe").asBoolean()).isTrue();
        assertThat(lead.get("canApprove").asBoolean()).isFalse();
        assertThat(lead.get("canWithdraw").asBoolean()).isTrue();
        JsonNode pair = lead.get("pair");
        assertThat(fieldNames(pair)).containsExactly("pairId", "pairNo", "lead", "partner", "partners");
        assertThat(pair.get("pairId").asText()).isEqualTo(leadId);
        assertThat(pair.get("pairNo").asText()).isEqualTo(lead.get("changeNo").asText());
        assertThat(pair.get("lead").asBoolean()).isTrue();
        assertThat(fieldNames(pair.get("partner"))).containsExactly("changeId", "changeNo", "objectKey",
                "objectName", "status", "beforeLabel", "afterLabel");
        String companionId = pair.get("partner").get("changeId").asText();
        assertThat(pair.get("partner").get("objectKey").asText()).isEqualTo(BATCH);
        // 整张变更单一个申请编号（OQ-282）
        assertThat(pair.get("partner").get("changeNo").asText()).isEqualTo(lead.get("changeNo").asText());
        assertThat(pair.get("partner").get("status").asText()).isEqualTo("IN_REVIEW");
        assertThat(pair.get("partners")).hasSize(1);
        assertThat(pair.get("partners").get(0)).isEqualTo(pair.get("partner"));
        // 响应里不带账号和用户标识
        assertThat(detail.toString()).doesNotContain("op_auditor").doesNotContain("9100035");

        // 另一条：同一张变更单，指回主的一条
        JsonNode companion = client.get("op_super", CHANGES + "/" + companionId).ok();
        assertThat(companion.get("beforeValue").asText()).isEqualTo("5");
        assertThat(companion.get("afterValue").asText()).isEqualTo("8");
        assertThat(companion.get("change").get("objectKey").asText()).isEqualTo(BATCH);
        assertThat(companion.get("change").get("direction").asText()).isEqualTo("TIGHTEN");
        assertThat(companion.get("change").get("reason").asText()).isEqualTo(lead.get("reason").asText());
        assertThat(companion.get("change").get("pair").get("pairId").asText()).isEqualTo(leadId);
        assertThat(companion.get("change").get("pair").get("lead").asBoolean()).isFalse();
        assertThat(companion.get("change").get("pair").get("partner").get("changeId").asText()).isEqualTo(leadId);

        // 还没复核：两个参数的现行值都没变，都带着在途的变更，在途的变更上看得出是同一张变更单
        for (String code : List.of(K, BATCH)) {
            JsonNode pending = item(code);
            assertThat(pending.get("value").asText()).as(code).isEqualTo("5");
            assertThat(fieldNames(pending.get("inFlight"))).containsExactly("changeId", "changeNo", "status",
                    "afterValue", "afterLabel", "submittedByMe", "pair");
            assertThat(pending.get("inFlight").get("afterValue").asText()).isEqualTo("8");
            assertThat(pending.get("inFlight").get("pair").get("pairId").asText()).isEqualTo(leadId);
        }
        // 一张变更单只发一条待复核通知
        assertThat(notifications.published()).extracting(NotificationRequest::event)
                .containsExactly(NotifyEvent.OP_SECURITY_REVIEW_PENDING);
        assertThat(notifications.published().get(0).dedupKey()).isEqualTo("param-review-" + leadId);

        // 提交人自己复核：对哪一条做都是 1530；没有复核权限的运营 1102；两条的状态都没变
        for (String id : List.of(leadId, companionId)) {
            client.post("op_auditor", CHANGES + "/" + id + "/approve", "{}").denied(403, 1530);
            client.post("op_auditor", CHANGES + "/" + id + "/reject", "{\"comment\":\"x\"}").denied(403, 1530);
            client.post("op_operator", CHANGES + "/" + id + "/approve", "{}").denied(403, 1102);
            assertThat(status(id)).isEqualTo("IN_REVIEW");
        }
        assertThat(paramReader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);

        // 待我复核：超级管理员看得到两条，提交人自己没有
        JsonNode toReview = client.get("op_super", CHANGES + "?scope=TO_REVIEW").ok().get("items");
        assertThat(toReview).hasSize(2);
        assertThat(client.get("op_auditor", CHANGES + "?scope=TO_REVIEW").ok().get("items")).isEmpty();

        // 另一个人对随着的那一条复核通过：整张变更单通过，复核通过后即生效，两条在这一刻一起生效
        JsonNode approved = client.post("op_super", CHANGES + "/" + companionId + "/approve",
                "{\"comment\":\"同意\"}").ok().get("change");
        assertThat(approved.get("changeId").asText()).isEqualTo(companionId);
        assertThat(approved.get("status").asText()).isEqualTo("EFFECTIVE");
        assertThat(approved.get("versionNo").asInt()).isEqualTo(1);
        assertThat(approved.get("reviewerName").asText()).isEqualTo("虚构用户36");
        assertThat(approved.get("reviewComment").asText()).isEqualTo("同意");
        assertThat(approved.get("pair").get("partner").get("status").asText()).isEqualTo("EFFECTIVE");
        assertThat(approved.get("pair").get("partner").get("versionNo").asInt()).isEqualTo(1);
        JsonNode leadAfter = change(leadId);
        assertThat(leadAfter.get("status").asText()).isEqualTo("EFFECTIVE");
        assertThat(leadAfter.get("reviewerName").asText()).isEqualTo("虚构用户36");
        assertThat(leadAfter.get("reviewComment").asText()).isEqualTo("同意");
        assertThat(leadAfter.get("activatedAt").asText()).isEqualTo(approved.get("activatedAt").asText());
        client.post("op_super", CHANGES + "/" + leadId + "/approve", "{}").denied(409, 3102);

        // 读参数的一方读到的两项都是新值；列表、现行内容、版本历史都对得上
        ParamSnapshot snapshot = paramReader.fresh();
        assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(8);
        assertThat(client.get("op_super", PARAMS).ok().get("revision").asInt()).isEqualTo(2);
        for (String code : List.of(K, BATCH)) {
            JsonNode effective = item(code);
            assertThat(effective.get("value").asText()).as(code).isEqualTo("8");
            assertThat(effective.get("versionNo").asInt()).isEqualTo(1);
            assertThat(effective.get("usingDefault").asBoolean()).isFalse();
            assertThat(effective.has("inFlight")).isFalse();
            assertThat(client.get("op_operator", CURRENT + object(code)).ok().get("value").asText()).isEqualTo("8");
            JsonNode versions = client.get("op_operator", VERSIONS + object(code)).ok();
            assertThat(versions).hasSize(1);
            assertThat(fieldNames(versions.get(0))).containsExactly("versionNo", "value", "valueLabel", "status",
                    "effectiveFrom", "changeId", "changeNo", "pair");
            assertThat(versions.get(0).get("versionNo").asInt()).isEqualTo(1);
            assertThat(versions.get(0).get("value").asText()).isEqualTo("8");
            assertThat(versions.get(0).get("status").asText()).isEqualTo("EFFECTIVE");
            // 两个参数的版本历史里看得出来自同一张变更单
            assertThat(versions.get(0).get("pair").get("pairId").asText()).isEqualTo(leadId);
            assertThat(versions.get(0).get("pair").get("pairNo").asText()).isEqualTo(lead.get("changeNo").asText());
        }
        assertThat(client.get("op_operator", VERSIONS + object(K)).ok().get(0).get("effectiveFrom").asText())
                .isEqualTo(client.get("op_operator", VERSIONS + object(BATCH)).ok().get(0).get("effectiveFrom")
                        .asText());

        // 生效以后撤销不了、撤回不了
        client.post("op_auditor", CHANGES + "/" + leadId + "/cancel", "{\"reason\":\"想撤销\"}").denied(409, 3102);
        client.post("op_auditor", CHANGES + "/" + companionId + "/withdraw", "{}").denied(409, 3102);

        // 事件：每一条变更各发一条；关闭了提前公告的没有“公告已排定”
        assertThat(collector.events).extracting(ParamChangeEvent::type).containsExactlyInAnyOrder(
                ParamChangeEventType.SUBMITTED, ParamChangeEventType.SUBMITTED,
                ParamChangeEventType.APPROVED, ParamChangeEventType.APPROVED,
                ParamChangeEventType.ACTIVATED, ParamChangeEventType.ACTIVATED);
        // 留痕：提交、复核通过、生效，每一步两条变更各一条成功的；提交人自己复核的四次尝试每次两条失败的
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.PARAM_CHANGE);
        assertThat(rows.stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS)).hasSize(6);
        assertThat(rows.stream().filter(row -> row.outcome() == AuditOutcome.FAILURE)
                .map(InMemoryAuditLogger.Row::errorCode)).hasSize(8).containsOnly(1530);
        // 待复核通知还是只有那一条
        assertThat(notifications.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING)).hasSize(1);
        // 关闭了提前公告：生效以后通知全部下游企业，整张变更单一次
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        List<NotificationRequest> changed = notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_CHANGED);
        assertThat(changed).extracting(NotificationRequest::enterpriseId).containsExactlyElementsOf(AUDIENCE);
        assertThat(changed).allSatisfy(request ->
                assertThat(request.dedupKey()).isEqualTo("param-effective-" + leadId));
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.published()).hasSize(1 + AUDIENCE.size());

        // 生效以后：k 单独再调大仍然受“最小回补批量不能小于 k”约束；再一起改可以
        client.post("op_super", CHANGES, single(K, "9")).denied(409, 3533);
    }

    @Test
    void 指定生效时间_复核通过后两条都是待生效_公告到发出日发一次_到时间两条一起生效() {
        OffsetDateTime effectiveAt = now().plusDays(8);
        // 提前公告的几项都不填：默认提前 7 天
        Map<String, Object> body = pairBody("6", "10", effectiveAt, null);
        body.remove("announceOff");
        body.remove("announceOffReason");
        String[] ids = submittedPair("op_auditor", body);
        assertThat(change(ids[0]).get("announceDays").asInt()).isEqualTo(7);
        assertThat(change(ids[1]).get("announceDays").asInt()).isEqualTo(7);
        JsonNode approved = client.post("op_super", CHANGES + "/" + ids[0] + "/approve", "{}").ok().get("change");
        assertThat(approved.get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(approved.get("canCancel").asBoolean()).isTrue();
        assertThat(OffsetDateTime.parse(approved.get("effectiveAt").asText()).toInstant())
                .isEqualTo(effectiveAt.toInstant());
        assertThat(approved.get("pair").get("partner").get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(status(ids[1])).isEqualTo("PENDING_EFFECTIVE");

        // 公告不在复核的请求里发，发出日（生效时间减 7 天）以前也不发；到了发出日定时任务的一轮发一次
        // （整张变更单一次），发给全部下游企业
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).isEmpty();
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE)).isEmpty();
        CLOCK.advance(Duration.ofDays(1));
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        List<NotificationRequest> announced = notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE);
        assertThat(announced).extracting(NotificationRequest::enterpriseId).containsExactlyElementsOf(AUDIENCE);
        assertThat(announced).allSatisfy(request -> {
            assertThat(request.dedupKey()).isEqualTo("param-announce-" + ids[0]);
            assertThat(request.variables())
                    .isEqualTo(Map.of("effectiveDate", effectiveAt.toLocalDate().toString()));
        });
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.published()).hasSize(1 + AUDIENCE.size());

        // 没到时间：不生效，现行值不变，在途的是待生效
        assertThat(activator.activateDue()).isZero();
        for (String code : List.of(K, BATCH)) {
            assertThat(item(code).get("value").asText()).isEqualTo("5");
            assertThat(item(code).get("inFlight").get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        }

        // 到时间：生效任务的一轮里两条一起生效
        CLOCK.advance(Duration.ofDays(7));
        assertThat(activator.activateDue()).isEqualTo(2);
        assertThat(item(K).get("value").asText()).isEqualTo("6");
        assertThat(item(BATCH).get("value").asText()).isEqualTo("10");
        assertThat(status(ids[0])).isEqualTo("EFFECTIVE");
        assertThat(status(ids[1])).isEqualTo("EFFECTIVE");
        assertThat(change(ids[0]).get("activatedAt").asText()).isEqualTo(change(ids[1]).get("activatedAt").asText());
        ParamSnapshot snapshot = paramReader.fresh();
        assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
        assertThat(activator.activateDue()).isZero();
    }

    // ---------------------------------------------------------------- 规则

    @Test
    void 只用于收紧_k没有调大3535_最小回补批量没有变3532_调小3535_都没有进库() {
        denied(submitPair("op_super", pairBody("5", "8")), 409, 3535, "格子阈值");
        // 现行的 k 是 5、最小回补批量是 10：k 调小、最小回补批量调小都不行
        LocalDateTime since = now().toLocalDateTime().minusDays(30);
        platformEffective.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, BATCH, 1, "10", since, 0L), since);
        denied(submitPair("op_super", pairBody("4", "12")), 409, 3535, "格子阈值");
        denied(submitPair("op_super", pairBody("6", "10")), 409, 3532, "最小回补批量");
        denied(submitPair("op_super", pairBody("6", "9")), 409, 3535, "最小回补批量");
        denied(submitPair("op_super", pairBody("6", "6")), 409, 3535, "最小回补批量");
        assertThat(allChanges()).isEmpty();
        // 调小仍走各自的单项变更和原来的规则：放宽要指定生效时间、提前公告
        client.post("op_super", CHANGES, plainSingle(BATCH, "9")).denied(400, 2531);
        client.post("op_super", CHANGES, single(BATCH, "9")).denied(400, 2532);
        client.post("op_super", CHANGES, submitAt(BATCH, "9", now().plusDays(8))).ok();
    }

    @Test
    void 生效后的一组取值仍要满足已有的约束_最小回补批量不小于新的k_k不高于k价和最小数据池企业数() {
        // 需求附录 C 的例子：k 5→8、批量 5→6 不能提交
        Reply batchBelowK = submitPair("op_super", pairBody("8", "6"));
        batchBelowK.denied(409, 3533);
        assertThat(batchBelowK.body().get("message").asText()).isEqualTo("最小回补批量不能小于 k");
        // k_价现行是 8、没有放进变更单：k 改成 9 被拒绝，哪怕最小回补批量也改成 9
        Reply abovePriceK = submitPair("op_super", pairBody("9", "9"));
        abovePriceK.denied(409, 3533);
        assertThat(abovePriceK.body().get("message").asText()).isEqualTo("价格的最小有价企业数 k_价不能低于 k");
        // 别的参数在途的值也要满足：k_价有一条调到 6 的在途变更（放宽，要指定时间、提前公告）时，k 改成 7 不行
        String priceK = client.post("op_super", CHANGES, submitAt("price.kPrice", "6", now().plusDays(8))).ok()
                .get("change").get("changeId").asText();
        submitPair("op_super", pairBody("7", "7")).denied(409, 3533);
        client.post("op_super", CHANGES + "/" + priceK + "/withdraw", "{}").ok();
        // 最小数据池企业数现行是 20、k_价调到 30 以后：k 改成 21 仍被 N_min 挡住
        LocalDateTime since = now().toLocalDateTime().minusDays(30);
        platformEffective.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "price.kPrice", 1, "30", since, 0L),
                since);
        submitPair("op_super", pairBody("21", "21")).denied(409, 3533);
        assertThat(allChanges()).hasSize(1);
        // 满足全部约束的可以提交
        assertThat(submittedPair("op_super", pairBody("20", "20"))).hasSize(2);
    }

    @Test
    void 提交时的各种拒绝_必填_取值范围_生效时间_错误码和HTTP状态() {
        // 最小回补批量拿掉以后 k_价也没有放：除了 k 至少要放一项
        for (String field : List.of("kValue", "minBackfillBatchValue", "reason", "effectiveMode")) {
            Map<String, Object> body = pairBody("8", "8");
            body.remove(field);
            Reply reply = submitPair("op_super", body);
            assertThat(reply.status()).as(field).isEqualTo(400);
            assertThat(reply.code()).as(field).isEqualTo(2002);
        }
        client.post("op_super", PAIRS, "not json").denied(400, 2004);
        submitPair("op_super", pairBody("abc", "8")).denied(400, 2530);
        submitPair("op_super", pairBody("8", "51")).denied(400, 2530);
        submitPair("op_super", pairBody("51", "51")).denied(400, 2530);
        submitPair("op_super", pairBody("8", "8", now().minusMinutes(1), null)).denied(400, 2531);
        Map<String, Object> noTime = pairBody("8", "8");
        noTime.put("effectiveMode", "AT_TIME");
        submitPair("op_super", noTime).denied(400, 2531);
        submitPair("op_super", pairBody("8", "8", now().plusDays(1), 3)).denied(400, 2531);
        submitPair("op_super", pairBody("8", "51", null, null)).denied(400, 2530);
        submitPair("op_super", sheetBody("8", "51", "8")).denied(400, 2530);
        // 提前公告：不填默认 7 天，复核通过后即生效、生效时间不够 7 天的都不收；关闭必须填原因；天数 1 到 60
        Map<String, Object> defaults = pairBody("8", "8");
        defaults.remove("announceOff");
        defaults.remove("announceOffReason");
        submitPair("op_super", defaults).denied(400, 2531);
        Map<String, Object> tooSoon = pairBody("8", "8", now().plusDays(3), null);
        tooSoon.remove("announceOff");
        tooSoon.remove("announceOffReason");
        submitPair("op_super", tooSoon).denied(400, 2531);
        Map<String, Object> offWithoutReason = pairBody("8", "8");
        offWithoutReason.remove("announceOffReason");
        submitPair("op_super", offWithoutReason).denied(400, 2533);
        Map<String, Object> zeroDays = pairBody("8", "8", now().plusDays(10), null);
        zeroDays.remove("announceOff");
        zeroDays.remove("announceOffReason");
        zeroDays.put("announceDays", 0);
        submitPair("op_super", zeroDays).denied(400, 2003);
        submitPair("op_super", pairBody("8", "8", now().plusDays(70), 61)).denied(400, 2003);
        assertThat(allChanges()).isEmpty();
    }

    @Test
    void 在途互斥_变更单在途时两项都不能再提交别的变更_任一项有在途的单项变更时不能提交一起改() {
        String[] ids = submittedPair("op_auditor", pairBody("8", "8"));
        submitPair("op_super", pairBody("7", "7")).denied(409, 3531);
        client.post("op_super", CHANGES, submitAt(K, "4", now().plusDays(8))).denied(409, 3531);
        client.post("op_super", CHANGES, single(BATCH, "9")).denied(409, 3531);
        assertThat(allChanges()).hasSize(2);
        client.post("op_auditor", CHANGES + "/" + ids[0] + "/withdraw", "{}").ok();

        // 反过来：最小回补批量有一条在途的单项变更
        String batchOnly = client.post("op_auditor", CHANGES, single(BATCH, "9")).ok().get("change")
                .get("changeId").asText();
        denied(submitPair("op_super", pairBody("8", "10")), 409, 3531, "已有一条待复核的变更");
        client.post("op_super", CHANGES + "/" + batchOnly + "/approve", "{}").ok();
        // k 有一条在途的单项变更（待生效的也算）
        String kOnly = client.post("op_auditor", CHANGES, tightenAt(K, "6", now().plusDays(3))).ok().get("change")
                .get("changeId").asText();
        submitPair("op_super", pairBody("8", "10")).denied(409, 3531);
        client.post("op_super", CHANGES + "/" + kOnly + "/approve", "{}").ok();
        submitPair("op_super", pairBody("8", "10")).denied(409, 3531);
        // 申请了撤销、还没有另一人复核：仍是在途
        client.post("op_super", CHANGES + "/" + kOnly + "/cancel", "{\"reason\":\"改成一起改\"}").ok();
        assertThat(status(kOnly)).isEqualTo("CANCEL_REVIEW");
        denied(submitPair("op_super", pairBody("8", "10")), 409, 3531, "撤销");
        client.post("op_auditor", CHANGES + "/" + kOnly + "/cancel/approve", "{}").ok();
        assertThat(status(kOnly)).isEqualTo("WITHDRAWN");
        // 都处理完了，可以提交
        assertThat(submittedPair("op_super", pairBody("8", "10"))).hasSize(2);
    }

    /** 指定时间生效的单项变更，提前公告的几项都不填。 */
    private static Map<String, Object> submitAt(String code, String value, OffsetDateTime effectiveAt) {
        Map<String, Object> body = plainSingle(code, value);
        body.put("effectiveMode", "AT_TIME");
        body.put("effectiveAt", effectiveAt.toString());
        return body;
    }

    /** 指定时间生效的收紧类单项变更，关闭提前公告并填了原因。 */
    private static Map<String, Object> tightenAt(String code, String value, OffsetDateTime effectiveAt) {
        Map<String, Object> body = single(code, value);
        body.put("effectiveMode", "AT_TIME");
        body.put("effectiveAt", effectiveAt.toString());
        return body;
    }

    @Test
    void 驳回_撤回_生效前撤销及其复核_对哪一条做都是两条一起_规则和单项变更一样() {
        // 驳回：要填意见；两条一起驳回
        String[] rejected = submittedPair("op_auditor", pairBody("8", "8"));
        client.post("op_super", CHANGES + "/" + rejected[1] + "/reject", "{}").denied(400, 2002);
        JsonNode change = client.post("op_super", CHANGES + "/" + rejected[1] + "/reject",
                "{\"comment\":\"依据不足\"}").ok().get("change");
        assertThat(change.get("status").asText()).isEqualTo("REJECTED");
        assertThat(change.get("pair").get("partner").get("status").asText()).isEqualTo("REJECTED");
        assertThat(change(rejected[0]).get("reviewComment").asText()).isEqualTo("依据不足");

        // 撤回：只有提交人能做；两条一起撤回
        String[] withdrawn = submittedPair("op_auditor", pairBody("7", "7"));
        client.post("op_super", CHANGES + "/" + withdrawn[0] + "/withdraw", "{}").denied(403, 1102);
        assertThat(status(withdrawn[1])).isEqualTo("IN_REVIEW");
        JsonNode after = client.post("op_auditor", CHANGES + "/" + withdrawn[1] + "/withdraw", "{}").ok()
                .get("change");
        assertThat(after.get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(after.get("withdrawnByName").asText()).isEqualTo("虚构用户35");
        assertThat(status(withdrawn[0])).isEqualTo("WITHDRAWN");

        // 生效前撤销：要填原因；没有权限的不行；两条一起撤销
        String[] cancelled = submittedPair("op_auditor", pairBody("6", "6", now().plusDays(3), null));
        client.post("op_super", CHANGES + "/" + cancelled[0] + "/cancel", "{\"reason\":\"x\"}").denied(409, 3102);
        client.post("op_super", CHANGES + "/" + cancelled[1] + "/approve", "{}").ok();
        client.post("op_super", CHANGES + "/" + cancelled[0] + "/cancel", "{}").denied(400, 2002);
        client.post("op_operator", CHANGES + "/" + cancelled[0] + "/cancel", "{\"reason\":\"x\"}").denied(403, 1102);
        JsonNode requested = client.post("op_super", CHANGES + "/" + cancelled[0] + "/cancel",
                "{\"reason\":\"暂缓\"}").ok().get("change");
        // 申请撤销：两条一起进入撤销待复核，还没有撤销
        assertThat(requested.get("status").asText()).isEqualTo("CANCEL_REVIEW");
        assertThat(requested.get("cancelStatus").asText()).isEqualTo("APPLIED");
        assertThat(requested.get("pair").get("partner").get("status").asText()).isEqualTo("CANCEL_REVIEW");
        assertThat(change(cancelled[1]).get("cancelReason").asText()).isEqualTo("暂缓");
        // 申请撤销的人自己复核：对哪一条做都是 1530；没有复核权限的运营 1102；驳回撤销要填意见
        for (String id : cancelled) {
            client.post("op_super", CHANGES + "/" + id + "/cancel/approve", "{}").denied(403, 1530);
            client.post("op_super", CHANGES + "/" + id + "/cancel/reject", "{\"comment\":\"x\"}").denied(403, 1530);
            client.post("op_operator", CHANGES + "/" + id + "/cancel/approve", "{}").denied(403, 1102);
            client.post("op_auditor", CHANGES + "/" + id + "/cancel/reject", "{}").denied(400, 2002);
            assertThat(status(id)).isEqualTo("CANCEL_REVIEW");
        }
        // 一张变更单只发一条撤销申请待复核的通知
        assertThat(notifications.published().stream()
                .filter(request -> request.dedupKey().startsWith("param-cancel-review-"))).hasSize(1);
        // 另一人对随着的那一条驳回撤销：两条一起回到待生效
        JsonNode back = client.post("op_auditor", CHANGES + "/" + cancelled[1] + "/cancel/reject",
                "{\"comment\":\"按原计划\"}").ok().get("change");
        assertThat(back.get("status").asText()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(back.get("cancelStatus").asText()).isEqualTo("REJECTED");
        assertThat(status(cancelled[0])).isEqualTo("PENDING_EFFECTIVE");
        assertThat(change(cancelled[0]).get("cancelReviewComment").asText()).isEqualTo("按原计划");
        // 再申请一次，另一人对主的一条复核通过：两条一起撤销
        client.post("op_auditor", CHANGES + "/" + cancelled[1] + "/cancel", "{\"reason\":\"确定暂缓\"}").ok();
        JsonNode done = client.post("op_super", CHANGES + "/" + cancelled[0] + "/cancel/approve", "{}")
                .ok().get("change");
        assertThat(done.get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(done.get("withdrawReason").asText()).isEqualTo("确定暂缓");
        assertThat(done.get("cancelStatus").asText()).isEqualTo("APPROVED");
        assertThat(change(cancelled[1]).get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(change(cancelled[1]).get("withdrawReason").asText()).isEqualTo("确定暂缓");
        // 关闭了提前公告、没有发过公告：撤销以后没有给下游的通知
        assertThat(noticeDispatcher.dispatchPending()).isZero();
        assertThat(notifications.published()).extracting(NotificationRequest::event)
                .containsOnly(NotifyEvent.OP_SECURITY_REVIEW_PENDING);

        // 三张变更单都结束了：两个参数的现行值没有变，到时间也不会生效
        CLOCK.advance(Duration.ofDays(4));
        assertThat(activator.activateDue()).isZero();
        for (String code : List.of(K, BATCH)) {
            assertThat(item(code).get("value").asText()).isEqualTo("5");
            assertThat(item(code).has("inFlight")).isFalse();
            assertThat(client.get("op_super", VERSIONS + object(code)).ok()).isEmpty();
        }
        assertThat(allChanges()).hasSize(6);
    }

    // ---------------------------------------------------------------- 三项一起改

    @Test
    void 三项一起改_一个申请编号_对哪一条复核都是三条一起_同时生效_各个接口看到的都对() {
        JsonNode lead = submitPair("op_auditor", sheetBody("9", "12", "10")).ok().get("change");
        String leadId = lead.get("changeId").asText();
        assertThat(lead.get("objectKey").asText()).isEqualTo(K);
        JsonNode pair = lead.get("pair");
        assertThat(pair.get("lead").asBoolean()).isTrue();
        // 别的两条：k_价在前，最小回补批量在后；partner 是其中第一条
        JsonNode partners = pair.get("partners");
        assertThat(partners).hasSize(2);
        assertThat(partners.get(0).get("objectKey").asText()).isEqualTo(PRICE_K);
        assertThat(partners.get(1).get("objectKey").asText()).isEqualTo(BATCH);
        assertThat(pair.get("partner")).isEqualTo(partners.get(0));
        String priceId = partners.get(0).get("changeId").asText();
        String batchId = partners.get(1).get("changeId").asText();
        // 三条一个申请编号
        String no = lead.get("changeNo").asText();
        assertThat(no).matches("CHG-\\d{8}-01");
        assertThat(pair.get("pairNo").asText()).isEqualTo(no);
        assertThat(partners.get(0).get("changeNo").asText()).isEqualTo(no);
        assertThat(partners.get(1).get("changeNo").asText()).isEqualTo(no);
        assertThat(allChanges()).hasSize(3);

        // 从随行的一条看：别的两条是主的一条在前
        JsonNode fromBatch = change(batchId).get("pair");
        assertThat(fromBatch.get("lead").asBoolean()).isFalse();
        assertThat(fromBatch.get("pairId").asText()).isEqualTo(leadId);
        assertThat(fromBatch.get("partners").get(0).get("changeId").asText()).isEqualTo(leadId);
        assertThat(fromBatch.get("partners").get(1).get("changeId").asText()).isEqualTo(priceId);
        assertThat(fromBatch.get("partner").get("changeId").asText()).isEqualTo(leadId);

        // 三个参数都带着在途的变更，一张变更单只发一条待复核通知
        for (String code : List.of(K, PRICE_K, BATCH)) {
            assertThat(item(code).get("inFlight").get("pair").get("pairId").asText()).as(code).isEqualTo(leadId);
        }
        assertThat(notifications.published()).extracting(NotificationRequest::dedupKey)
                .containsExactly("param-review-" + leadId);
        // 下一张单子（另外的参数）的申请编号接着往下排：一张变更单只占一个序号
        assertThat(client.post("op_auditor", CHANGES, single("disclosure.nMin", "21")).ok().get("change")
                .get("changeNo").asText()).matches("CHG-\\d{8}-02");

        // 提交人对哪一条复核都是 1530；另一人对 k_价的那一条复核通过：三条一起通过、一起生效
        for (String id : List.of(leadId, priceId, batchId)) {
            client.post("op_auditor", CHANGES + "/" + id + "/approve", "{}").denied(403, 1530);
        }
        JsonNode approved = client.post("op_super", CHANGES + "/" + priceId + "/approve", "{}").ok().get("change");
        assertThat(approved.get("status").asText()).isEqualTo("EFFECTIVE");
        for (String id : List.of(leadId, priceId, batchId)) {
            assertThat(status(id)).isEqualTo("EFFECTIVE");
            assertThat(change(id).get("activatedAt").asText()).isEqualTo(approved.get("activatedAt").asText());
        }
        ParamSnapshot snapshot = paramReader.fresh();
        assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(9);
        assertThat(snapshot.intValue(PlatformParams.PRICE_K)).isEqualTo(12);
        assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
        for (String code : List.of(K, PRICE_K, BATCH)) {
            JsonNode versions = client.get("op_operator", VERSIONS + object(code)).ok();
            assertThat(versions).as(code).hasSize(1);
            assertThat(versions.get(0).get("pair").get("pairNo").asText()).isEqualTo(no);
        }
        // 生效时通知（关闭了提前公告）整张变更单一次
        assertThat(noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(notifications.of(NotifyEvent.DN_DISCLOSURE_PARAM_CHANGED)).hasSize(AUDIENCE.size());
        assertThat(noticeDispatcher.dispatchPending()).isZero();
    }

    @Test
    void 一起改可以只放k和k价_放进变更单的各项互相用新值比_没放的那一项按现行值比() {
        // 默认值上（最小回补批量是 5）只放 k 和 k_价：k 调大就超过了最小回补批量
        Reply withoutBatch = submitPair("op_super", sheetBody("6", "9", null));
        withoutBatch.denied(409, 3533);
        assertThat(withoutBatch.body().get("message").asText()).contains("最小回补批量不能小于 k");
        // 三项都放：k 9、k_价 8（没有变）报 3532；k_价调小报 3535；k_价 10、k 11 报 3533
        denied(submitPair("op_super", sheetBody("9", "8", "9")), 409, 3532, "k_价");
        denied(submitPair("op_super", sheetBody("9", "7", "9")), 409, 3535, "k_价");
        submitPair("op_super", sheetBody("11", "10", "11")).denied(409, 3533);
        assertThat(allChanges()).isEmpty();

        // 最小回补批量有余地以后，只放 k 和 k_价可以提交：两条
        LocalDateTime since = now().toLocalDateTime().minusDays(30);
        platformEffective.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, BATCH, 1, "10", since, 0L), since);
        JsonNode lead = submitPair("op_auditor", sheetBody("9", "9", null)).ok().get("change");
        assertThat(lead.get("pair").get("partners")).hasSize(1);
        assertThat(lead.get("pair").get("partner").get("objectKey").asText()).isEqualTo(PRICE_K);
        assertThat(allChanges()).hasSize(2);
        assertThat(item(BATCH).has("inFlight")).isFalse();
    }

    // ---------------------------------------------------------------- 已有的接口没有变

    @Test
    void 已有的单项提交没有变_默认值上单独把k调大仍被3533拒绝_单项变更不带pair() {
        // 拦不拦、错误码都没变；提示后面多了一句可以用一起改
        String hint = "。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大";
        Reply raiseK = client.post("op_super", CHANGES, single(K, "6"));
        raiseK.denied(409, 3533);
        assertThat(raiseK.body().get("message").asText()).isEqualTo("最小回补批量不能小于 k" + hint);
        // 被 k_价拦住的也带这一句（k_价现在也能放进变更单）：k_价现行是 8
        Reply abovePriceK = client.post("op_super", CHANGES, single(K, "9"));
        abovePriceK.denied(409, 3533);
        assertThat(abovePriceK.body().get("message").asText())
                .isEqualTo("价格的最小有价企业数 k_价不能低于 k" + hint);
        // 别的约束（最小数据池企业数）拦住的提示照原样
        Reply aboveNMin = client.post("op_super", CHANGES, single(K, "21"));
        aboveNMin.denied(409, 3533);
        assertThat(aboveNMin.body().get("message").asText()).doesNotContain("一起改");
        assertThat(allChanges()).isEmpty();
        JsonNode change = client.post("op_super", CHANGES, single(BATCH, "6")).ok().get("change");
        assertThat(change.has("pair")).isFalse();
        assertThat(item(BATCH).get("inFlight").has("pair")).isFalse();
    }
}
