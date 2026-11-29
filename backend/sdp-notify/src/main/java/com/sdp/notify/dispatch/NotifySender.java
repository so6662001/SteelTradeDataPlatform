package com.sdp.notify.dispatch;

import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.notify.NotifyChannel;
import com.sdp.notify.NotifyPayloads;
import com.sdp.notify.NotifyProperties;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.persistence.biz.JdbcNotifyAttemptStore;
import com.sdp.notify.persistence.biz.JdbcNotifyDeliveryStore;
import com.sdp.notify.persistence.biz.JdbcNotifySendQueueStore;
import com.sdp.ports.notification.Delivery;
import com.sdp.ports.notification.DeliveryFailureReason;
import com.sdp.ports.notification.DeliveryStatus;
import com.sdp.ports.notification.ExternalMobile;
import com.sdp.ports.notification.NotificationChannelPort;
import com.sdp.ports.notification.NotificationRecipient;
import com.sdp.ports.notification.PlatformUser;
import com.sdp.ports.notification.SendNotificationCommand;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 外部通道的发送和重试：处理发送队列里到期的行，一律走通知端口。只在业务后台跑。
 *
 * <p>发一次以后怎么办：
 * <ul>
 *   <li>已送达：记下来，从队列里拿掉。</li>
 *   <li>已受理：转去等回执，隔一阵查一次；回执是已送达、发送失败的照下面处理；
 *       超过 sdp.notify.receipt.timeout 还没有回执，标成发送失败（RECEIPT_TIMEOUT），不重发。</li>
 *   <li>调用出错（货袋子不可用、超时、发送太频繁，或者别的意外）：这一条没有发出去，
 *       用<b>同一个</b>幂等键退避重试，端口那边不会发出两条。</li>
 *   <li>通道明确说发送失败，原因是通道拒绝或其他：这一轮已经有结果了，<b>换一个</b>幂等键（轮次加一）退避重试。</li>
 *   <li>通道明确说发送失败，原因是接收人不可达、已退订；或者端口报通道没有开通、模板没有报备、
 *       不支持向未注册的联系人发送这一类重试也没有用的错：标成发送失败，不重试。</li>
 *   <li>发了 sdp.notify.retry.max-attempts 次还没有成：标成发送失败。</li>
 *   <li>应用没有配置通知端口：标成发送失败（CHANNEL_NOT_CONNECTED）。</li>
 * </ul>
 * 每发一次、每拿到一次有结果的回执，都在 notify_delivery_attempt 里追加一行。
 *
 * <p>多个实例不重复发：见 {@link JdbcNotifySendQueueStore}。
 */
public final class NotifySender {

    static final String FAILURE_NOT_CONNECTED = "CHANNEL_NOT_CONNECTED";
    static final String FAILURE_RECEIPT_TIMEOUT = "RECEIPT_TIMEOUT";
    static final String FAILURE_PORT_ERROR = "PORT_ERROR";
    static final String FAILURE_BAD_PAYLOAD = "BAD_PAYLOAD";

    static final String OUTCOME_ACCEPTED = "ACCEPTED";
    static final String OUTCOME_DELIVERED = "DELIVERED";
    static final String OUTCOME_FAILED = "FAILED";
    static final String OUTCOME_ERROR = "ERROR";
    static final String OUTCOME_TIMEOUT = "TIMEOUT";

    private static final Logger log = LoggerFactory.getLogger(NotifySender.class);

    private final JdbcNotifySendQueueStore queue;
    private final JdbcNotifyDeliveryStore deliveries;
    private final JdbcNotifyAttemptStore attempts;
    private final Supplier<Optional<NotificationChannelPort>> port;
    private final IdGenerator ids;
    private final TransactionTemplate bizTransaction;
    private final Clock clock;
    private final NotifyProperties properties;

    public NotifySender(JdbcNotifySendQueueStore queue, JdbcNotifyDeliveryStore deliveries,
            JdbcNotifyAttemptStore attempts, Supplier<Optional<NotificationChannelPort>> port, IdGenerator ids,
            TransactionTemplate bizTransaction, Clock clock, NotifyProperties properties) {
        this.queue = queue;
        this.deliveries = deliveries;
        this.attempts = attempts;
        this.port = port;
        this.ids = ids;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
        this.properties = properties;
    }

