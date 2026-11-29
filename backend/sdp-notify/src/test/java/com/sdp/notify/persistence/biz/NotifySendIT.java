package com.sdp.notify.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyProperties;
import com.sdp.notify.NotifyTables;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.dispatch.NotifyDispatcher;
import com.sdp.notify.dispatch.NotifySender;
import com.sdp.notify.dispatch.RecipientResolver;
import com.sdp.notify.persistence.biz.NotifyItDb.FakeDirectory;
import com.sdp.notify.persistence.biz.NotifyItDb.TestClock;
import com.sdp.notify.publish.OutboxNotificationPublisher;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.notification.DeliveryFailureReason;
import com.sdp.ports.notification.ExternalMobile;
import com.sdp.ports.notification.NotificationChannel;
import com.sdp.ports.notification.NotificationChannelPort;
import com.sdp.ports.notification.SendNotificationCommand;
import com.sdp.ports.notification.stub.StubNotificationChannelPort;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 外部通道的发送和重试，在真的 TiDB 上、对着通知端口的本地替身：送达、等回执、失败按退避重试、超过次数标失败、
 * 每一次都留发送记录、多个实例不重复发。
 *
 * <p>用发给未注册联系人的邀请短信来测：替身按手机号的尾号给出不同的结果
 * （0001 通道拒绝、0002 已受理等回执、0003 发送太频繁、0004 接收人不可达）。
 * 表是照迁移脚本建的临时表（it_notify_send_ 开头），读写用业务后台服务的真实账号。
 */
@SdpIntegrationTest
class NotifySendIT {

    private static final Map<String, String> PARAMS = Map.of("inviterName", "测试钢厂", "inviteCode", "INV-8K2M");

    private static NotifyTables tables;
    private static JdbcTemplate app;
    private static JdbcTemplate admin;
    private static TransactionTemplate tx;

    private TestClock clock;
    private StubNotificationChannelPort stub;
    private NotifyProperties properties;
    private JdbcNotifyEventStore events;
    private JdbcNotifyDeliveryStore deliveries;
    private JdbcNotifyAttemptStore attempts;
    private JdbcNotifySendQueueStore queue;
    private OutboxNotificationPublisher publisher;
    private NotifyDispatcher dispatcher;
    private NotifySender sender;
    private long enterprise;
    private LocalDate eventDate;

    @BeforeAll
    static void createTables() {
        tables = NotifyItDb.create("send");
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
        admin.update("DELETE FROM " + tables.outbox() + " WHERE outbox_id > 0");
        admin.update("DELETE FROM " + tables.sendQueue() + " WHERE delivery_id > 0");
        clock = new TestClock();
        stub = new StubNotificationChannelPort(clock);
        properties = new NotifyProperties();
        events = new JdbcNotifyEventStore(app, tables.event());
        deliveries = new JdbcNotifyDeliveryStore(app, tables.delivery());
        attempts = new JdbcNotifyAttemptStore(app, tables.attempt());
        queue = new JdbcNotifySendQueueStore(app, tables.sendQueue());
        JdbcNotifyOutboxStore outbox = new JdbcNotifyOutboxStore(app, tables.outbox());
        publisher = new OutboxNotificationPublisher(outbox, NotifyItDb.ids(), clock, "it-notify");
        dispatcher = new NotifyDispatcher(outbox, events, deliveries, new JdbcNotifyInboxStore(app, tables.inbox()),
                queue, new JdbcNotifyTemplateStore(app, tables.template()),
                new RecipientResolver(() -> Optional.of(new FakeDirectory())), NotifyItDb.ids(), tx, clock,
                properties);
        sender = sender(app, tx, stub);
        enterprise = NotifyItDb.newEnterprise();
        eventDate = NotifyTime.today(clock);
    }

    private NotifySender sender(JdbcTemplate jdbc, TransactionTemplate transaction, NotificationChannelPort port) {
        return new NotifySender(new JdbcNotifySendQueueStore(jdbc, tables.sendQueue()),
                new JdbcNotifyDeliveryStore(jdbc, tables.delivery()),
                new JdbcNotifyAttemptStore(jdbc, tables.attempt()), () -> Optional.ofNullable(port),
                NotifyItDb.ids(), transaction, clock, properties);
    }

    /** 事件日期：发布的那一天。用例里把时钟往后拨过了零点，发送记录还是在这一天的分区里。 */
    private LocalDate today() {
        return eventDate;
    }

