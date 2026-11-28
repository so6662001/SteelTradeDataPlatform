package com.sdp.ports.notification;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.notification.stub.StubNotificationChannelPort;
import com.sdp.ports.notification.stub.StubNotificationChannelPort.SentMessage;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.MutableClock;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 本地替身通过通知通道端口的契约测试；另外测替身自己的规则（发件箱、手机号尾号、邮箱前缀、故障注入）。
 */
class StubNotificationChannelPortTest extends NotificationChannelPortContract {

    private static final Set<NotificationChannel> ALL =
            EnumSet.of(NotificationChannel.SMS, NotificationChannel.EMAIL, NotificationChannel.WECHAT);

    private final MutableClock clock = MutableClock.atFixedStart();
    private final StubNotificationChannelPort stub = new StubNotificationChannelPort(clock);
    private int mobileSequence;

    @Override
    protected NotificationChannelPort port() {
        return stub;
    }

    @Override
    protected NotificationChannelPort portWithChannels(Set<NotificationChannel> channels) {
        return new StubNotificationChannelPort(clock, new NotificationCapabilities(channels, true, true), 5,
                Duration.ofHours(1));
    }

    @Override
    protected NotificationChannelPort portWithoutSmsToUnregistered() {
        return new StubNotificationChannelPort(clock, new NotificationCapabilities(ALL, false, true), 5,
                Duration.ofHours(1));
    }

    @Override
    protected ExternalMobile reachableMobile() {
        return new ExternalMobile("1391234" + (1000 + ++mobileSequence));
    }

    @Override
    protected ExternalMobile mobileThatFails() {
        return new ExternalMobile("13900000001");
    }

    @Override
    protected ExternalMobile mobileLeftAccepted() {
        return new ExternalMobile("13900000002");
    }

    @Override
    protected String unknownTemplate() {
        return "UNKNOWN_TEMPLATE";
    }

    @Override
    protected InboundNotification channelReports(String deliveryId, boolean delivered) {
        return stub.simulateReceipt(deliveryId, delivered ? null : DeliveryFailureReason.RECIPIENT_UNREACHABLE);
    }

    @Override
    protected void recipientOptsOut(NotificationRecipient recipient) {
        stub.optOut(recipient);
    }

    @Override
    protected int rateLimitMax() {
        return 5;
    }

    @Override
    protected Duration rateLimitWindow() {
        return Duration.ofHours(1);
    }

    @Override
    protected void letTimePass(Duration duration) {
        clock.advance(duration);
    }