    /**
     * 处理一批到期的发送。
     *
     * @return 这一批拿到了多少行
     */
    public int runOnce() {
        List<JdbcNotifySendQueueStore.Row> due = queue.findDue(NotifyTime.now(clock),
                properties.getSend().getBatchSize());
        for (JdbcNotifySendQueueStore.Row row : due) {
            try {
                process(row);
            } catch (RuntimeException e) {
                // 这一行留在队列里，租约到期以后再处理
                log.error("发送记录 {} 这一次没有处理成", row.deliveryId(), e);
            }
        }
        return due.size();
    }

    private void process(JdbcNotifySendQueueStore.Row row) {
        LocalDateTime lease = NotifyTime.now(clock).plus(properties.getSend().getLease());
        if (!queue.claim(row.deliveryId(), row.nextAttemptAt(), lease)) {
            return;
        }
        if (JdbcNotifySendQueueStore.PHASE_RECEIPT.equals(row.phase())) {
            checkReceipt(row, lease);
        } else {
            send(row, lease);
        }
    }

    // ---------------------------------------------------------------- 发送

    private void send(JdbcNotifySendQueueStore.Row row, LocalDateTime lease) {
        int attemptNo = row.attempts() + 1;
        String key = idempotencyKey(row.deliveryId(), row.roundNo());
        Optional<NotificationChannelPort> channelPort = port.get();
        if (channelPort.isEmpty()) {
            log.error("这个应用没有配置通知端口（sdp.ports.notification），发送记录 {} 标成发送失败", row.deliveryId());
            finish(row, lease, attemptNo, key, JdbcNotifyAttemptStore.KIND_SEND, OUTCOME_ERROR,
                    JdbcNotifyDeliveryStore.STATUS_FAILED, FAILURE_NOT_CONNECTED, row.portDeliveryId());
            return;
        }
        SendNotificationCommand command;
        try {
            NotifyPayloads.Send payload = NotifyPayloads.decodeSend(row.payload());
            NotificationRecipient recipient = payload.mobile() != null ? new ExternalMobile(payload.mobile())
                    : new PlatformUser(payload.userId());
            command = new SendNotificationCommand(key, NotifyChannel.valueOf(row.channel()).portChannel(), recipient,
                    payload.templateCode(), payload.params());
        } catch (RuntimeException e) {
            log.error("发送记录 {} 的内容拼不成发送请求，标成发送失败：{}", row.deliveryId(),
                    e.getClass().getSimpleName());
            finish(row, lease, attemptNo, key, JdbcNotifyAttemptStore.KIND_SEND, OUTCOME_ERROR,
                    JdbcNotifyDeliveryStore.STATUS_FAILED, FAILURE_BAD_PAYLOAD, row.portDeliveryId());
            return;
        }

        Delivery result;
        try {
            result = channelPort.get().send(command);
        } catch (BizException e) {
            int code = e.errorCode().code();
            // 4 开头是限流，5 开头是对方不可用、超时：这一条没有发出去，等一等再发。其余的（3 开头的业务拒绝）重试没有用
            boolean retryable = code / 1000 == 4 || code / 1000 == 5;
            afterError(row, lease, attemptNo, key, "PORT_" + code, retryable);
            return;
        } catch (RuntimeException e) {
            log.warn("发送记录 {} 调通知端口时出了意外的错", row.deliveryId(), e);
            afterError(row, lease, attemptNo, key, FAILURE_PORT_ERROR, true);
            return;
        }

        String portDeliveryId = result.deliveryId() == null ? "" : result.deliveryId();
        if (result.status() == DeliveryStatus.DELIVERED) {
            finish(row, lease, attemptNo, key, JdbcNotifyAttemptStore.KIND_SEND, OUTCOME_DELIVERED,
                    JdbcNotifyDeliveryStore.STATUS_DELIVERED, "", portDeliveryId);
        } else if (result.status() == DeliveryStatus.ACCEPTED) {
            LocalDateTime now = NotifyTime.now(clock);
            inTransaction(row, () -> {
                attempts.insert(attempt(row, JdbcNotifyAttemptStore.KIND_SEND, attemptNo, key, OUTCOME_ACCEPTED, "",
                        false, now));
                deliveries.update(row.enterpriseId(), row.eventDate(), row.deliveryId(),
                        JdbcNotifyDeliveryStore.STATUS_ACCEPTED, attemptNo, "", portDeliveryId, now, null);
                return queue.save(row.deliveryId(), lease, JdbcNotifySendQueueStore.PHASE_RECEIPT, row.roundNo(),
                        attemptNo, portDeliveryId, now, now.plus(properties.getReceipt().getPollInterval()));
            });
        } else {
            afterChannelFailure(row, lease, attemptNo, key, JdbcNotifyAttemptStore.KIND_SEND,
                    result.failureReason(), portDeliveryId);
        }
    }