    /** 发布一条邀请短信并投递，返回它的发送记录标识。 */
    private long inviteTo(String mobile) {
        String key = "invite-" + mobile;
        publisher.publish(NotificationRequest.of(NotifyEvent.DN_INVITE_SMS).enterprise(enterprise).dedupKey(key)
                .variable("inviterName", PARAMS.get("inviterName")).variable("inviteCode", PARAMS.get("inviteCode"))
                .toMobile(mobile).build());
        dispatcher.runOnce();
        long eventId = events.findByDedupKey(enterprise, today(), "DN_INVITE_SMS", key).orElseThrow().eventId();
        return deliveries.findByEvent(enterprise, today(), eventId, 10).get(0).deliveryId();
    }

    private JdbcNotifyDeliveryStore.Row delivery(long deliveryId) {
        return deliveries.find(enterprise, today(), deliveryId).orElseThrow();
    }

    private List<JdbcNotifyAttemptStore.Row> attemptsOf(long deliveryId) {
        return attempts.findByDelivery(enterprise, today(), deliveryId, 100);
    }

    // ---------------------------------------------------------------- 一次就有结果

    @Test
    void 发出去就送达_发送记录是已送达_留一行尝试_队列里拿掉() {
        long id = inviteTo("13800005555");
        assertThat(delivery(id).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_PENDING);

        assertThat(sender.runOnce()).isEqualTo(1);

        assertThat(stub.outbox()).hasSize(1);
        StubNotificationChannelPort.SentMessage message = stub.outbox().get(0);
        assertThat(message.channel()).isEqualTo(NotificationChannel.SMS);
        assertThat(message.recipient()).isEqualTo(new ExternalMobile("13800005555"));
        assertThat(message.templateCode()).isEqualTo("SDP_INVITE");
        assertThat(message.templateParams()).isEqualTo(PARAMS);

        JdbcNotifyDeliveryStore.Row row = delivery(id);
        assertThat(row.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_DELIVERED);
        assertThat(row.attempts()).isEqualTo(1);
        assertThat(row.failureCode()).isEmpty();
        assertThat(row.portDeliveryId()).isEqualTo(message.deliveryId());
        assertThat(row.completedAt()).isNotNull();
        List<JdbcNotifyAttemptStore.Row> tried = attemptsOf(id);
        assertThat(tried).hasSize(1);
        assertThat(tried.get(0).kind()).isEqualTo("SEND");
        assertThat(tried.get(0).attemptNo()).isEqualTo(1);
        assertThat(tried.get(0).outcome()).isEqualTo("DELIVERED");
        assertThat(tried.get(0).idempotencyKey()).isEqualTo("n" + id + "r1");
        assertThat(tried.get(0).willRetry()).isFalse();
        assertThat(queue.find(id)).isEmpty();
        assertThat(sender.runOnce()).as("没有可发的了").isZero();
    }

    @Test
    void 接收人不可达_标成发送失败_不重试() {
        long id = inviteTo("13800000004");

        sender.runOnce();

        JdbcNotifyDeliveryStore.Row row = delivery(id);
        assertThat(row.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_FAILED);
        assertThat(row.failureCode()).isEqualTo("RECIPIENT_UNREACHABLE");
        assertThat(row.attempts()).isEqualTo(1);
        assertThat(attemptsOf(id)).extracting(JdbcNotifyAttemptStore.Row::outcome).containsExactly("FAILED");
        assertThat(queue.find(id)).isEmpty();
    }

    @Test
    void 接收人已退订_标成发送失败_不重试_消息没有交给通道() {
        stub.optOut(new ExternalMobile("13800006666"));
        long id = inviteTo("13800006666");

        sender.runOnce();

        assertThat(delivery(id).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_FAILED);
        assertThat(delivery(id).failureCode()).isEqualTo("RECIPIENT_OPTED_OUT");
        assertThat(stub.outbox()).isEmpty();
        assertThat(queue.find(id)).isEmpty();
    }

