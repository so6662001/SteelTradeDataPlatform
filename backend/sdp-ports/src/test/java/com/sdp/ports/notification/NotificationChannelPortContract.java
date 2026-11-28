package com.sdp.ports.notification;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static com.sdp.ports.support.PortAssertions.forgedNotification;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 通知通道端口的契约测试。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口（开通短信、邮件、微信，可以向未注册的手机号和邮箱发送），并扮演通道和接收人：
 * 给出“会发送失败”“会停在已受理”的接收人、通道回执、退订、频率上限。
 */
public abstract class NotificationChannelPortContract {

    protected static final String INVITE_TEMPLATE = "DEALER_INVITE";

    /** 开通短信、邮件、微信，可以向未注册的手机号和邮箱发送的端口。 */
    protected abstract NotificationChannelPort port();

    /** 只开通指定通道的端口。 */
    protected abstract NotificationChannelPort portWithChannels(Set<NotificationChannel> channels);

    /** 短信通道不支持向未注册手机号发送的端口（兜底情形）。 */
    protected abstract NotificationChannelPort portWithoutSmsToUnregistered();

    /** 一个能正常收到短信的未注册手机号。每次调用给一个不同的。 */
    protected abstract ExternalMobile reachableMobile();

    /** 一个发送会失败的未注册手机号。 */
    protected abstract ExternalMobile mobileThatFails();

    /** 一个受理后暂时没有回执的未注册手机号。 */
    protected abstract ExternalMobile mobileLeftAccepted();

    /** 一个没有在通道一侧报备的模板编码。 */
    protected abstract String unknownTemplate();

    /** 通道给出回执：送达或失败。返回货袋子推来的回执通知。 */
    protected abstract InboundNotification channelReports(String deliveryId, boolean delivered);

    /** 接收人在通道一侧退订了。 */
    protected abstract void recipientOptsOut(NotificationRecipient recipient);

    /** 同一个未注册联系人在一个时间窗口内最多能发几条。 */
    protected abstract int rateLimitMax();

    protected abstract Duration rateLimitWindow();

    protected abstract void letTimePass(Duration duration);

    private int sequence;

    protected String nextKey() {
        return "msg-key-" + (++sequence);
    }

    protected SendNotificationCommand sms(String key, NotificationRecipient recipient) {
        return new SendNotificationCommand(key, NotificationChannel.SMS, recipient, INVITE_TEMPLATE,
                Map.of("inviter", "某钢厂", "link", "https://example.invalid/i/abc"));
    }

    @Test
    void 能力里列出开通的通道和能否向未注册联系人发送() {
        NotificationCapabilities capabilities = port().capabilities();

        assertThat(capabilities.supports(NotificationChannel.SMS)).isTrue();
        assertThat(capabilities.supports(NotificationChannel.EMAIL)).isTrue();
        assertThat(capabilities.supports(NotificationChannel.WECHAT)).isTrue();
        assertThat(capabilities.smsToUnregisteredMobile()).isTrue();
        assertThat(capabilities.emailToUnregisteredAddress()).isTrue();
    }

    @Test
    void 向已注册用户发短信得到发送记录() {
        Delivery delivery = port().send(sms(nextKey(), new PlatformUser(3001L)));

        assertThat(delivery.deliveryId()).isNotBlank();
        assertThat(delivery.channel()).isEqualTo(NotificationChannel.SMS);
        assertThat(delivery.status()).isIn(DeliveryStatus.ACCEPTED, DeliveryStatus.DELIVERED);
        assertThat(delivery.failureReason()).isNull();
        assertThat(delivery.acceptedAt()).isNotNull();
        assertThat(port().queryDelivery(delivery.deliveryId()).deliveryId()).isEqualTo(delivery.deliveryId());
    }

    @Test
    void 向已注册用户发邮件和微信() {
        Delivery email = port().send(new SendNotificationCommand(nextKey(), NotificationChannel.EMAIL,
                new PlatformUser(3001L), "ORDER_EFFECTIVE", Map.of()));
        Delivery wechat = port().send(new SendNotificationCommand(nextKey(), NotificationChannel.WECHAT,
                new PlatformUser(3001L), "ORDER_EFFECTIVE", null));

        assertThat(email.channel()).isEqualTo(NotificationChannel.EMAIL);
        assertThat(wechat.channel()).isEqualTo(NotificationChannel.WECHAT);
        assertThat(email.status()).isNotEqualTo(DeliveryStatus.FAILED);
        assertThat(wechat.status()).isNotEqualTo(DeliveryStatus.FAILED);
    }