    /** 调用出错：这一条没有发出去。能重试的用同一个幂等键再发。 */
    private void afterError(JdbcNotifySendQueueStore.Row row, LocalDateTime lease, int attemptNo, String key,
            String failureCode, boolean retryable) {
        if (!retryable || attemptNo >= properties.getRetry().getMaxAttempts()) {
            finish(row, lease, attemptNo, key, JdbcNotifyAttemptStore.KIND_SEND, OUTCOME_ERROR,
                    JdbcNotifyDeliveryStore.STATUS_FAILED, failureCode, row.portDeliveryId());
            return;
        }
        retry(row, lease, attemptNo, key, JdbcNotifyAttemptStore.KIND_SEND, OUTCOME_ERROR, failureCode,
                row.roundNo(), row.portDeliveryId());
    }

    /** 通道明确给出了发送失败。 */
    private void afterChannelFailure(JdbcNotifySendQueueStore.Row row, LocalDateTime lease, int attemptNo, String key,
            String kind, DeliveryFailureReason reason, String portDeliveryId) {
        DeliveryFailureReason actual = reason == null ? DeliveryFailureReason.OTHER : reason;
        boolean retryable = actual == DeliveryFailureReason.CHANNEL_REJECTED || actual == DeliveryFailureReason.OTHER;
        if (!retryable || attemptNo >= properties.getRetry().getMaxAttempts()) {
            finish(row, lease, attemptNo, key, kind, OUTCOME_FAILED, JdbcNotifyDeliveryStore.STATUS_FAILED,
                    actual.name(), portDeliveryId);
            return;
        }
        // 这一轮在通道那边已经有了结果，再用同一个幂等键只会拿回同一个失败，所以换一轮
        retry(row, lease, attemptNo, key, kind, OUTCOME_FAILED, actual.name(), row.roundNo() + 1, portDeliveryId);
    }

    private void retry(JdbcNotifySendQueueStore.Row row, LocalDateTime lease, int attemptNo, String key, String kind,
            String outcome, String failureCode, int nextRound, String portDeliveryId) {
        LocalDateTime now = NotifyTime.now(clock);
        LocalDateTime next = now.plus(properties.getRetry().backoffAfter(attemptNo));
        inTransaction(row, () -> {
            attempts.insert(attempt(row, kind, attemptNo, key, outcome, failureCode, true, now));
            deliveries.update(row.enterpriseId(), row.eventDate(), row.deliveryId(),
                    JdbcNotifyDeliveryStore.STATUS_PENDING, attemptNo, failureCode, portDeliveryId, now, null);
            return queue.save(row.deliveryId(), lease, JdbcNotifySendQueueStore.PHASE_SEND, nextRound, attemptNo,
                    portDeliveryId, null, next);
        });
    }