    @Test
    void 模板没有在通道那边报备_重试没有用_直接标成发送失败() {
        new JdbcNotifyTemplateStore(app, tables.template()).insert("DN_ACCEPTANCE_SCOPE_OPENED", "SMS", true, "",
                "", "UNKNOWN_TEMPLATE", 1, NotifyTime.now(clock));
        try {
            publisher.publish(NotificationRequest.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED)
                    .dedupKey("scope-" + enterprise).toMobile("13800007777").build());
            dispatcher.runOnce();
            long eventId = events.findByDedupKey(0, today(), "DN_ACCEPTANCE_SCOPE_OPENED", "scope-" + enterprise)
                    .orElseThrow().eventId();
            JdbcNotifyDeliveryStore.Row pending = deliveries.findByEvent(0, today(), eventId, 10).get(0);

            sender.runOnce();

            JdbcNotifyDeliveryStore.Row row = deliveries.find(0, today(), pending.deliveryId()).orElseThrow();
            assertThat(row.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_FAILED);
            assertThat(row.failureCode()).isEqualTo("PORT_" + PortErrorCode.NOTIFICATION_TEMPLATE_NOT_FOUND.code());
            assertThat(row.attempts()).isEqualTo(1);
            assertThat(queue.find(pending.deliveryId())).isEmpty();
        } finally {
            admin.update("DELETE FROM " + tables.template() + " WHERE event_code = 'DN_ACCEPTANCE_SCOPE_OPENED'");
        }
    }

    @Test
    void 应用没有配置通知端口_标成发送失败_不退回替身也不假装发了() {
        long id = inviteTo("13800005555");

        sender(app, tx, null).runOnce();

        assertThat(delivery(id).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_FAILED);
        assertThat(delivery(id).failureCode()).isEqualTo("CHANNEL_NOT_CONNECTED");
        assertThat(attemptsOf(id)).extracting(JdbcNotifyAttemptStore.Row::outcome).containsExactly("ERROR");
        assertThat(queue.find(id)).isEmpty();
    }

    // ---------------------------------------------------------------- 重试

    @Test
    void 通道暂时不可用_按退避间隔用同一个幂等键重试_恢复以后送达_每一次都有记录() {
        long id = inviteTo("13800005555");
        stub.faults().failNext(2, PortErrorCode.UPSTREAM_UNAVAILABLE);

        sender.runOnce();
        JdbcNotifyDeliveryStore.Row afterFirst = delivery(id);
        assertThat(afterFirst.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_PENDING);
        assertThat(afterFirst.attempts()).isEqualTo(1);
        assertThat(afterFirst.failureCode()).isEqualTo("PORT_5201");
        assertThat(queue.find(id).get(0).nextAttemptAt()).isEqualTo(NotifyTime.now(clock).plusMinutes(1));

        assertThat(sender.runOnce()).as("还没到重试的时间").isZero();
        clock.advance(Duration.ofSeconds(59));
        assertThat(sender.runOnce()).isZero();

        clock.advance(Duration.ofSeconds(1));
        assertThat(sender.runOnce()).isEqualTo(1);
        assertThat(delivery(id).attempts()).isEqualTo(2);
        assertThat(queue.find(id).get(0).nextAttemptAt()).as("第二次失败以后等 5 分钟")
                .isEqualTo(NotifyTime.now(clock).plusMinutes(5));

        clock.advance(Duration.ofMinutes(5));
        sender.runOnce();

        JdbcNotifyDeliveryStore.Row done = delivery(id);
        assertThat(done.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_DELIVERED);
        assertThat(done.attempts()).isEqualTo(3);
        assertThat(done.failureCode()).isEmpty();
        List<JdbcNotifyAttemptStore.Row> tried = attemptsOf(id);
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::outcome).containsExactly("ERROR", "ERROR",
                "DELIVERED");
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::attemptNo).containsExactly(1, 2, 3);
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::willRetry).containsExactly(true, true, false);
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::failureCode).containsExactly("PORT_5201",
                "PORT_5201", "");
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::idempotencyKey).as("调用出错的重试不换幂等键")
                .containsOnly("n" + id + "r1");
        assertThat(stub.outbox()).as("通道那边只收到一条").hasSize(1);
        assertThat(queue.find(id)).isEmpty();
    }

    @Test
    void 通道一直拒绝_每次换一个幂等键重发_发满次数标成发送失败_保留每一次的记录() {
        long id = inviteTo("13800000001");

        List<Duration> waits = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
                Duration.ofHours(2));
        for (int i = 0; i < 4; i++) {
            assertThat(sender.runOnce()).isEqualTo(1);
            assertThat(delivery(id).status()).as("第 %d 次以后还要重试", i + 1)
                    .isEqualTo(JdbcNotifyDeliveryStore.STATUS_PENDING);
            assertThat(queue.find(id).get(0).nextAttemptAt()).isEqualTo(NotifyTime.now(clock).plus(waits.get(i)));
            clock.advance(waits.get(i));
        }
        assertThat(sender.runOnce()).isEqualTo(1);

        JdbcNotifyDeliveryStore.Row row = delivery(id);
        assertThat(row.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_FAILED);
        assertThat(row.attempts()).isEqualTo(5);
        assertThat(row.failureCode()).isEqualTo("CHANNEL_REJECTED");
        assertThat(row.completedAt()).isNotNull();
        List<JdbcNotifyAttemptStore.Row> tried = attemptsOf(id);
        assertThat(tried).hasSize(5);
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::outcome).containsOnly("FAILED");
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::idempotencyKey).containsExactly("n" + id + "r1",
                "n" + id + "r2", "n" + id + "r3", "n" + id + "r4", "n" + id + "r5");
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::willRetry).containsExactly(true, true, true, true,
                false);
        assertThat(queue.find(id)).isEmpty();
        clock.advance(Duration.ofDays(1));
        assertThat(sender.runOnce()).as("标成失败以后不再发").isZero();
    }

    @Test
    void 发送太频繁被通道限流_退避重试_一直不行就标成发送失败() {
        properties.getRetry().setMaxAttempts(2);
        long id = inviteTo("13800000003");

        sender.runOnce();
        assertThat(delivery(id).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_PENDING);
        assertThat(delivery(id).failureCode()).isEqualTo("PORT_4201");
        clock.advance(Duration.ofMinutes(1));
        sender.runOnce();

        assertThat(delivery(id).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_FAILED);
        assertThat(delivery(id).attempts()).isEqualTo(2);
        assertThat(stub.outbox()).isEmpty();
    }

    // ---------------------------------------------------------------- 等回执

    @Test
    void 通道已受理_过一阵查到回执是已送达() {
        long id = inviteTo("13800000002");

        sender.runOnce();
        JdbcNotifyDeliveryStore.Row accepted = delivery(id);
        assertThat(accepted.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_ACCEPTED);
        assertThat(accepted.completedAt()).isNull();
        assertThat(queue.find(id).get(0).phase()).isEqualTo(JdbcNotifySendQueueStore.PHASE_RECEIPT);

        clock.advance(Duration.ofMinutes(1));
        sender.runOnce();
        assertThat(delivery(id).status()).as("还没有回执").isEqualTo(JdbcNotifyDeliveryStore.STATUS_ACCEPTED);
        assertThat(attemptsOf(id)).as("没有结果的查询不记尝试").hasSize(1);

        stub.simulateReceipt(accepted.portDeliveryId(), null);
        clock.advance(Duration.ofMinutes(1));
        sender.runOnce();

        JdbcNotifyDeliveryStore.Row done = delivery(id);
        assertThat(done.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_DELIVERED);
        assertThat(done.attempts()).isEqualTo(1);
        List<JdbcNotifyAttemptStore.Row> tried = attemptsOf(id);
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::kind).containsExactly("SEND", "RECEIPT");
        assertThat(tried).extracting(JdbcNotifyAttemptStore.Row::outcome).containsExactly("ACCEPTED", "DELIVERED");
        assertThat(queue.find(id)).isEmpty();
        assertThat(stub.outbox()).hasSize(1);
    }

    @Test
    void 回执是通道拒绝_换一轮重发() {
        long id = inviteTo("13800000002");
        sender.runOnce();
        stub.simulateReceipt(delivery(id).portDeliveryId(), DeliveryFailureReason.CHANNEL_REJECTED);

        clock.advance(Duration.ofMinutes(1));
        sender.runOnce();

        assertThat(delivery(id).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_PENDING);
        JdbcNotifySendQueueStore.Row queued = queue.find(id).get(0);
        assertThat(queued.phase()).isEqualTo(JdbcNotifySendQueueStore.PHASE_SEND);
        assertThat(queued.roundNo()).isEqualTo(2);

        clock.advance(Duration.ofMinutes(1));
        sender.runOnce();
        assertThat(delivery(id).status()).as("第二轮又被受理").isEqualTo(JdbcNotifyDeliveryStore.STATUS_ACCEPTED);
        assertThat(delivery(id).attempts()).isEqualTo(2);
        assertThat(attemptsOf(id)).extracting(JdbcNotifyAttemptStore.Row::idempotencyKey).containsExactly(
                "n" + id + "r1", "n" + id + "r1", "n" + id + "r2");
        assertThat(stub.outbox()).hasSize(2);
    }

    @Test
    void 回执一直等不到_超过时限标成发送失败_不重发() {
        long id = inviteTo("13800000002");
        sender.runOnce();

        clock.advance(Duration.ofHours(23));
        sender.runOnce();
        assertThat(delivery(id).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_ACCEPTED);

        clock.advance(Duration.ofHours(1));
        sender.runOnce();

        JdbcNotifyDeliveryStore.Row row = delivery(id);
        assertThat(row.status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_FAILED);
        assertThat(row.failureCode()).isEqualTo("RECEIPT_TIMEOUT");
        assertThat(attemptsOf(id)).extracting(JdbcNotifyAttemptStore.Row::outcome).containsExactly("ACCEPTED",
                "TIMEOUT");
        assertThat(queue.find(id)).isEmpty();
        assertThat(stub.outbox()).as("通道已经受理过，不再发第二条").hasSize(1);
    }

    // ---------------------------------------------------------------- 多个实例

    @Test
    void 多个实例同时处理发送队列_每条只发一次() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            ids.add(inviteTo("139000055" + String.format("%02d", 10 + i)));
        }
        JdbcTemplate second = NotifyItDb.as(SdpApp.BIZ_API);
        List<NotifySender> instances = List.of(sender, sender(second, NotifyItDb.transaction(second), stub),
                sender(app, tx, stub));
        ExecutorService pool = Executors.newFixedThreadPool(instances.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (NotifySender instance : instances) {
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

        assertThat(stub.outbox()).as("通道那边一共收到的条数").hasSize(ids.size());
        for (long id : ids) {
            assertThat(delivery(id).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_DELIVERED);
            assertThat(attemptsOf(id)).as("发送记录 %d 的尝试", id).hasSize(1);
            assertThat(queue.find(id)).isEmpty();
        }
    }

    @Test
    void 实例发出去以后没来得及记结果就死了_租约到期后别的实例接手_通道那边不会多发一条() {
        long id = inviteTo("13800005555");
        JdbcNotifySendQueueStore.Row queued = queue.find(id).get(0);
        // 第一个实例：抢到了，也发出去了，然后死掉
        LocalDateTime lease = NotifyTime.now(clock).plus(properties.getSend().getLease());
        assertThat(queue.claim(id, queued.nextAttemptAt(), lease)).isTrue();
        stub.send(new SendNotificationCommand("n" + id + "r1", NotificationChannel.SMS,
                new ExternalMobile("13800005555"), "SDP_INVITE", PARAMS));
        assertThat(stub.outbox()).hasSize(1);

        assertThat(sender.runOnce()).as("租约没到期，别的实例不碰").isZero();
        assertThat(queue.claim(id, queued.nextAttemptAt(), lease)).as("已经被抢占，按原来的时间抢不到").isFalse();

        clock.advance(properties.getSend().getLease());
        assertThat(sender.runOnce()).isEqualTo(1);

        assertThat(stub.outbox()).as("同一个幂等键，通道那边还是一条").hasSize(1);
        assertThat(delivery(id).status()).isEqualTo(JdbcNotifyDeliveryStore.STATUS_DELIVERED);
        assertThat(delivery(id).attempts()).isEqualTo(1);
        assertThat(attemptsOf(id)).hasSize(1);
    }

    @Test
    void 处理得太久租约过期被别的实例接手_自己这一次的结果不记() {
        long id = inviteTo("13800005555");
        JdbcNotifySendQueueStore.Row queued = queue.find(id).get(0);
        LocalDateTime lease = NotifyTime.now(clock).plus(properties.getSend().getLease());
        queue.claim(id, queued.nextAttemptAt(), lease);

        // 别的实例在租约到期以后接手，换了一个新的租约
        LocalDateTime otherLease = lease.plusMinutes(2);
        assertThat(queue.claim(id, lease, otherLease)).isTrue();

        assertThat(queue.delete(id, lease)).as("旧租约删不掉队列里的行").isFalse();
        assertThat(queue.save(id, lease, "SEND", 1, 1, "", null, lease)).as("旧租约也改不了").isFalse();
        assertThat(queue.find(id).get(0).nextAttemptAt()).isEqualTo(otherLease);
    }
}
