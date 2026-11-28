package com.sdp.ports.notification.stub;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.notification.Delivery;
import com.sdp.ports.notification.DeliveryFailureReason;
import com.sdp.ports.notification.DeliveryStatus;
import com.sdp.ports.notification.ExternalEmail;
import com.sdp.ports.notification.ExternalMobile;
import com.sdp.ports.notification.NotificationCapabilities;
import com.sdp.ports.notification.NotificationChannel;
import com.sdp.ports.notification.NotificationChannelPort;
import com.sdp.ports.notification.NotificationRecipient;
import com.sdp.ports.notification.SendNotificationCommand;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.PortArgs;
import com.sdp.ports.support.StubCallbackCodec;
import com.sdp.ports.support.StubFaults;
import com.sdp.ports.support.StubIdempotency;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 通知通道端口的本地替身。<b>不会真的往外发任何东西</b>：不发短信、不发邮件、不调微信，
 * 只把“本来要发的消息”记在内存的发件箱里，测试代码可以用 {@link #outbox()} 查看。
 *
 * <p>发送的结果默认是立即送达。可以触发的其他情况：
 * <ul>
 *   <li>未注册手机号的尾号：{@code 0001} 通道拒收（发送失败）；{@code 0002} 停在已受理，
 *       用 {@link #simulateReceipt} 给回执（返回一条回调通知）；{@code 0003} 频率超限；{@code 0004} 空号（发送失败）。</li>
 *   <li>未注册邮箱：@ 前面以 {@code fail} 开头的发送失败，以 {@code pending} 开头的停在已受理。</li>
 *   <li>模板编码以 {@code UNKNOWN_} 开头的，按模板没有报备处理。</li>
 *   <li>频率上限：同一个未注册的联系人、同一个通道，在时间窗口内超过上限就报频率超限
 *       （默认每小时 5 条，配置 {@code sdp.ports.notification.stub.rate-limit-max} 和 {@code rate-limit-window}）。
 *       对已注册的用户替身不限频率。</li>
 *   <li>测试代码调 {@link #optOut} 把一个接收人设成已退订，之后发给他的都失败；
 *       调 {@link #setNextOutcome} 指定下一条的结果。</li>
 *   <li>通道没有开通、不支持向未注册联系人发送：由构造参数或配置里的能力决定。</li>
 * </ul>
 */
public class StubNotificationChannelPort implements NotificationChannelPort, LocalStub {

    private static final Logger log = LoggerFactory.getLogger(StubNotificationChannelPort.class);

    /**
     * 发件箱里的一条消息：本来要交给通道发出的内容。
     */
    public record SentMessage(String deliveryId, NotificationChannel channel, NotificationRecipient recipient,
                              String templateCode, Map<String, String> templateParams) {

        /** 模板参数和联系方式不进日志。 */
        @Override
        public String toString() {
            return "SentMessage[deliveryId=" + deliveryId + ", channel=" + channel + ", recipient="
                    + recipient.masked() + ", templateCode=" + templateCode + "]";
        }
    }

    private static final class Entry {
        String deliveryId;
        SendNotificationCommand command;
        DeliveryStatus status;
        DeliveryFailureReason failureReason;
        Instant acceptedAt;
        Instant completedAt;
    }

    private record Outcome(DeliveryStatus status, DeliveryFailureReason reason) {
    }

    private final Clock clock;
    private final NotificationCapabilities capabilities;
    private final int rateLimitMax;
    private final Duration rateLimitWindow;
    private final StubFaults faults = new StubFaults();
    private final StubCallbackCodec codec = new StubCallbackCodec("delivery");
    private final StubIdempotency sendKeys = new StubIdempotency();
    private final Map<String, Entry> deliveries = new LinkedHashMap<>();
    private final List<SentMessage> outbox = new ArrayList<>();
    private final Set<NotificationRecipient> optedOut = new HashSet<>();
    private Outcome nextOutcome;
    private long sequence;

    /** 默认能力：开通短信、邮件、微信，可以向未注册的手机号和邮箱发送；站内信不走端口。每小时 5 条。 */
    public StubNotificationChannelPort(Clock clock) {
        this(clock, new NotificationCapabilities(
                EnumSet.of(NotificationChannel.SMS, NotificationChannel.EMAIL, NotificationChannel.WECHAT),
                true, true), 5, Duration.ofHours(1));
    }

    public StubNotificationChannelPort(Clock clock, NotificationCapabilities capabilities, int rateLimitMax,
                                       Duration rateLimitWindow) {
        if (rateLimitMax < 1) {
            throw new IllegalArgumentException("频率上限至少是 1");
        }
        this.clock = clock;
        this.capabilities = capabilities;
        this.rateLimitMax = rateLimitMax;
        this.rateLimitWindow = PortArgs.requirePositiveDuration(rateLimitWindow, "rateLimitWindow");
    }

    @Override
    public NotificationCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public synchronized Delivery send(SendNotificationCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String deliveryId = sendKeys.execute(command.idempotencyKey(), command, () -> {
            NotificationRecipient recipient = command.recipient();
            if (!capabilities.supports(command.channel())) {
                throw new BizException(PortErrorCode.NOTIFICATION_CHANNEL_NOT_SUPPORTED);
            }
            if (recipient instanceof ExternalMobile && !capabilities.smsToUnregisteredMobile()
                    || recipient instanceof ExternalEmail && !capabilities.emailToUnregisteredAddress()) {
                throw new BizException(PortErrorCode.EXTERNAL_RECIPIENT_NOT_SUPPORTED);
            }
            if (command.templateCode().startsWith("UNKNOWN_")) {
                throw new BizException(PortErrorCode.NOTIFICATION_TEMPLATE_NOT_FOUND);
            }
            Instant now = clock.instant();
            if (rateLimited(command, now)) {
                throw new BizException(PortErrorCode.NOTIFICATION_RATE_LIMITED);
            }
            Outcome outcome = decideOutcome(recipient);
            Entry entry = new Entry();
            entry.deliveryId = "STUBMSG-" + (++sequence);
            entry.command = command;
            entry.status = outcome.status();
            entry.failureReason = outcome.reason();
            entry.acceptedAt = now;
            entry.completedAt = outcome.status() == DeliveryStatus.ACCEPTED ? null : now;
            deliveries.put(entry.deliveryId, entry);
            if (outcome.reason() != DeliveryFailureReason.RECIPIENT_OPTED_OUT) {
                outbox.add(new SentMessage(entry.deliveryId, command.channel(), recipient, command.templateCode(),
                        command.templateParams()));
            }
            log.info("替身通知：没有真的发送。通道 {}，接收人 {}，模板 {}，结果 {}", command.channel(),
                    recipient.masked(), command.templateCode(), entry.status);
            return entry.deliveryId;
        });
        return snapshot(deliveries.get(deliveryId));
    }

    @Override
    public synchronized Delivery queryDelivery(String deliveryId) {
        faults.check();
        return snapshot(requireDelivery(deliveryId));
    }

    @Override
    public synchronized Delivery handleDeliveryNotification(InboundNotification notification) {
        faults.check();
        Map<String, String> fields = codec.decode(notification);
        return snapshot(requireDelivery(fields.get("deliveryId")));
    }

    @Override
    public StubFaults faults() {
        return faults;
    }

    // ---------- 以下是替身专有的方法 ----------

    /** 发件箱：本来要交给通道发出的消息，按先后。发给已退订接收人的不在里面。 */
    public synchronized List<SentMessage> outbox() {
        return List.copyOf(outbox);
    }

    /**
     * 给停在已受理的发送记录一个回执。返回货袋子会推来的回调通知。
     *
     * @param failureReason 为 null 表示已送达，否则是发送失败的原因
     */
    public synchronized InboundNotification simulateReceipt(String deliveryId, DeliveryFailureReason failureReason) {
        Entry entry = requireDelivery(deliveryId);
        if (entry.status != DeliveryStatus.ACCEPTED) {
            throw new BizException(PortErrorCode.DELIVERY_STATE_NOT_ALLOWED);
        }
        entry.status = failureReason == null ? DeliveryStatus.DELIVERED : DeliveryStatus.FAILED;
        entry.failureReason = failureReason;
        entry.completedAt = clock.instant();
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("deliveryId", entry.deliveryId);
        fields.put("status", entry.status.name());
        return codec.encode(fields);
    }

    /** 把一个接收人设成已退订：之后发给他的都失败，原因是已退订，消息不进发件箱。 */
    public synchronized void optOut(NotificationRecipient recipient) {
        optedOut.add(PortArgs.requireNonNull(recipient, "recipient"));
    }

    /** 指定下一条发送的结果，只管一条。reason 只在结果是发送失败时有意义。 */
    public synchronized void setNextOutcome(DeliveryStatus status, DeliveryFailureReason reason) {
        this.nextOutcome = new Outcome(PortArgs.requireNonNull(status, "status"),
                status == DeliveryStatus.FAILED ? (reason == null ? DeliveryFailureReason.OTHER : reason) : null);
    }

    public synchronized void clear() {
        deliveries.clear();
        outbox.clear();
        optedOut.clear();
        sendKeys.clear();
        nextOutcome = null;
        faults.clear();
    }

    private boolean rateLimited(SendNotificationCommand command, Instant now) {
        NotificationRecipient recipient = command.recipient();
        if (!recipient.external()) {
            return false;
        }
        if (recipient instanceof ExternalMobile mobile && mobile.mobile().endsWith("0003")) {
            return true;
        }
        Instant windowStart = now.minus(rateLimitWindow);
        long recent = deliveries.values().stream()
                .filter(entry -> entry.command.channel() == command.channel()
                        && entry.command.recipient().equals(recipient)
                        && entry.acceptedAt.isAfter(windowStart))
                .count();
        return recent >= rateLimitMax;
    }

    private Outcome decideOutcome(NotificationRecipient recipient) {
        if (optedOut.contains(recipient)) {
            return new Outcome(DeliveryStatus.FAILED, DeliveryFailureReason.RECIPIENT_OPTED_OUT);
        }
        if (nextOutcome != null) {
            Outcome outcome = nextOutcome;
            nextOutcome = null;
            return outcome;
        }
        if (recipient instanceof ExternalMobile mobile) {
            String number = mobile.mobile();
            if (number.endsWith("0001")) {
                return new Outcome(DeliveryStatus.FAILED, DeliveryFailureReason.CHANNEL_REJECTED);
            }
            if (number.endsWith("0002")) {
                return new Outcome(DeliveryStatus.ACCEPTED, null);
            }
            if (number.endsWith("0004")) {
                return new Outcome(DeliveryStatus.FAILED, DeliveryFailureReason.RECIPIENT_UNREACHABLE);
            }
        }
        if (recipient instanceof ExternalEmail email) {
            if (email.email().startsWith("fail")) {
                return new Outcome(DeliveryStatus.FAILED, DeliveryFailureReason.RECIPIENT_UNREACHABLE);
            }
            if (email.email().startsWith("pending")) {
                return new Outcome(DeliveryStatus.ACCEPTED, null);
            }
        }
        return new Outcome(DeliveryStatus.DELIVERED, null);
    }

    private Entry requireDelivery(String deliveryId) {
        Entry entry = deliveries.get(PortArgs.requireText(deliveryId, "deliveryId"));
        if (entry == null) {
            throw new BizException(PortErrorCode.DELIVERY_NOT_FOUND);
        }
        return entry;
    }

    private Delivery snapshot(Entry entry) {
        return new Delivery(entry.deliveryId, entry.command.channel(), entry.status, entry.failureReason,
                entry.acceptedAt, entry.completedAt);
    }
}
