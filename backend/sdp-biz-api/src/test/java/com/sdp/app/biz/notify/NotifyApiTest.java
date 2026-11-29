package com.sdp.app.biz.notify;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.notify.NotifyHttpClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyTables;
import com.sdp.notify.dispatch.NotifyDispatcher;
import com.sdp.notify.dispatch.NotifyScheduler;
import com.sdp.notify.dispatch.NotifySender;
import com.sdp.notify.publish.OutboxNotificationPublisher;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 通知组件的页面接口，在真的应用上走：真的启动类和 application.yml、替身登录、真的 TiDB、应用自己的账号。
 * 通知的七张表换成一套 it_notify_ 开头的临时表（测试环境是共用的）；通知端口用本地替身。
 *
 * <p>用的是种子账号：虚构甲钢（9200001）的 up_admin、up_analyst，虚构乙五金（9200002）的 up2_admin，
 * 虚构庚钢贸（9200011）的 dn_admin，两种身份都有的虚构辛实业（9200021）的 dual_admin，平台的 op_operator、op_super 等。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "sdp.ports.notification.provider=stub")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, NotifyApiTest.TempTables.class})
class NotifyApiTest {

    private static final String EVENTS = "/api/biz/admin/notify/events";
    private static final String INBOX = "/api/biz/notify/inbox";
    private static final String UNREAD = "/api/biz/notify/inbox/unread-count";
    private static final String READ = "/api/biz/notify/inbox/read";
    private static final String READ_ALL = "/api/biz/notify/inbox/read-all";

    private static final long UP_STEEL = 9_200_001L;
    private static final long UP_NO_STEEL = 9_200_002L;
    private static final long DUAL = 9_200_021L;

    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static NotifyTables created;

    @TestConfiguration(proxyBeanMethods = false)
    static class TempTables {

        @Bean
        NotifyTables notifyTempTables() {
            created = NotifyItTables.create("api");
            return created;
        }
    }

    @AfterAll
    static void dropTables() {
        if (created != null) {
            NotifyItTables.drop(created);
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private NotifyTables tables;
    @Autowired
    private NotificationPublisher publisher;
    @Autowired
    private NotifyDispatcher dispatcher;
    @Autowired
    private NotifySender sender;
    @Autowired
    private ObjectProvider<NotifyScheduler> scheduler;
    @Autowired
    @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE)
    private TransactionTemplate tx;
    @Autowired
    private InMemoryAuditLogger audit;

    private NotifyHttpClient client;
    private JdbcTemplate admin;

    @BeforeEach
    void setUp() {
        client = new NotifyHttpClient(port);
        admin = NotifyItTables.admin();
        // 每个用例从空的表开始：种子账号是固定的那几个，上一个用例发给他们的消息不带到下一个用例
        for (String table : List.of(tables.inbox(), tables.event(), tables.delivery(), tables.attempt())) {
            admin.update("DELETE FROM " + table + " WHERE enterprise_id >= 0");
        }
        admin.update("DELETE FROM " + tables.outbox() + " WHERE outbox_id > 0");
        admin.update("DELETE FROM " + tables.sendQueue() + " WHERE delivery_id > 0");
        admin.update("DELETE FROM " + tables.template() + " WHERE version > 0");
        audit.clear();
    }

    // ---------------------------------------------------------------- 辅助

    private static String key(String name) {
        return name + "-" + SEQUENCE.incrementAndGet();
    }

    private void publishAndDispatch(NotificationRequest... requests) {
        tx.executeWithoutResult(status -> publisher.publishAll(List.of(requests)));
        dispatcher.runOnce();
    }

    private static NotificationRequest reviewResult(long enterpriseId, String result) {
        return NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).enterprise(enterpriseId)
                .dedupKey(key("qual")).variable("result", result).build();
    }