    @Test
    void 向未注册的手机号发邀请短信() {
        Delivery delivery = port().send(sms(nextKey(), reachableMobile()));

        assertThat(delivery.status()).isIn(DeliveryStatus.ACCEPTED, DeliveryStatus.DELIVERED);
    }

    @Test
    void 向未注册的邮箱发邀请邮件() {
        Delivery delivery = port().send(new SendNotificationCommand(nextKey(), NotificationChannel.EMAIL,
                new ExternalEmail("buyer@example.com"), INVITE_TEMPLATE, Map.of()));

        assertThat(delivery.status()).isIn(DeliveryStatus.ACCEPTED, DeliveryStatus.DELIVERED);
    }

    @Test
    void 同一个幂等键重复发送返回同一条发送记录() {
        String key = nextKey();
        ExternalMobile mobile = reachableMobile();
        Delivery first = port().send(sms(key, mobile));
        Delivery second = port().send(sms(key, mobile));

        assertThat(second.deliveryId()).isEqualTo(first.deliveryId());
    }

    @Test
    void 同一个幂等键内容不同报幂等键冲突() {
        String key = nextKey();
        port().send(sms(key, reachableMobile()));

        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT, () -> port().send(sms(key, reachableMobile())));
    }

    @Test
    void 通道没有开通时报通道未开通() {
        NotificationChannelPort smsOnly = portWithChannels(Set.of(NotificationChannel.SMS));

        assertThat(smsOnly.capabilities().supports(NotificationChannel.EMAIL)).isFalse();
        assertThat(smsOnly.capabilities().emailToUnregisteredAddress()).isFalse();
        assertFailsWith(PortErrorCode.NOTIFICATION_CHANNEL_NOT_SUPPORTED, () -> smsOnly.send(
                new SendNotificationCommand(nextKey(), NotificationChannel.EMAIL, new PlatformUser(3001L),
                        "ORDER_EFFECTIVE", Map.of())));
        assertFailsWith(PortErrorCode.NOTIFICATION_CHANNEL_NOT_SUPPORTED, () -> smsOnly.send(
                new SendNotificationCommand(nextKey(), NotificationChannel.WECHAT, new PlatformUser(3001L),
                        "ORDER_EFFECTIVE", Map.of())));
    }

    @Test
    void 短信通道不支持未注册手机号时_能力里写明_发送报不支持_已注册用户不受影响() {
        NotificationChannelPort limited = portWithoutSmsToUnregistered();

        assertThat(limited.capabilities().supports(NotificationChannel.SMS)).isTrue();
        assertThat(limited.capabilities().smsToUnregisteredMobile()).isFalse();
        assertFailsWith(PortErrorCode.EXTERNAL_RECIPIENT_NOT_SUPPORTED,
                () -> limited.send(sms(nextKey(), reachableMobile())));
        assertThat(limited.send(sms(nextKey(), new PlatformUser(3001L))).status())
                .isNotEqualTo(DeliveryStatus.FAILED);
    }

    @Test
    void 没有报备的模板报模板不存在() {
        assertFailsWith(PortErrorCode.NOTIFICATION_TEMPLATE_NOT_FOUND, () -> port().send(
                new SendNotificationCommand(nextKey(), NotificationChannel.SMS, reachableMobile(),
                        unknownTemplate(), Map.of())));
    }

    @Test
    void 发送失败时状态是发送失败并带原因() {
        Delivery failed = port().send(sms(nextKey(), mobileThatFails()));

        assertThat(failed.status()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(failed.failureReason()).isNotNull();
        assertThat(failed.isDelivered()).isFalse();
        assertThat(failed.completedAt()).isNotNull();
    }

    @Test
    void 已受理的发送记录收到送达回执后变成已送达() {
        Delivery accepted = port().send(sms(nextKey(), mobileLeftAccepted()));
        assertThat(accepted.status()).isEqualTo(DeliveryStatus.ACCEPTED);
        assertThat(accepted.completedAt()).isNull();

        Delivery delivered = port().handleDeliveryNotification(channelReports(accepted.deliveryId(), true));

        assertThat(delivered.deliveryId()).isEqualTo(accepted.deliveryId());
        assertThat(delivered.status()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(delivered.isDelivered()).isTrue();
        assertThat(delivered.completedAt()).isNotNull();
        assertThat(port().queryDelivery(accepted.deliveryId())).isEqualTo(delivered);
    }

    @Test
    void 已受理的发送记录收到失败回执后变成发送失败() {
        Delivery accepted = port().send(sms(nextKey(), mobileLeftAccepted()));

        Delivery failed = port().handleDeliveryNotification(channelReports(accepted.deliveryId(), false));

        assertThat(failed.status()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(failed.failureReason()).isNotNull();
    }

    @Test
    void 同一条回执重复送达结果相同() {
        Delivery accepted = port().send(sms(nextKey(), mobileLeftAccepted()));
        InboundNotification receipt = channelReports(accepted.deliveryId(), true);

        Delivery first = port().handleDeliveryNotification(receipt);
        Delivery second = port().handleDeliveryNotification(receipt);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 来源不明的回执报回调验证失败() {
        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> port().handleDeliveryNotification(forgedNotification()));
    }

    @Test
    void 接收人退订后发送结果是失败_原因是已退订() {
        ExternalMobile mobile = reachableMobile();
        recipientOptsOut(mobile);

        Delivery delivery = port().send(sms(nextKey(), mobile));

        assertThat(delivery.status()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(delivery.failureReason()).isEqualTo(DeliveryFailureReason.RECIPIENT_OPTED_OUT);
    }

    @Test
    void 同一个未注册手机号超过频率上限报频率超限_过了时间窗口可以再发() {
        ExternalMobile mobile = reachableMobile();
        for (int i = 0; i < rateLimitMax(); i++) {
            port().send(sms(nextKey(), mobile));
        }

        assertFailsWith(PortErrorCode.NOTIFICATION_RATE_LIMITED, () -> port().send(sms(nextKey(), mobile)));

        letTimePass(rateLimitWindow().plusSeconds(1));
        assertThat(port().send(sms(nextKey(), mobile)).status()).isNotEqualTo(DeliveryStatus.FAILED);
    }

    @Test
    void 幂等重放不占用频率额度() {
        ExternalMobile mobile = reachableMobile();
        String key = nextKey();
        for (int i = 0; i < rateLimitMax() + 3; i++) {
            port().send(sms(key, mobile));
        }

        for (int i = 1; i < rateLimitMax(); i++) {
            port().send(sms(nextKey(), mobile));
        }
        assertFailsWith(PortErrorCode.NOTIFICATION_RATE_LIMITED, () -> port().send(sms(nextKey(), mobile)));
    }

    @Test
    void 频率超限的那条没有发出_换个手机号不受影响() {
        ExternalMobile limited = reachableMobile();
        for (int i = 0; i < rateLimitMax(); i++) {
            port().send(sms(nextKey(), limited));
        }
        String key = nextKey();
        assertFailsWith(PortErrorCode.NOTIFICATION_RATE_LIMITED, () -> port().send(sms(key, limited)));

        assertThat(port().send(sms(nextKey(), reachableMobile())).status()).isNotEqualTo(DeliveryStatus.FAILED);
        letTimePass(rateLimitWindow().plusSeconds(1));
        assertThat(port().send(sms(key, limited)).status()).isNotEqualTo(DeliveryStatus.FAILED);
    }

    @Test
    void 查不存在的发送记录报不存在() {
        assertFailsWith(PortErrorCode.DELIVERY_NOT_FOUND, () -> port().queryDelivery("no-such-delivery"));
    }

    @Test
    void 未注册的手机号只能配短信通道_未注册的邮箱只能配邮件通道() {
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new SendNotificationCommand(nextKey(),
                NotificationChannel.EMAIL, new ExternalMobile("13800000000"), INVITE_TEMPLATE, Map.of()));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new SendNotificationCommand(nextKey(),
                NotificationChannel.WECHAT, new ExternalMobile("13800000000"), INVITE_TEMPLATE, Map.of()));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new SendNotificationCommand(nextKey(),
                NotificationChannel.SMS, new ExternalEmail("buyer@example.com"), INVITE_TEMPLATE, Map.of()));
    }

    @Test
    void 不合格的请求被拒绝() {
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new ExternalMobile("1380000"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new ExternalMobile("23800000000"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new ExternalEmail("not-an-email"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new PlatformUser(0L));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> sms(null, new PlatformUser(3001L)));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> sms(nextKey(), null));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> new SendNotificationCommand(nextKey(),
                NotificationChannel.SMS, new PlatformUser(3001L), " ", Map.of()));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().send(null));
    }

    @Test
    void 接收人和请求的文字描述里不带手机号全文_邮箱全文和模板参数() {
        ExternalMobile mobile = new ExternalMobile("13812345678");
        ExternalEmail email = new ExternalEmail("buyer@example.com");
        SendNotificationCommand command = sms(nextKey(), mobile);

        assertThat(mobile.toString()).doesNotContain("13812345678").contains("138****5678");
        assertThat(email.toString()).doesNotContain("buyer@example.com");
        assertThat(command.toString()).doesNotContain("13812345678").doesNotContain("某钢厂")
                .doesNotContain("example.invalid");
    }
}
