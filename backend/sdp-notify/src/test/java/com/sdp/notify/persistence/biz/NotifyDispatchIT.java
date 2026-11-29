package com.sdp.notify.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyProperties;
import com.sdp.notify.NotifyTables;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.dispatch.NotifyDispatcher;
import com.sdp.notify.dispatch.RecipientResolver;
import com.sdp.notify.persistence.biz.NotifyItDb.FakeDirectory;
import com.sdp.notify.persistence.biz.NotifyItDb.TestClock;
import com.sdp.notify.publish.OutboxNotificationPublisher;
import com.sdp.ports.PortErrorCode;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 发布和投递，在真的 TiDB 上：业务事务提交了通知不丢、回滚了不发；同一件事不发两遍；多个实例不重复投递；
 * 接收人按“企业加角色”“平台角色”找；出错了退避重试，试多了留下来等人看。
 *
 * <p>表是照迁移脚本建的临时表（it_notify_disp_ 开头），读写用业务后台服务的真实账号。
 */
@SdpIntegrationTest
class NotifyDispatchIT {

    private static NotifyTables tables;
    private static JdbcTemplate app;
    private static JdbcTemplate admin;
    private static TransactionTemplate tx;

    private TestClock clock;
    private FakeDirectory directory;
    private NotifyProperties properties;
    private JdbcNotifyOutboxStore outbox;
    private JdbcNotifyEventStore events;
    private JdbcNotifyDeliveryStore deliveries;
    private JdbcNotifyInboxStore inbox;
    private JdbcNotifySendQueueStore queue;
    private JdbcNotifyTemplateStore templates;
    private NotificationPublisher publisher;
    private NotifyDispatcher dispatcher;
    private long enterprise;

    @BeforeAll
    static void createTables() {
        tables = NotifyItDb.create("disp");
        app = NotifyItDb.as(SdpApp.BIZ_API);
        admin = NotifyItDb.admin();
        tx = NotifyItDb.transaction(app);
    }

    @AfterAll
    static void dropTables() {
        NotifyItDb.drop(tables);
    }

    @BeforeEach
    void setUp() {
        // 上一个用例剩下的发件箱行不带到下一个用例里
        admin.update("DELETE FROM " + tables.outbox() + " WHERE outbox_id > 0");
        admin.update("DELETE FROM " + tables.template() + " WHERE version > 0");
        clock = new TestClock();
        directory = new FakeDirectory();
        properties = new NotifyProperties();
        properties.getDispatcher().setMaxAttempts(3);
        outbox = new JdbcNotifyOutboxStore(app, tables.outbox());
        events = new JdbcNotifyEventStore(app, tables.event());
        deliveries = new JdbcNotifyDeliveryStore(app, tables.delivery());
        inbox = new JdbcNotifyInboxStore(app, tables.inbox());
        queue = new JdbcNotifySendQueueStore(app, tables.sendQueue());
        templates = new JdbcNotifyTemplateStore(app, tables.template());
        publisher = new OutboxNotificationPublisher(outbox, NotifyItDb.ids(), clock, "it-notify");
        dispatcher = dispatcher(app, tx);
        enterprise = NotifyItDb.newEnterprise();
    }

    private NotifyDispatcher dispatcher(JdbcTemplate jdbc, TransactionTemplate transaction) {
        return new NotifyDispatcher(new JdbcNotifyOutboxStore(jdbc, tables.outbox()),
                new JdbcNotifyEventStore(jdbc, tables.event()), new JdbcNotifyDeliveryStore(jdbc, tables.delivery()),
                new JdbcNotifyInboxStore(jdbc, tables.inbox()), new JdbcNotifySendQueueStore(jdbc, tables.sendQueue()),
                new JdbcNotifyTemplateStore(jdbc, tables.template()),
                new RecipientResolver(() -> Optional.of(directory)), NotifyItDb.ids(), transaction, clock,
                properties);
    }