    /** 有了最终结果：记一行尝试，改发送记录，从队列里拿掉。 */
    private void finish(JdbcNotifySendQueueStore.Row row, LocalDateTime lease, int attemptNo, String key, String kind,
            String outcome, String status, String failureCode, String portDeliveryId) {
        LocalDateTime now = NotifyTime.now(clock);
        inTransaction(row, () -> {
            attempts.insert(attempt(row, kind, attemptNo, key, outcome, failureCode, false, now));
            deliveries.update(row.enterpriseId(), row.eventDate(), row.deliveryId(), status, attemptNo, failureCode,
                    portDeliveryId, now, now);
            return queue.delete(row.deliveryId(), lease);
        });
    }

    // ---------------------------------------------------------------- 等回执

    private void checkReceipt(JdbcNotifySendQueueStore.Row row, LocalDateTime lease) {
        String key = idempotencyKey(row.deliveryId(), row.roundNo());
        Delivery result = null;
        Optional<NotificationChannelPort> channelPort = port.get();
        if (channelPort.isPresent()) {
            try {
                result = channelPort.get().queryDelivery(row.portDeliveryId());
            } catch (RuntimeException e) {
                // 这一次查不到不等于失败，过一会儿再查，直到超时
                log.warn("发送记录 {} 这一次没有查到回执：{}", row.deliveryId(), e.getClass().getSimpleName());
            }
        }
        if (result != null && result.status() == DeliveryStatus.DELIVERED) {
            finish(row, lease, row.attempts(), key, JdbcNotifyAttemptStore.KIND_RECEIPT, OUTCOME_DELIVERED,
                    JdbcNotifyDeliveryStore.STATUS_DELIVERED, "", row.portDeliveryId());
            return;
        }
        if (result != null && result.status() == DeliveryStatus.FAILED) {
            afterChannelFailure(row, lease, row.attempts(), key, JdbcNotifyAttemptStore.KIND_RECEIPT,
                    result.failureReason(), row.portDeliveryId());
            return;
        }
        LocalDateTime now = NotifyTime.now(clock);
        LocalDateTime acceptedAt = row.acceptedAt() == null ? row.createdAt() : row.acceptedAt();
        if (!now.isBefore(acceptedAt.plus(properties.getReceipt().getTimeout()))) {
            finish(row, lease, row.attempts(), key, JdbcNotifyAttemptStore.KIND_RECEIPT, OUTCOME_TIMEOUT,
                    JdbcNotifyDeliveryStore.STATUS_FAILED, FAILURE_RECEIPT_TIMEOUT, row.portDeliveryId());
            return;
        }
        // 还没有结果：只把下一次查的时间往后挪，不记尝试（不然一条等一天的发送会记上千行）
        queue.save(row.deliveryId(), lease, JdbcNotifySendQueueStore.PHASE_RECEIPT, row.roundNo(), row.attempts(),
                row.portDeliveryId(), row.acceptedAt(), now.plus(properties.getReceipt().getPollInterval()));
    }

    // ---------------------------------------------------------------- 公共

    /**
     * 给通知端口的幂等键：发送记录加轮次。同一轮里重试（调用出错）键不变，所以实例死掉后别的实例接手重发也不会发出两条。
     */
    static String idempotencyKey(long deliveryId, int roundNo) {
        return "n" + deliveryId + "r" + roundNo;
    }

    private JdbcNotifyAttemptStore.Row attempt(JdbcNotifySendQueueStore.Row row, String kind, int attemptNo,
            String key, String outcome, String failureCode, boolean willRetry, LocalDateTime at) {
        return new JdbcNotifyAttemptStore.Row(row.enterpriseId(), row.eventDate(), ids.nextId(), row.deliveryId(),
                kind, attemptNo, key, outcome, failureCode, willRetry, at);
    }

    /**
     * 记结果的几条语句放在一个事务里；最后一步改队列时发现租约已经不是自己的（处理得太久，别的实例接手了），
     * 就整个回滚：结果由接手的实例来记，不记两份。
     */
    private void inTransaction(JdbcNotifySendQueueStore.Row row, Supplier<Boolean> work) {
        bizTransaction.executeWithoutResult(status -> {
            if (!Boolean.TRUE.equals(work.get())) {
                status.setRollbackOnly();
                log.warn("发送记录 {} 处理得太久，租约已经过期，这一次的结果不记，由接手的实例处理", row.deliveryId());
            }
        });
    }
}