    private static NotificationRequest admissionResult(long enterpriseId) {
        return NotificationRequest.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT).enterprise(enterpriseId)
                .dedupKey(key("admission")).variable("item", "准入").variable("result", "通过").build();
    }

    private static void assertDenied(Reply reply, int httpStatus, int code) {
        assertThat(reply.status()).isEqualTo(httpStatus);
        assertThat(reply.code()).isEqualTo(code);
        assertThat(reply.body().get("data").isNull()).isTrue();
        assertThat(reply.body().get("requestId").asText()).matches("req-[0-9a-f]{16}");
    }

    private static JsonNode ok(Reply reply) {
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(200);
        assertThat(reply.code()).isZero();
        return reply.data();
    }

    private static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        Iterator<String> iterator = object.fieldNames();
        iterator.forEachRemaining(names::add);
        return names;
    }

    private List<JsonNode> inboxOf(String cookie) {
        List<JsonNode> items = new ArrayList<>();
        ok(client.get(INBOX, cookie)).get("items").forEach(items::add);
        return items;
    }

    private int unreadOf(String cookie) {
        return ok(client.get(UNREAD, cookie)).get("count").asInt();
    }

    private JsonNode eventSetting(String cookie, NotifyEvent event) {
        for (JsonNode setting : ok(client.get(EVENTS, cookie)).get("events")) {
            if (setting.get("eventCode").asText().equals(event.code())) {
                return setting;
            }
        }
        throw new AssertionError("列表里没有 " + event);
    }

    private static JsonNode channel(JsonNode eventSetting, String channel) {
        for (JsonNode setting : eventSetting.get("channels")) {
            if (setting.get("channel").asText().equals(channel)) {
                return setting;
            }
        }
        throw new AssertionError("没有通道 " + channel);
    }

    private static String templatePath(NotifyEvent event, String channel) {
        return EVENTS + "/" + event.code() + "/channels/" + channel;
    }

    private static String inboxBody(String title, String body, int expectedVersion) {
        return "{\"enabled\":true,\"title\":\"" + title + "\",\"body\":\"" + body + "\",\"expectedVersion\":"
                + expectedVersion + "}";
    }

    private void switchPortal(String cookie, String portal) {
        ok(client.post("/api/biz/session/switch-portal", cookie, "{\"portal\":\"" + portal + "\"}"));
    }

    // ---------------------------------------------------------------- 接线

    @Test
    void 业务后台打开了投递_发布走发件箱_表是这一套临时表_测试里不起定时线程() {
        assertThat(publisher).isInstanceOf(OutboxNotificationPublisher.class);
        assertThat(tables.inbox()).isEqualTo("it_notify_api_inbox");
        assertThat(scheduler.getIfAvailable()).as("src/test/resources/config/application.properties 关掉了定时线程").isNull();
    }

    // ---------------------------------------------------------------- 模板配置：谁能用

    @Test
    void 模板配置_没有登录_三个接口都是1101() {
        assertDenied(client.get(EVENTS, null), 401, 1101);
        assertDenied(client.put(templatePath(NotifyEvent.OP_PENDING_REVIEW, "INBOX"), null,
                inboxBody("标题", "正文", 0)), 401, 1101);
        assertDenied(client.post(templatePath(NotifyEvent.OP_PENDING_REVIEW, "INBOX") + "/reset", null,
                "{\"expectedVersion\":0}"), 401, 1101);
    }

    @Test
    void 模板配置_只有运营和超级管理员能看能改_别的平台角色和企业端的人都是1102_什么都没有改() {
        String path = templatePath(NotifyEvent.OP_PENDING_REVIEW, "INBOX");
        for (String account : List.of("op_master", "op_quality", "op_finance", "op_auditor", "op_conflict",
                "up_admin", "dn_admin", "dual_admin", "no_identity")) {
            String cookie = client.login(account);
            assertDenied(client.get(EVENTS, cookie), 403, 1102);
            assertDenied(client.put(path, cookie, inboxBody("被改了", "不该生效", 0)), 403, 1102);
            assertDenied(client.post(path + "/reset", cookie, "{\"expectedVersion\":0}"), 403, 1102);
        }

        for (String account : List.of("op_operator", "op_super")) {
            JsonNode inbox = channel(eventSetting(client.login(account), NotifyEvent.OP_PENDING_REVIEW), "INBOX");
            assertThat(inbox.get("version").asInt()).isZero();
            assertThat(inbox.get("customized").asBoolean()).isFalse();
            assertThat(inbox.get("title").asText()).isEqualTo(NotifyEvent.OP_PENDING_REVIEW.defaultTitle());
        }
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.template(), Integer.class)).isZero();
        assertThat(audit.of(AuditAction.NOTIFY_TEMPLATE_CHANGE)).as("被拒绝的修改没有留下“改了模板”的审计").isEmpty();
    }

    @Test
    void 模板配置_来自别的站点的修改请求_被拒绝() {
        String cookie = client.login("op_operator");
        String path = templatePath(NotifyEvent.OP_PENDING_REVIEW, "INBOX");
        Map<String, String> crossSite = Map.of("Sec-Fetch-Site", "cross-site", "Origin", "https://evil.example");

        assertDenied(client.put(path, cookie, inboxBody("被改了", "不该生效", 0), crossSite), 403, 1301);
        assertDenied(client.post(path + "/reset", cookie, "{\"expectedVersion\":0}", crossSite), 403, 1301);
        assertDenied(client.post(READ_ALL, cookie, "", crossSite), 403, 1301);

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.template(), Integer.class)).isZero();
    }

    // ---------------------------------------------------------------- 模板配置：看和改

    @Test
    void 事件列表_PRD里的每个事件都在_字段和契约一致() {
        JsonNode events = ok(client.get(EVENTS, client.login("op_super"))).get("events");

        assertThat(events).hasSize(NotifyEvent.values().length);
        JsonNode first = events.get(0);
        assertThat(fieldNames(first)).containsExactly("eventCode", "portal", "name", "trigger", "recipients",
                "level", "linkPage", "variables", "channels");
        assertThat(first.get("eventCode").asText()).isEqualTo("UP_QUALIFICATION_REVIEW_RESULT");
        assertThat(first.get("portal").asText()).isEqualTo("upstream");
        assertThat(first.get("name").asText()).isEqualTo("资格审核结果");
        assertThat(first.get("recipients").asText()).isEqualTo("企业管理员");
        assertThat(first.get("level").asText()).isEqualTo("INFO");
        assertThat(first.get("linkPage").asText()).isEqualTo("PG-U10");
        JsonNode variable = first.get("variables").get(0);
        assertThat(fieldNames(variable)).containsExactly("name", "label", "type", "allowed");
        assertThat(variable.get("type").asText()).isEqualTo("WORD");
        assertThat(variable.get("allowed")).hasSize(3);

        assertThat(first.get("channels")).hasSize(4);
        JsonNode inbox = channel(first, "INBOX");
        assertThat(fieldNames(inbox)).containsExactly("channel", "channelName", "enabled", "switchable", "title",
                "body", "customized", "version");
        assertThat(inbox.get("enabled").asBoolean()).isTrue();
        assertThat(inbox.get("switchable").asBoolean()).as("站内信不能关").isFalse();
        assertThat(inbox.get("body").asText()).contains("{result}");
        JsonNode sms = channel(first, "SMS");
        assertThat(fieldNames(sms)).as("外部通道没有标题和正文；没填模板编码时不返回")
                .containsExactly("channel", "channelName", "enabled", "switchable", "customized", "version");
        assertThat(sms.get("enabled").asBoolean()).as("外部通道默认不发").isFalse();
        assertThat(sms.get("switchable").asBoolean()).isTrue();

        JsonNode invite = eventSetting(client.login("op_operator"), NotifyEvent.DN_INVITE_SMS);
        assertThat(invite.get("portal").asText()).isEqualTo("downstream");
        assertThat(invite.get("channels")).as("发给未注册联系人的只有短信").hasSize(1);
        assertThat(channel(invite, "SMS").get("enabled").asBoolean()).isTrue();
        assertThat(channel(invite, "SMS").get("channelTemplateCode").asText()).isEqualTo("SDP_INVITE");
        JsonNode platformEvent = eventSetting(client.login("op_operator"), NotifyEvent.OP_PENDING_REVIEW);
        assertThat(platformEvent.get("portal").asText()).isEqualTo("admin");
        assertThat(platformEvent.get("trigger").asText()).isEmpty();
    }

    @Test
    void 保存站内信模板_版本号加一_进审计_之后发的通知按新模板() {
        String cookie = client.login("op_operator");
        String path = templatePath(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT, "INBOX");

        JsonNode saved = ok(client.put(path, cookie, inboxBody("资格审核有结果了", "结果：{result}，请查看。", 0)));

        assertThat(saved.get("version").asInt()).isEqualTo(1);
        assertThat(saved.get("customized").asBoolean()).isTrue();
        assertThat(saved.get("title").asText()).isEqualTo("资格审核有结果了");
        assertThat(saved.get("updatedAt").asText()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}.*\\+08:00");
        assertThat(channel(eventSetting(cookie, NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT), "INBOX").get("version")
                .asInt()).isEqualTo(1);

        List<Row> rows = audit.of(AuditAction.NOTIFY_TEMPLATE_CHANGE);
        assertThat(rows).extracting(Row::outcome).containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).actor().name()).isEqualTo("op_operator");
        assertThat(rows.get(0).actor().roles()).containsExactly("OP_OPERATOR");
        assertThat(rows.get(0).event().objectType()).isEqualTo("NOTIFY_TEMPLATE");
        assertThat(rows.get(0).event().objectId()).isEqualTo("UP_QUALIFICATION_REVIEW_RESULT/INBOX");
        assertThat(rows.get(0).text()).contains("资格审核有结果了").contains("结果：{result}，请查看。");

        publishAndDispatch(reviewResult(UP_STEEL, "驳回"));
        JsonNode message = inboxOf(client.login("up_admin")).get(0);
        assertThat(message.get("title").asText()).isEqualTo("资格审核有结果了");
        assertThat(message.get("body").asText()).isEqualTo("结果：驳回，请查看。");
    }

    @Test
    void 保存模板_带的版本号不是最新的_报3505_没有改() {
        String cookie = client.login("op_super");
        String path = templatePath(NotifyEvent.OP_PENDING_REVIEW, "INBOX");
        ok(client.put(path, cookie, inboxBody("第一次", "有新的{item}待审核。", 0)));

        assertDenied(client.put(path, cookie, inboxBody("第二次", "有新的{item}待审核。", 0)), 409, 3505);
        assertDenied(client.put(path, cookie, inboxBody("第二次", "有新的{item}待审核。", 7)), 409, 3505);
        assertDenied(client.post(path + "/reset", cookie, "{\"expectedVersion\":0}"), 409, 3505);

        JsonNode now = channel(eventSetting(cookie, NotifyEvent.OP_PENDING_REVIEW), "INBOX");
        assertThat(now.get("title").asText()).isEqualTo("第一次");
        assertThat(now.get("version").asInt()).isEqualTo(1);
        assertThat(ok(client.put(path, cookie, inboxBody("第二次", "有新的{item}待审核。", 1))).get("version").asInt())
                .isEqualTo(2);
    }

    @Test
    void 保存模板_内容不合规_各有各的错误码_都没有保存() {
        String cookie = client.login("op_operator");
        String inbox = templatePath(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT, "INBOX");
        String sms = templatePath(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT, "SMS");

        assertDenied(client.put(inbox, cookie, inboxBody("结果", "原因：{reason}", 0)), 422, 3503);
        assertDenied(client.put(inbox, cookie, inboxBody("结果", "本月销量 5000 吨", 0)), 422, 3504);
        assertDenied(client.put(inbox, cookie, inboxBody("结果", "货款 3850.50", 0)), 422, 3504);
        assertDenied(client.put(inbox, cookie, inboxBody("", "结果：{result}", 0)), 422, 3504);
        assertDenied(client.put(inbox, cookie, inboxBody("标".repeat(121), "结果：{result}", 0)), 422, 3504);
        assertDenied(client.put(inbox, cookie,
                "{\"enabled\":false,\"title\":\"结果\",\"body\":\"结果：{result}\",\"expectedVersion\":0}"), 409, 3502);
        assertDenied(client.put(sms, cookie, "{\"enabled\":true,\"expectedVersion\":0}"), 422, 3504);
        assertDenied(client.put(sms, cookie,
                "{\"enabled\":true,\"channelTemplateCode\":\"有 空格\",\"expectedVersion\":0}"), 422, 3504);
        assertDenied(client.put(sms, cookie,
                "{\"enabled\":true,\"title\":\"短信不收标题\",\"channelTemplateCode\":\"SDP_X\",\"expectedVersion\":0}"),
                409, 3502);
        assertDenied(client.put(templatePath(NotifyEvent.DN_INVITE_SMS, "INBOX"), cookie,
                inboxBody("邀请", "邀请码 {inviteCode}", 0)), 409, 3502);
        assertDenied(client.put(EVENTS + "/NO_SUCH_EVENT/channels/INBOX", cookie, inboxBody("标题", "正文", 0)), 404,
                3501);
        assertDenied(client.put(EVENTS + "/UP_QUALIFICATION_REVIEW_RESULT/channels/FAX", cookie,
                inboxBody("标题", "正文", 0)), 404, 3501);

        assertDenied(client.put(inbox, cookie, "{\"title\":\"结果\",\"body\":\"结果：{result}\",\"expectedVersion\":0}"),
                400, 2002);
        assertDenied(client.put(inbox, cookie, "{\"enabled\":true,\"title\":\"结果\",\"body\":\"结果：{result}\"}"), 400,
                2002);
        assertDenied(client.put(inbox, cookie, inboxBody("结果", "结果：{result}", -1)), 400, 2003);
        assertDenied(client.put(inbox, cookie, "not json"), 400, 2004);
        assertDenied(client.post(inbox + "/reset", cookie, "{}"), 400, 2002);

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.template(), Integer.class)).isZero();
    }

    @Test
    void 恢复默认_回到默认内容_版本号回到0_进审计() {
        String cookie = client.login("op_operator");
        String path = templatePath(NotifyEvent.OP_PENDING_REVIEW, "INBOX");
        ok(client.put(path, cookie, inboxBody("改过的标题", "有新的{item}待审核。", 0)));
        audit.clear();

        JsonNode reset = ok(client.post(path + "/reset", cookie, "{\"expectedVersion\":1}"));

        assertThat(reset.get("version").asInt()).isZero();
        assertThat(reset.get("customized").asBoolean()).isFalse();
        assertThat(reset.get("title").asText()).isEqualTo(NotifyEvent.OP_PENDING_REVIEW.defaultTitle());
        assertThat(reset.has("updatedAt")).isFalse();
        assertThat(audit.of(AuditAction.NOTIFY_TEMPLATE_CHANGE)).extracting(Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(audit.text()).contains("改过的标题").contains("恢复默认");

        // 本来就没改过的，再恢复一次什么都不做，也不留痕
        audit.clear();
        assertThat(ok(client.post(path + "/reset", cookie, "{\"expectedVersion\":0}")).get("version").asInt())
                .isZero();
        assertThat(audit.of(AuditAction.NOTIFY_TEMPLATE_CHANGE)).isEmpty();
    }

    @Test
    void 后台打开短信_发布的通知除了站内信还经通知端口发短信_发送记录是已送达() {
        String cookie = client.login("op_operator");
        JsonNode saved = ok(client.put(templatePath(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT, "SMS"), cookie,
                "{\"enabled\":true,\"channelTemplateCode\":\"SDP_QUAL_RESULT\",\"expectedVersion\":0}"));
        assertThat(saved.get("enabled").asBoolean()).isTrue();
        assertThat(saved.get("channelTemplateCode").asText()).isEqualTo("SDP_QUAL_RESULT");
        assertThat(saved.has("title")).isFalse();

        publishAndDispatch(reviewResult(UP_STEEL, "通过"));
        assertThat(sender.runOnce()).isEqualTo(1);

        List<Map<String, Object>> deliveries = admin.queryForList("SELECT channel, status, user_id, attempts, "
                + "failure_code FROM " + tables.delivery() + " WHERE enterprise_id = ? ORDER BY channel", UP_STEEL);
        assertThat(deliveries).hasSize(2);
        assertThat(deliveries.get(0)).containsEntry("channel", "INBOX").containsEntry("status", "DELIVERED");
        assertThat(deliveries.get(1)).containsEntry("channel", "SMS").containsEntry("status", "DELIVERED")
                .containsEntry("user_id", 9_100_001L).containsEntry("attempts", 1).containsEntry("failure_code", "");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.attempt() + " WHERE enterprise_id = ?",
                Integer.class, UP_STEEL)).isEqualTo(1);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.sendQueue(), Integer.class)).isZero();
        assertThat(inboxOf(client.login("up_admin"))).hasSize(1);
    }

    // ---------------------------------------------------------------- 站内信：只看得到自己的

    @Test
    void 站内信_没有登录_四个接口都是1101_没有任何身份的账号是1102() {
        assertDenied(client.get(INBOX, null), 401, 1101);
        assertDenied(client.get(UNREAD, null), 401, 1101);
        assertDenied(client.post(READ, null, "{\"messageIds\":[\"20261129-1\"]}"), 401, 1101);
        assertDenied(client.post(READ_ALL, null, ""), 401, 1101);

        String nobody = client.login("no_identity");
        assertDenied(client.get(INBOX, nobody), 403, 1102);
        assertDenied(client.get(UNREAD, nobody), 403, 1102);
        assertDenied(client.post(READ_ALL, nobody, ""), 403, 1102);
    }

    @Test
    void 业务事务里发布的通知_投递以后只有该收的人看得到_字段和契约一致() {
        publishAndDispatch(reviewResult(UP_STEEL, "通过"));

        String upAdmin = client.login("up_admin");
        JsonNode page = ok(client.get(INBOX, upAdmin));
        assertThat(fieldNames(page)).as("没有下一页时不返回游标").containsExactly("items");
        assertThat(page.get("items")).hasSize(1);
        JsonNode message = page.get("items").get(0);
        assertThat(fieldNames(message)).containsExactly("messageId", "eventCode", "level", "title", "body",
                "linkPage", "read", "createdAt");
        assertThat(message.get("messageId").asText()).matches("[0-9]{8}-[0-9]+");
        assertThat(message.get("eventCode").asText()).isEqualTo("UP_QUALIFICATION_REVIEW_RESULT");
        assertThat(message.get("level").asText()).isEqualTo("INFO");
        assertThat(message.get("title").asText()).isEqualTo("厂家资格审核结果：通过");
        assertThat(message.get("body").asText()).contains("审核结果：通过");
        assertThat(message.get("linkPage").asText()).isEqualTo("PG-U10");
        assertThat(message.get("read").asBoolean()).isFalse();
        assertThat(message.get("createdAt").asText()).endsWith("+08:00");
        JsonNode unread = ok(client.get(UNREAD, upAdmin));
        assertThat(fieldNames(unread)).containsExactly("count", "more");
        assertThat(unread.get("count").asInt()).isEqualTo(1);
        assertThat(unread.get("more").asBoolean()).isFalse();

        // 同一家企业但不是接收角色的、别的企业同样角色的、下游的、平台的：都没有
        for (String other : List.of("up_analyst", "up_finance", "up2_admin", "dn_admin", "op_super",
                "op_operator")) {
            String cookie = client.login(other);
            assertThat(inboxOf(cookie)).as(other).isEmpty();
            assertThat(unreadOf(cookie)).as(other).isZero();
        }
    }

    @Test
    void 回滚了的业务事务_通知发不出去() {
        tx.executeWithoutResult(status -> {
            publisher.publish(reviewResult(UP_STEEL, "通过"));
            status.setRollbackOnly();
        });
        dispatcher.runOnce();

        assertThat(inboxOf(client.login("up_admin"))).isEmpty();
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.outbox(), Integer.class)).isZero();
    }

    @Test
    void 请求里带上别人的企业和用户_不起作用_看到的还是自己的() {
        publishAndDispatch(reviewResult(UP_STEEL, "通过"), reviewResult(UP_NO_STEEL, "驳回"));
        String up2Admin = client.login("up2_admin");

        JsonNode items = ok(client.get(INBOX + "?enterpriseId=" + UP_STEEL + "&userId=9100001&portal=upstream"
                + "&side=UPSTREAM&enterprise_id=" + UP_STEEL, up2Admin)).get("items");

        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("title").asText()).isEqualTo("厂家资格审核结果：驳回");
        assertThat(ok(client.get(UNREAD + "?enterpriseId=" + UP_STEEL + "&userId=9100001", up2Admin)).get("count")
                .asInt()).isEqualTo(1);
    }

    @Test
    void 标已读_只能标自己的_别人拿到消息标识也标不了() {
        publishAndDispatch(reviewResult(UP_STEEL, "通过"));
        String upAdmin = client.login("up_admin");
        String messageId = inboxOf(upAdmin).get(0).get("messageId").asText();
        String body = "{\"messageIds\":[\"" + messageId + "\"]}";

        for (String other : List.of("up_analyst", "up2_admin", "dn_admin", "op_super")) {
            String cookie = client.login(other);
            assertThat(ok(client.post(READ, cookie, body)).get("updated").asInt()).as(other).isZero();
            assertThat(ok(client.post(READ_ALL, cookie, "")).get("updated").asInt()).as(other).isZero();
            // 请求体里多带企业和用户也没有用
            assertThat(ok(client.post(READ, cookie, "{\"messageIds\":[\"" + messageId + "\"],\"enterpriseId\":\""
                    + UP_STEEL + "\",\"userId\":\"9100001\"}")).get("updated").asInt()).as(other).isZero();
        }
        assertThat(unreadOf(upAdmin)).as("别人标过以后，自己的还是未读").isEqualTo(1);

        assertThat(ok(client.post(READ, upAdmin, body)).get("updated").asInt()).isEqualTo(1);
        assertThat(ok(client.post(READ, upAdmin, body)).get("updated").asInt()).as("已经读过的不再算").isZero();
        assertThat(unreadOf(upAdmin)).isZero();
        JsonNode message = inboxOf(upAdmin).get(0);
        assertThat(message.get("read").asBoolean()).isTrue();
        assertThat(message.get("readAt").asText()).endsWith("+08:00");
    }

    @Test
    void 两种身份都有的账号_在哪一端就只看得到哪一端的_全部标已读也只标这一端的() {
        String dual = client.login("dual_admin");
        switchPortal(dual, "downstream");
        publishAndDispatch(reviewResult(DUAL, "通过"), admissionResult(DUAL));

        List<JsonNode> downstream = inboxOf(dual);
        assertThat(downstream).hasSize(1);
        assertThat(downstream.get(0).get("eventCode").asText()).isEqualTo("DN_ADMISSION_REVIEW_RESULT");
        String downstreamId = downstream.get(0).get("messageId").asText();

        switchPortal(dual, "upstream");
        List<JsonNode> upstream = inboxOf(dual);
        assertThat(upstream).hasSize(1);
        assertThat(upstream.get(0).get("eventCode").asText()).isEqualTo("UP_QUALIFICATION_REVIEW_RESULT");
        // 在上游这一端，拿着下游那条消息的标识也标不了
        assertThat(ok(client.post(READ, dual, "{\"messageIds\":[\"" + downstreamId + "\"]}")).get("updated").asInt())
                .isZero();
        assertThat(ok(client.post(READ_ALL, dual, "")).get("updated").asInt()).isEqualTo(1);
        assertThat(unreadOf(dual)).isZero();

        switchPortal(dual, "downstream");
        assertThat(unreadOf(dual)).as("下游那一条还是未读").isEqualTo(1);
        // 同一家企业只有下游身份的另一个人，角色不是企业管理员，收不到
        assertThat(inboxOf(client.login("dual_dn_data"))).isEmpty();
    }

    @Test
    void 给平台人员的通知_按平台角色发_同时带着互斥角色的人收不到() {
        publishAndDispatch(NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW).dedupKey(key("pending"))
                .variable("item", "资格初审").build());

        List<JsonNode> operator = inboxOf(client.login("op_operator"));
        assertThat(operator).hasSize(1);
        assertThat(operator.get(0).get("title").asText()).isEqualTo("有新的资格初审待审核");
        assertThat(operator.get(0).get("linkPage").asText()).isEqualTo("PG-O01");
        for (String other : List.of("op_super", "op_master", "op_auditor", "op_conflict", "up_admin", "dn_admin")) {
            assertThat(inboxOf(client.login(other))).as(other).isEmpty();
        }
    }

    // ---------------------------------------------------------------- 站内信：翻页和参数

    @Test
    void 翻页_新的在前_游标取下一页_只看未读() {
        publishAndDispatch(reviewResult(UP_STEEL, "通过"));
        publishAndDispatch(reviewResult(UP_STEEL, "驳回"));
        publishAndDispatch(reviewResult(UP_STEEL, "要求补充"));
        String upAdmin = client.login("up_admin");

        JsonNode first = ok(client.get(INBOX + "?limit=2", upAdmin));
        assertThat(first.get("items")).hasSize(2);
        assertThat(first.get("items").get(0).get("title").asText()).endsWith("要求补充");
        assertThat(first.get("items").get(1).get("title").asText()).endsWith("驳回");
        String cursor = first.get("nextCursor").asText();
        JsonNode second = ok(client.get(INBOX + "?limit=2&cursor=" + cursor, upAdmin));
        assertThat(second.get("items")).hasSize(1);
        assertThat(second.get("items").get(0).get("title").asText()).endsWith("通过");
        assertThat(second.has("nextCursor")).isFalse();

        String middle = first.get("items").get(1).get("messageId").asText();
        ok(client.post(READ, upAdmin, "{\"messageIds\":[\"" + middle + "\"]}"));
        JsonNode unreadOnly = ok(client.get(INBOX + "?unreadOnly=true", upAdmin)).get("items");
        assertThat(unreadOnly).hasSize(2);
        assertThat(unreadOnly.get(0).get("title").asText()).endsWith("要求补充");
        assertThat(unreadOnly.get(1).get("title").asText()).endsWith("通过");
        assertThat(ok(client.get(INBOX + "?unreadOnly=false", upAdmin)).get("items")).hasSize(3);
    }

    @Test
    void 参数的写法不对_报2003_不当成没有参数() {
        String upAdmin = client.login("up_admin");

        for (String query : List.of("?limit=0", "?limit=101", "?limit=-1", "?limit=abc", "?limit=1.5",
                "?cursor=not-a-cursor", "?cursor=%7B%7D", "?unreadOnly=maybe")) {
            assertDenied(client.get(INBOX + query, upAdmin), 400, 2003);
        }
        assertThat(ok(client.get(INBOX + "?limit=100", upAdmin)).get("items")).isEmpty();
        assertThat(ok(client.get(INBOX + "?limit=1", upAdmin)).get("items")).isEmpty();
    }

    @Test
    void 标已读的请求体不对_报错_消息标识的写法不对也报错() {
        String upAdmin = client.login("up_admin");
        StringBuilder tooMany = new StringBuilder("{\"messageIds\":[");
        for (int i = 1; i <= 101; i++) {
            tooMany.append(i == 1 ? "" : ",").append("\"20261129-").append(i).append('"');
        }
        tooMany.append("]}");

        assertDenied(client.post(READ, upAdmin, "{}"), 400, 2002);
        assertDenied(client.post(READ, upAdmin, "{\"messageIds\":[]}"), 400, 2003);
        assertDenied(client.post(READ, upAdmin, tooMany.toString()), 400, 2003);
        assertDenied(client.post(READ, upAdmin, "{\"messageIds\":[\"7300000000000001\"]}"), 400, 2003);
        assertDenied(client.post(READ, upAdmin, "{\"messageIds\":[\"20261129-1 OR 1=1\"]}"), 400, 2003);
        assertDenied(client.post(READ, upAdmin, "{\"messageIds\":[null]}"), 400, 2003);
        assertDenied(client.post(READ, upAdmin, "{\"messageIds\":\"20261129-1\"}"), 400, 2003);
        assertDenied(client.post(READ, upAdmin, "not json"), 400, 2004);
        // 写法对、但不存在的消息：不报错，只是没有标到
        assertThat(ok(client.post(READ, upAdmin, "{\"messageIds\":[\"20261129-1\",\"19990101-5\"]}")).get("updated")
                .asInt()).isZero();
    }
}