    private NotificationRequest reviewResult(String dedupKey) {
        return NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).enterprise(enterprise)
                .dedupKey(dedupKey).variable("result", "通过").build();
    }

    private LocalDate today() {
        return NotifyTime.today(clock);
    }

    private List<JdbcNotifyInboxStore.Row> inboxOf(long enterpriseId, long userId, PortalSide side) {
        return inbox.list(enterpriseId, userId, side.name(), today().minusDays(1), today().plusDays(1), null, false,
                100);
    }

    private int outboxRows() {
        return admin.queryForObject("SELECT COUNT(*) FROM " + tables.outbox(), Integer.class);
    }

    private int eventRows(long enterpriseId) {
        return admin.queryForObject("SELECT COUNT(*) FROM " + tables.event() + " WHERE enterprise_id = ?",
                Integer.class, enterpriseId);
    }

    // ---------------------------------------------------------------- 发布时的限制

    @Test
    void 发生日期只收最近三十一天到明天_一批最多五百个_不合规的一个都不写() {
        publisher.publish(NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).enterprise(enterprise)
                .dedupKey("day-back").occurredOn(today().minusDays(31)).variable("result", "通过").build());
        publisher.publish(NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).enterprise(enterprise)
                .dedupKey("day-next").occurredOn(today().plusDays(1)).variable("result", "通过").build());
        assertThat(outboxRows()).isEqualTo(2);

        assertPublishRejected(() -> publisher.publishAll(List.of(reviewResult("ok-before-bad"),
                NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).enterprise(enterprise)
                        .dedupKey("too-old").occurredOn(today().minusDays(32)).variable("result", "通过").build())));
        assertPublishRejected(() -> publisher.publish(NotificationRequest
                .of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).enterprise(enterprise).dedupKey("too-new")
                .occurredOn(today().plusDays(2)).variable("result", "通过").build()));
        List<NotificationRequest> tooMany = new ArrayList<>();
        for (int i = 0; i <= NotificationPublisher.MAX_BATCH; i++) {
            tooMany.add(reviewResult("many-" + i));
        }
        assertPublishRejected(() -> publisher.publishAll(tooMany));
        assertPublishRejected(() -> publisher.publishAll(Arrays.asList(reviewResult("ok-before-null"), null)));

        assertThat(outboxRows()).as("被拒的那几批一行都没有写").isEqualTo(2);
        publisher.publishAll(List.of());
        publisher.publishAll(null);
        assertThat(outboxRows()).isEqualTo(2);
    }

    private static void assertPublishRejected(ThrowingCallable publish) {
        assertThatThrownBy(publish).isInstanceOfSatisfying(BizException.class, e -> {
            assertThat(e.errorCode()).isEqualTo(NotifyErrorCode.PUBLISH_REJECTED);
            assertThat(e.getMessage()).isEqualTo(NotifyErrorCode.PUBLISH_REJECTED.message());
        });
    }

    // ---------------------------------------------------------------- 可靠发布

    @Test
    void 业务事务提交了_通知进了发件箱_投递成站内信_发送记录是已送达() {
        directory.add(NotifyItDb.enterpriseAccount(11, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()),
                NotifyItDb.enterpriseAccount(12, enterprise, PortalSide.UPSTREAM, Role.UP_ANALYST.code()));

        tx.executeWithoutResult(status -> publisher.publish(reviewResult("qual-1")));
        assertThat(outboxRows()).isEqualTo(1);
        assertThat(inboxOf(enterprise, 11, PortalSide.UPSTREAM)).as("还没有投递").isEmpty();

        assertThat(dispatcher.runOnce()).isEqualTo(1);

        assertThat(outboxRows()).as("投递完，发件箱的行删掉").isZero();
        List<JdbcNotifyInboxStore.Row> messages = inboxOf(enterprise, 11, PortalSide.UPSTREAM);
        assertThat(messages).hasSize(1);
        JdbcNotifyInboxStore.Row message = messages.get(0);
        assertThat(message.title()).isEqualTo("厂家资格审核结果：通过");
        assertThat(message.body()).contains("审核结果：通过");
        assertThat(message.level()).isEqualTo(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT.level().name());
        assertThat(message.linkPage()).isEqualTo("PG-U10");
        assertThat(message.read()).isFalse();
        assertThat(message.eventCode()).isEqualTo("UP_QUALIFICATION_REVIEW_RESULT");
        assertThat(inboxOf(enterprise, 12, PortalSide.UPSTREAM)).as("数据分析员不是这个事件的接收角色").isEmpty();

        JdbcNotifyEventStore.Row event = events.findByDedupKey(enterprise, today(),
                "UP_QUALIFICATION_REVIEW_RESULT", "qual-1").orElseThrow();
        assertThat(event.outcome()).isEqualTo(JdbcNotifyEventStore.OUTCOME_DISPATCHED);
        assertThat(event.recipientCount()).isEqualTo(1);
        assertThat(event.sourceApp()).isEqualTo("it-notify");
        assertThat(event.variables()).isEqualTo("{\"result\":\"通过\"}");
        List<JdbcNotifyDeliveryStore.Row> sent = deliveries.findByEvent(enterprise, today(), event.eventId(), 10);
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).channel()).isEqualTo("INBOX");
        assertThat(sent.get(0).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_DELIVERED);
        assertThat(sent.get(0).userId()).isEqualTo(11);
        assertThat(sent.get(0).portalSide()).isEqualTo("UPSTREAM");
        assertThat(sent.get(0).recipientMasked()).isEqualTo("u11");
        assertThat(sent.get(0).completedAt()).isNotNull();
    }

    @Test
    void 业务事务回滚了_通知不在发件箱里_也发不出去() {
        directory.add(NotifyItDb.enterpriseAccount(11, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()));

        tx.executeWithoutResult(status -> {
            publisher.publish(reviewResult("qual-rollback"));
            status.setRollbackOnly();
        });

        assertThat(outboxRows()).isZero();
        assertThat(dispatcher.runOnce()).isZero();
        assertThat(inboxOf(enterprise, 11, PortalSide.UPSTREAM)).isEmpty();
        assertThat(eventRows(enterprise)).isZero();
    }

    @Test
    void 业务代码抛了异常_事务回滚_通知也跟着没有() {
        try {
            tx.executeWithoutResult(status -> {
                publisher.publish(reviewResult("qual-exception"));
                throw new IllegalStateException("业务出错");
            });
        } catch (IllegalStateException expected) {
            // 业务的异常照常抛出来
        }
        assertThat(outboxRows()).isZero();
    }

    @Test
    void 同一件事发布了两次_只发一遍_多出来的发件箱行被清掉() {
        directory.add(NotifyItDb.enterpriseAccount(11, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()));

        publisher.publish(reviewResult("qual-dup"));
        publisher.publish(reviewResult("qual-dup"));
        assertThat(outboxRows()).isEqualTo(2);

        assertThat(dispatcher.runOnce()).isEqualTo(2);

        assertThat(outboxRows()).isZero();
        assertThat(eventRows(enterprise)).isEqualTo(1);
        assertThat(inboxOf(enterprise, 11, PortalSide.UPSTREAM)).hasSize(1);

        // 投递以后再发布一次（重试、消息重复消费）：还是不发
        publisher.publish(reviewResult("qual-dup"));
        dispatcher.runOnce();
        assertThat(outboxRows()).isZero();
        assertThat(inboxOf(enterprise, 11, PortalSide.UPSTREAM)).hasSize(1);

        // 幂等键不同就是另一件事
        publisher.publish(reviewResult("qual-other"));
        dispatcher.runOnce();
        assertThat(inboxOf(enterprise, 11, PortalSide.UPSTREAM)).hasSize(2);
    }

    @Test
    void 两个实例同时投递同一批_每个事件只投递一次() throws Exception {
        directory.add(NotifyItDb.enterpriseAccount(11, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()),
                NotifyItDb.enterpriseAccount(13, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()));
        int eventCount = 20;
        List<NotificationRequest> requests = new ArrayList<>();
        for (int i = 0; i < eventCount; i++) {
            requests.add(reviewResult("race-" + i));
        }
        publisher.publishAll(requests);

        JdbcTemplate second = NotifyItDb.as(SdpApp.BIZ_API);
        List<NotifyDispatcher> instances = List.of(dispatcher, dispatcher(second, NotifyItDb.transaction(second)),
                dispatcher(app, tx));
        ExecutorService pool = Executors.newFixedThreadPool(instances.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (NotifyDispatcher instance : instances) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return instance.runOnce();
                }));
            }
            start.countDown();
            for (Future<Integer> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(outboxRows()).isZero();
        assertThat(eventRows(enterprise)).isEqualTo(eventCount);
        assertThat(inboxOf(enterprise, 11, PortalSide.UPSTREAM)).hasSize(eventCount);
        assertThat(inboxOf(enterprise, 13, PortalSide.UPSTREAM)).hasSize(eventCount);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.delivery() + " WHERE enterprise_id = ?",
                Integer.class, enterprise)).isEqualTo(eventCount * 2);
    }

    // ---------------------------------------------------------------- 接收人

    @Test
    void 按企业加角色找接收人_别的企业的_没有这个角色的_另一端的角色_都不发() {
        long other = NotifyItDb.newEnterprise();
        directory.add(
                NotifyItDb.enterpriseAccount(21, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()),
                NotifyItDb.enterpriseAccount(22, enterprise, PortalSide.UPSTREAM, Role.UP_FINANCE.code()),
                NotifyItDb.enterpriseAccount(23, enterprise, PortalSide.UPSTREAM, Role.UP_READONLY.code()),
                // 下游端的企业管理员：角色名字一样，但不在上游端
                NotifyItDb.enterpriseAccount(24, enterprise, PortalSide.DOWNSTREAM, Role.DN_ADMIN.code()),
                // 上游端带了一个下游的角色编码：不生效
                NotifyItDb.enterpriseAccount(25, enterprise, PortalSide.UPSTREAM, Role.DN_ADMIN.code()),
                NotifyItDb.enterpriseAccount(26, other, PortalSide.UPSTREAM, Role.UP_ADMIN.code()));

        publisher.publish(NotificationRequest.of(NotifyEvent.UP_ORDER_EFFECTIVE).enterprise(enterprise)
                .dedupKey("order-1").variable("orderNo", "SO20261129001").build());
        dispatcher.runOnce();

        assertThat(inboxOf(enterprise, 21, PortalSide.UPSTREAM)).hasSize(1);
        assertThat(inboxOf(enterprise, 22, PortalSide.UPSTREAM)).hasSize(1);
        assertThat(inboxOf(enterprise, 23, PortalSide.UPSTREAM)).isEmpty();
        assertThat(inboxOf(enterprise, 24, PortalSide.UPSTREAM)).isEmpty();
        assertThat(inboxOf(enterprise, 24, PortalSide.DOWNSTREAM)).isEmpty();
        assertThat(inboxOf(enterprise, 25, PortalSide.UPSTREAM)).isEmpty();
        assertThat(inboxOf(other, 26, PortalSide.UPSTREAM)).isEmpty();
        assertThat(eventRows(other)).isZero();
    }

    @Test
    void 给平台人员的事件_按平台角色找_企业记0_同时带着互斥角色的人收不到() {
        directory.add(NotifyItDb.platformAccount(31, Role.OP_OPERATOR.code()),
                NotifyItDb.platformAccount(32, Role.OP_FINANCE.code()),
                NotifyItDb.platformAccount(33, Role.OP_OPERATOR.code(), Role.OP_AUDITOR.code()),
                NotifyItDb.enterpriseAccount(34, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()));
        String key = "review-" + enterprise;

        publisher.publish(NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW).dedupKey(key)
                .variable("item", "准入").build());
        dispatcher.runOnce();

        List<JdbcNotifyInboxStore.Row> mine = inboxOf(0, 31, PortalSide.PLATFORM).stream()
                .filter(row -> row.title().equals("有新的准入待审核")).toList();
        assertThat(mine).isNotEmpty();
        JdbcNotifyEventStore.Row event = events.findByDedupKey(0, today(), "OP_PENDING_REVIEW", key).orElseThrow();
        List<JdbcNotifyDeliveryStore.Row> sent = deliveries.findByEvent(0, today(), event.eventId(), 10);
        assertThat(sent).extracting(JdbcNotifyDeliveryStore.Row::userId).containsExactly(31L);
        assertThat(sent.get(0).portalSide()).isEqualTo("PLATFORM");
    }

    @Test
    void 发布方指定的用户_只发给确实属于这家企业并且在这一端有角色的() {
        long other = NotifyItDb.newEnterprise();
        directory.add(NotifyItDb.enterpriseAccount(41, enterprise, PortalSide.UPSTREAM, Role.UP_ANALYST.code()),
                NotifyItDb.enterpriseAccount(42, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()),
                NotifyItDb.enterpriseAccount(43, other, PortalSide.UPSTREAM, Role.UP_ANALYST.code()),
                NotifyItDb.enterpriseAccount(44, enterprise, PortalSide.DOWNSTREAM, Role.DN_DATA.code()));

        publisher.publish(NotificationRequest.of(NotifyEvent.UP_EXPORT_READY).enterprise(enterprise)
                .dedupKey("export-1").variable("exportNo", "EX-1").toUser(41).toUser(43).toUser(44).toUser(999)
                .build());
        dispatcher.runOnce();

        assertThat(inboxOf(enterprise, 41, PortalSide.UPSTREAM)).hasSize(1);
        assertThat(inboxOf(enterprise, 42, PortalSide.UPSTREAM)).as("没有指定他").isEmpty();
        assertThat(inboxOf(other, 43, PortalSide.UPSTREAM)).as("别的企业的人").isEmpty();
        assertThat(inboxOf(enterprise, 43, PortalSide.UPSTREAM)).isEmpty();
        assertThat(inboxOf(enterprise, 44, PortalSide.UPSTREAM)).as("他在上游端没有身份").isEmpty();
        assertThat(inboxOf(enterprise, 999, PortalSide.UPSTREAM)).as("目录里没有这个人").isEmpty();
    }

    @Test
    void 没有找到接收人_只留事件记录_不算出错() {
        publisher.publish(reviewResult("qual-nobody"));

        dispatcher.runOnce();

        assertThat(outboxRows()).isZero();
        JdbcNotifyEventStore.Row event = events.findByDedupKey(enterprise, today(),
                "UP_QUALIFICATION_REVIEW_RESULT", "qual-nobody").orElseThrow();
        assertThat(event.outcome()).isEqualTo(JdbcNotifyEventStore.OUTCOME_NO_RECIPIENT);
        assertThat(event.recipientCount()).isZero();
        assertThat(deliveries.findByEvent(enterprise, today(), event.eventId(), 10)).isEmpty();
    }

    // ---------------------------------------------------------------- 通道和模板

    @Test
    void 后台改过站内信模板_按改过的发_打开了短信的事件另外进发送队列() {
        directory.add(NotifyItDb.enterpriseAccount(51, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()));
        LocalDateTime now = NotifyTime.now(clock);
        templates.insert("UP_QUALIFICATION_REVIEW_RESULT", "INBOX", true, "资格审核有结果了（{result}）",
                "审核结果是{result}，请尽快查看。", "", 1, now);
        templates.insert("UP_QUALIFICATION_REVIEW_RESULT", "SMS", true, "", "", "SDP_QUAL_RESULT", 1, now);
        templates.insert("UP_QUALIFICATION_REVIEW_RESULT", "EMAIL", false, "", "", "SDP_QUAL_MAIL", 1, now);

        publisher.publish(reviewResult("qual-custom"));
        dispatcher.runOnce();

        JdbcNotifyInboxStore.Row message = inboxOf(enterprise, 51, PortalSide.UPSTREAM).get(0);
        assertThat(message.title()).isEqualTo("资格审核有结果了（通过）");
        assertThat(message.body()).isEqualTo("审核结果是通过，请尽快查看。");

        JdbcNotifyEventStore.Row event = events.findByDedupKey(enterprise, today(),
                "UP_QUALIFICATION_REVIEW_RESULT", "qual-custom").orElseThrow();
        List<JdbcNotifyDeliveryStore.Row> sent = deliveries.findByEvent(enterprise, today(), event.eventId(), 10);
        assertThat(sent).extracting(JdbcNotifyDeliveryStore.Row::channel).containsExactlyInAnyOrder("INBOX", "SMS");
        JdbcNotifyDeliveryStore.Row sms = sent.stream().filter(row -> row.channel().equals("SMS")).findFirst()
                .orElseThrow();
        assertThat(sms.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_PENDING);
        assertThat(sms.attempts()).isZero();
        List<JdbcNotifySendQueueStore.Row> queued = queue.find(sms.deliveryId());
        assertThat(queued).hasSize(1);
        assertThat(queued.get(0).phase()).isEqualTo(JdbcNotifySendQueueStore.PHASE_SEND);
        assertThat(queued.get(0).payload()).contains("SDP_QUAL_RESULT").contains("\"userId\":51");
    }

    @Test
    void 发给未注册联系人的事件_只有短信_发送记录里的手机号打了码_没有站内信() {
        publisher.publish(NotificationRequest.of(NotifyEvent.DN_INVITE_SMS).enterprise(enterprise)
                .dedupKey("invite-1").variable("inviterName", "测试钢厂").variable("inviteCode", "INV-8K2M")
                .toMobile("13800005555").build());

        dispatcher.runOnce();

        JdbcNotifyEventStore.Row event = events.findByDedupKey(enterprise, today(), "DN_INVITE_SMS", "invite-1")
                .orElseThrow();
        assertThat(event.variables()).doesNotContain("13800005555");
        List<JdbcNotifyDeliveryStore.Row> sent = deliveries.findByEvent(enterprise, today(), event.eventId(), 10);
        assertThat(sent).hasSize(1);
        JdbcNotifyDeliveryStore.Row sms = sent.get(0);
        assertThat(sms.channel()).isEqualTo("SMS");
        assertThat(sms.recipientType()).isEqualTo(JdbcNotifyDeliveryStore.RECIPIENT_EXTERNAL_MOBILE);
        assertThat(sms.recipientMasked()).isEqualTo("138****5555");
        assertThat(sms.userId()).isZero();
        assertThat(sms.portalSide()).isEmpty();
        assertThat(queue.find(sms.deliveryId()).get(0).payload()).contains("SDP_INVITE").contains("13800005555");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.inbox() + " WHERE enterprise_id = ?",
                Integer.class, enterprise)).isZero();
        assertThat(directory.calls()).as("给了手机号就不用查账号目录").isZero();
    }

    // ---------------------------------------------------------------- 出错和重试

    @Test
    void 账号目录暂时查不了_通知不丢_不算次数_恢复以后照常投递() {
        directory.add(NotifyItDb.enterpriseAccount(61, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()));
        directory.failWith(() -> new BizException(PortErrorCode.UPSTREAM_UNAVAILABLE));
        publisher.publish(reviewResult("qual-directory-down"));

        for (int round = 0; round < 5; round++) {
            dispatcher.runOnce();
            clock.advance(Duration.ofMinutes(31));
        }

        Map<String, Object> row = admin.queryForMap("SELECT state, attempts, last_error FROM " + tables.outbox());
        assertThat(row.get("state")).isEqualTo("PENDING");
        assertThat(((Number) row.get("attempts")).intValue()).as("超过了最多 3 次也不放弃：这不是事件的问题").isZero();
        assertThat(row.get("last_error")).isEqualTo("DIRECTORY_UNAVAILABLE");

        directory.failWith(null);
        dispatcher.runOnce();

        assertThat(outboxRows()).isZero();
        assertThat(inboxOf(enterprise, 61, PortalSide.UPSTREAM)).hasSize(1);
    }

    @Test
    void 投递出错_等的时间一次比一次长_试够次数就标成DEAD留下来_不再处理() {
        directory.failWith(() -> new IllegalStateException("意外的错"));
        publisher.publish(reviewResult("qual-broken"));
        LocalDateTime published = NotifyTime.now(clock);

        dispatcher.runOnce();
        Map<String, Object> first = admin.queryForMap(
                "SELECT state, attempts, next_attempt_at, last_error FROM " + tables.outbox());
        assertThat(first.get("state")).isEqualTo("PENDING");
        assertThat(((Number) first.get("attempts")).intValue()).isEqualTo(1);
        assertThat((LocalDateTime) first.get("next_attempt_at")).isEqualTo(published.plusSeconds(30));
        assertThat(first.get("last_error")).isEqualTo("IllegalStateException");

        assertThat(dispatcher.runOnce()).as("还没到再试的时间").isZero();

        clock.advance(Duration.ofSeconds(30));
        dispatcher.runOnce();
        Map<String, Object> second = admin.queryForMap("SELECT attempts, next_attempt_at FROM " + tables.outbox());
        assertThat(((Number) second.get("attempts")).intValue()).isEqualTo(2);
        assertThat((LocalDateTime) second.get("next_attempt_at")).isEqualTo(NotifyTime.now(clock).plusSeconds(60));

        clock.advance(Duration.ofSeconds(60));
        dispatcher.runOnce();
        Map<String, Object> dead = admin.queryForMap("SELECT state, attempts FROM " + tables.outbox());
        assertThat(dead.get("state")).isEqualTo("DEAD");
        assertThat(((Number) dead.get("attempts")).intValue()).isEqualTo(3);

        directory.failWith(null);
        clock.advance(Duration.ofDays(1));
        assertThat(dispatcher.runOnce()).as("DEAD 的行不再自动处理").isZero();
        assertThat(eventRows(enterprise)).isZero();
    }

    @Test
    void 绕过发布接口直接写进发件箱的不合规内容_不投递() {
        directory.add(NotifyItDb.enterpriseAccount(71, enterprise, PortalSide.UPSTREAM, Role.UP_ADMIN.code()));
        LocalDateTime now = NotifyTime.now(clock);
        // 变量的值不是登记的取值，还带着数量
        outbox.insertAll(List.of(new JdbcNotifyOutboxStore.Row(NotifyItDb.ids().nextId(), enterprise,
                "UP_QUALIFICATION_REVIEW_RESULT", today(), "smuggled", "{\"variables\":{\"result\":\"本月销量 5000 吨\"}}",
                "it-notify", 0, now, now)));

        dispatcher.runOnce();

        assertThat(admin.queryForObject("SELECT state FROM " + tables.outbox(), String.class)).isEqualTo("DEAD");
        assertThat(inboxOf(enterprise, 71, PortalSide.UPSTREAM)).isEmpty();
        assertThat(eventRows(enterprise)).isZero();
    }
}