    @Test
    void 替身不真的发送_消息只进发件箱() {
        ExternalMobile mobile = reachableMobile();
        Delivery delivery = stub.send(sms("k1", mobile));

        assertThat(delivery.status()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(stub.outbox()).hasSize(1);
        SentMessage message = stub.outbox().get(0);
        assertThat(message.deliveryId()).isEqualTo(delivery.deliveryId());
        assertThat(message.channel()).isEqualTo(NotificationChannel.SMS);
        assertThat(message.recipient()).isEqualTo(mobile);
        assertThat(message.templateCode()).isEqualTo(INVITE_TEMPLATE);
        assertThat(message.templateParams()).containsEntry("inviter", "某钢厂");
        assertThat(message.toString()).doesNotContain(mobile.mobile()).doesNotContain("某钢厂");
    }

    @Test
    void 幂等重放不会让发件箱多一条() {
        ExternalMobile mobile = reachableMobile();
        stub.send(sms("k1", mobile));
        stub.send(sms("k1", mobile));

        assertThat(stub.outbox()).hasSize(1);
    }

    @Test
    void 默认能力不含站内信_站内信是本板块自己的() {
        assertThat(stub.capabilities().supports(NotificationChannel.IN_APP)).isFalse();
        assertFailsWith(PortErrorCode.NOTIFICATION_CHANNEL_NOT_SUPPORTED, () -> stub.send(
                new SendNotificationCommand("k1", NotificationChannel.IN_APP, new PlatformUser(3001L),
                        "ORDER_EFFECTIVE", Map.of())));
    }

    @Test
    void 手机号尾号0001发送失败_原因是通道拒收() {
        Delivery delivery = stub.send(sms("k1", new ExternalMobile("13900000001")));

        assertThat(delivery.status()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(delivery.failureReason()).isEqualTo(DeliveryFailureReason.CHANNEL_REJECTED);
    }

    @Test
    void 手机号尾号0002停在已受理() {
        assertThat(stub.send(sms("k1", new ExternalMobile("13900000002"))).status())
                .isEqualTo(DeliveryStatus.ACCEPTED);
    }

    @Test
    void 手机号尾号0003总是频率超限_消息不进发件箱() {
        assertFailsWith(PortErrorCode.NOTIFICATION_RATE_LIMITED,
                () -> stub.send(sms("k1", new ExternalMobile("13900000003"))));
        assertThat(stub.outbox()).isEmpty();
    }

    @Test
    void 手机号尾号0004发送失败_原因是接收人不可达() {
        Delivery delivery = stub.send(sms("k1", new ExternalMobile("13900000004")));

        assertThat(delivery.status()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(delivery.failureReason()).isEqualTo(DeliveryFailureReason.RECIPIENT_UNREACHABLE);
    }

    @Test
    void 邮箱以fail开头发送失败_以pending开头停在已受理() {
        Delivery failed = stub.send(new SendNotificationCommand("k1", NotificationChannel.EMAIL,
                new ExternalEmail("fail.buyer@example.com"), INVITE_TEMPLATE, Map.of()));
        Delivery pending = stub.send(new SendNotificationCommand("k2", NotificationChannel.EMAIL,
                new ExternalEmail("pending.buyer@example.com"), INVITE_TEMPLATE, Map.of()));

        assertThat(failed.status()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(pending.status()).isEqualTo(DeliveryStatus.ACCEPTED);
    }

    @Test
    void 可以指定下一条发送的结果_只管一条() {
        stub.setNextOutcome(DeliveryStatus.FAILED, DeliveryFailureReason.CHANNEL_REJECTED);

        Delivery first = stub.send(sms("k1", new PlatformUser(3001L)));
        Delivery second = stub.send(sms("k2", new PlatformUser(3001L)));

        assertThat(first.status()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(first.failureReason()).isEqualTo(DeliveryFailureReason.CHANNEL_REJECTED);
        assertThat(second.status()).isEqualTo(DeliveryStatus.DELIVERED);
    }

    @Test
    void 发给已退订接收人的消息不进发件箱() {
        PlatformUser user = new PlatformUser(3001L);
        stub.optOut(user);

        stub.send(sms("k1", user));

        assertThat(stub.outbox()).isEmpty();
    }

    @Test
    void 对已注册用户不限频率() {
        for (int i = 0; i < 20; i++) {
            assertThat(stub.send(sms("k" + i, new PlatformUser(3001L))).status())
                    .isEqualTo(DeliveryStatus.DELIVERED);
        }
    }

    @Test
    void 频率上限和时间窗口可以配置() {
        StubNotificationChannelPort strict = new StubNotificationChannelPort(clock,
                new NotificationCapabilities(ALL, true, true), 1, Duration.ofMinutes(10));
        ExternalMobile mobile = reachableMobile();
        strict.send(sms("k1", mobile));

        assertFailsWith(PortErrorCode.NOTIFICATION_RATE_LIMITED, () -> strict.send(sms("k2", mobile)));
        clock.advance(Duration.ofMinutes(11));
        assertThat(strict.send(sms("k2", mobile)).status()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThatThrownBy(() -> new StubNotificationChannelPort(clock,
                new NotificationCapabilities(ALL, true, true), 0, Duration.ofMinutes(10)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 已经有结果的发送记录不能再给回执() {
        Delivery delivered = stub.send(sms("k1", reachableMobile()));

        assertFailsWith(PortErrorCode.DELIVERY_STATE_NOT_ALLOWED,
                () -> stub.simulateReceipt(delivered.deliveryId(), null));
        assertFailsWith(PortErrorCode.DELIVERY_NOT_FOUND, () -> stub.simulateReceipt("no-such-delivery", null));
    }

    @Test
    void 另一个替身实例发出的回执验证不过() {
        StubNotificationChannelPort other = new StubNotificationChannelPort(clock);
        Delivery accepted = other.send(sms("k1", new ExternalMobile("13900000002")));
        InboundNotification fromOther = other.simulateReceipt(accepted.deliveryId(), null);

        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> stub.handleDeliveryNotification(fromOther));
    }

    @Test
    void 故障注入让下一次发送报外部服务不可用_没有发出_可以用同一个幂等键重试() {
        stub.faults().unavailableOnce();
        SendNotificationCommand command = sms("k1", reachableMobile());

        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, () -> stub.send(command));
        assertThat(stub.outbox()).isEmpty();
        assertThat(stub.send(command).status()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(stub.outbox()).hasSize(1);
    }

    @Test
    void 清空后替身回到初始状态() {
        ExternalMobile mobile = reachableMobile();
        Delivery delivery = stub.send(sms("k1", mobile));
        stub.optOut(mobile);

        stub.clear();

        assertThat(stub.outbox()).isEmpty();
        assertFailsWith(PortErrorCode.DELIVERY_NOT_FOUND, () -> stub.queryDelivery(delivery.deliveryId()));
        assertThat(stub.send(sms("k1", mobile)).status()).isEqualTo(DeliveryStatus.DELIVERED);
    }
}
