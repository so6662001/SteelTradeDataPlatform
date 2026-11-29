package com.sdp.notify.dispatch;

import com.sdp.common.context.PortalSide;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.notify.NotifyContentRules;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyChannel;
import com.sdp.notify.NotifyPayloads;
import com.sdp.notify.NotifyProperties;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.persistence.biz.JdbcNotifyDeliveryStore;
import com.sdp.notify.persistence.biz.JdbcNotifyEventStore;
import com.sdp.notify.persistence.biz.JdbcNotifyInboxStore;
import com.sdp.notify.persistence.biz.JdbcNotifyOutboxStore;
import com.sdp.notify.persistence.biz.JdbcNotifySendQueueStore;
import com.sdp.notify.persistence.biz.JdbcNotifyTemplateStore;
import com.sdp.notify.template.ChannelSetting;
import com.sdp.notify.template.NotifyTemplates;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 投递：把发件箱里到期的通知事件分给接收人。只在业务后台跑。
 *
 * <p>一个事件的投递是一个业务库事务：删掉发件箱的行、写事件记录、写发送记录、写站内信、把外部通道要发的放进发送队列。
 * 要么都成，要么都不成。
 *
 * <p><b>不重复：</b>
 * <ul>
 *   <li>多个实例同时拿到同一行：事务里第一步是删发件箱的行，只有一个实例删得到，别的实例放弃；</li>
 *   <li>同一件事发布了多次（幂等键相同）：事件记录上有唯一键，第二次写不进去，整个事务回滚，
 *       然后把这一行多余的发件箱记录删掉，不发第二遍。</li>
 * </ul>
 *
 * <p><b>不丢：</b>投递出了错，发件箱的行还在，过一会儿再试（等的时间随次数加长）。试了很多次还不行的标成 DEAD 留在表里，
 * 并打错误日志；查不了账号目录不算在次数里，一直等到查得了。
 */
public final class NotifyDispatcher {

    /** 投递的结果。 */
    public enum Result {
        /** 分给了接收人 */
        DISPATCHED,
        /** 没有找到接收人，只留了事件记录 */
        NO_RECIPIENT,
        /** 同一件事已经投递过，这一次什么都没发 */
        DUPLICATE,
        /** 别的实例已经处理了 */
        TAKEN,
        /** 这一次没成，过一会儿再试 */
        RETRY_LATER,
        /** 不再自动重试 */
        DEAD
    }

    static final String OUTCOME_NO_CHANNEL = "NO_CHANNEL";

    private static final Logger log = LoggerFactory.getLogger(NotifyDispatcher.class);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(30);
    private static final int MAX_ERROR_LENGTH = 200;

    private final JdbcNotifyOutboxStore outbox;
    private final JdbcNotifyEventStore events;
    private final JdbcNotifyDeliveryStore deliveries;
    private final JdbcNotifyInboxStore inbox;
    private final JdbcNotifySendQueueStore queue;
    private final JdbcNotifyTemplateStore templates;
    private final RecipientResolver recipients;
    private final IdGenerator ids;
    private final TransactionTemplate bizTransaction;
    private final Clock clock;
    private final NotifyProperties properties;

    public NotifyDispatcher(JdbcNotifyOutboxStore outbox, JdbcNotifyEventStore events,
            JdbcNotifyDeliveryStore deliveries, JdbcNotifyInboxStore inbox, JdbcNotifySendQueueStore queue,
            JdbcNotifyTemplateStore templates, RecipientResolver recipients, IdGenerator ids,
            TransactionTemplate bizTransaction, Clock clock, NotifyProperties properties) {
        this.outbox = outbox;
        this.events = events;
        this.deliveries = deliveries;
        this.inbox = inbox;
        this.queue = queue;
        this.templates = templates;
        this.recipients = recipients;
        this.ids = ids;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
        this.properties = properties;
    }

    /**
     * 处理一批到期的事件。
     *
     * @return 这一批拿到了多少行；等于一批的上限说明可能还有
     */
    public int runOnce() {
        List<JdbcNotifyOutboxStore.Row> due = outbox.findDue(NotifyTime.now(clock),
                properties.getDispatcher().getBatchSize());
        if (due.isEmpty()) {
            return 0;
        }
        Map<String, JdbcNotifyTemplateStore.Row> customized = NotifyTemplates.index(templates.findAll());
        for (JdbcNotifyOutboxStore.Row row : due) {
            dispatch(row, customized);
        }
        return due.size();
    }

    /** 投递一行。不抛异常：出了错记在发件箱的行上。 */
    Result dispatch(JdbcNotifyOutboxStore.Row row, Map<String, JdbcNotifyTemplateStore.Row> customized) {
        try {
            Plan plan = plan(row, customized);
            Boolean written = bizTransaction.execute(status -> {
                if (!outbox.delete(row.outboxId())) {
                    return false;
                }
                events.insert(plan.event());
                deliveries.insertAll(plan.deliveries());
                inbox.insertAll(plan.messages());
                queue.insertAll(plan.queued());
                return true;
            });
            if (!Boolean.TRUE.equals(written)) {
                return Result.TAKEN;
            }
            return plan.event().recipientCount() == 0 ? Result.NO_RECIPIENT : Result.DISPATCHED;
        } catch (DuplicateKeyException e) {
            return afterDuplicate(row, e);
        } catch (RecipientDirectoryUnavailableException e) {
            log.warn("通知事件 {}（发件箱 {}）暂时找不了接收人，稍后再试：{}", row.eventCode(), row.outboxId(),
                    e.getMessage());
            // 次数不加：这不是事件的问题，不能因为货袋子那边断了一阵就把事件放弃掉
            outbox.reschedule(row.outboxId(), row.attempts(),
                    NotifyTime.now(clock).plus(capped(properties.getDispatcher().getRetryBackoff().multipliedBy(4))),
                    "DIRECTORY_UNAVAILABLE");
            return Result.RETRY_LATER;
        } catch (UndeliverableException e) {
            log.error("通知事件 {}（发件箱 {}）的内容不合规，不投递：{}", row.eventCode(), row.outboxId(),
                    e.getMessage());
            outbox.markDead(row.outboxId(), row.attempts() + 1, limit(e.getMessage()));
            return Result.DEAD;
        } catch (RuntimeException e) {
            return afterFailure(row, e);
        }
    }

    /** 事务外面先把要写的东西都算好：找接收人要调外部接口，不放在事务里。 */
    private Plan plan(JdbcNotifyOutboxStore.Row row, Map<String, JdbcNotifyTemplateStore.Row> customized) {
        // 不认识的事件编码按普通的出错处理（会重试）：滚动发布时，新版本的应用可能先发布了旧版本还不认识的事件
        NotifyEvent event = NotifyEvent.fromCode(row.eventCode())
                .orElseThrow(() -> new IllegalStateException("不认识的通知事件编码"));
        NotifyPayloads.Outbox payload = NotifyPayloads.decodeOutbox(row.payload());
        // 发布时检查过一遍；这里再查，是因为发件箱对别的应用开了插入权限，不能假定每一行都是从发布接口进来的
        Optional<String> problem = NotifyContentRules.checkVariables(event, payload.variables());
        if (problem.isPresent()) {
            throw new UndeliverableException("VARIABLES_REJECTED");
        }
        if (payload.mobile() != null && !payload.mobile().matches("1[0-9]{10}")) {
            throw new UndeliverableException("MOBILE_REJECTED");
        }
        List<Recipient> found = recipients.resolve(event, row.enterpriseId(), payload);
        if (found.size() > properties.getDispatcher().getMaxRecipients()) {
            throw new UndeliverableException("TOO_MANY_RECIPIENTS");
        }

        LocalDateTime now = NotifyTime.now(clock);
        long eventId = ids.nextId();
        List<JdbcNotifyDeliveryStore.Row> deliveryRows = new ArrayList<>();
        List<JdbcNotifyInboxStore.Row> messages = new ArrayList<>();
        List<JdbcNotifySendQueueStore.Row> queued = new ArrayList<>();
        String side = event.side().name();

        for (NotifyChannel channel : NotifyChannel.values()) {
            if (!NotifyTemplates.applicable(event, channel)) {
                continue;
            }
            ChannelSetting setting = NotifyTemplates.effective(event, channel,
                    customized.get(NotifyTemplates.key(event.code(), channel.name())));
            if (!setting.enabled()) {
                continue;
            }
            if (channel == NotifyChannel.INBOX) {
                String title = clip(NotifyContentRules.render(setting.title(), payload.variables()),
                        NotifyContentRules.MAX_TITLE_LENGTH);
                String body = clip(NotifyContentRules.render(setting.body(), payload.variables()),
                        NotifyContentRules.MAX_BODY_LENGTH);
                // 模板和变量各自都检查过；拼起来以后再看一遍，拼出了“数字加单位”的不发
                if (NotifyContentRules.looksLikeFigure(title) || NotifyContentRules.looksLikeFigure(body)) {
                    throw new UndeliverableException("RENDERED_CONTENT_REJECTED");
                }
                for (Recipient recipient : found) {
                    deliveryRows.add(new JdbcNotifyDeliveryStore.Row(row.enterpriseId(), row.occurredOn(),
                            ids.nextId(), eventId, event.code(), channel.name(),
                            JdbcNotifyDeliveryStore.RECIPIENT_USER, recipient.userId(), side, recipient.masked(),
                            JdbcNotifyDeliveryStore.STATUS_DELIVERED, 1, "", "", now, now, now));
                    messages.add(new JdbcNotifyInboxStore.Row(row.enterpriseId(), now.toLocalDate(), ids.nextId(),
                            recipient.userId(), side, event.code(), eventId, event.level().name(), title, body,
                            event.page(), false, null, now));
                }
            } else {
                for (Recipient recipient : found) {
                    long deliveryId = ids.nextId();
                    deliveryRows.add(new JdbcNotifyDeliveryStore.Row(row.enterpriseId(), row.occurredOn(),
                            deliveryId, eventId, event.code(), channel.name(),
                            recipient.registered() ? JdbcNotifyDeliveryStore.RECIPIENT_USER
                                    : JdbcNotifyDeliveryStore.RECIPIENT_EXTERNAL_MOBILE,
                            recipient.userId(), recipient.registered() ? side : "", recipient.masked(),
                            JdbcNotifyDeliveryStore.STATUS_PENDING, 0, "", "", now, now, null));
                    String sendPayload = NotifyPayloads.encode(new NotifyPayloads.Send(
                            setting.channelTemplateCode(), payload.variables(), recipient.userId(),
                            recipient.mobile()));
                    queued.add(new JdbcNotifySendQueueStore.Row(deliveryId, row.enterpriseId(), row.occurredOn(),
                            channel.name(), JdbcNotifySendQueueStore.PHASE_SEND, 1, 0, sendPayload, "", null, now,
                            now));
                }
            }
        }

        String outcome;
        if (found.isEmpty()) {
            outcome = JdbcNotifyEventStore.OUTCOME_NO_RECIPIENT;
        } else if (deliveryRows.isEmpty()) {
            outcome = OUTCOME_NO_CHANNEL;
        } else {
            outcome = JdbcNotifyEventStore.OUTCOME_DISPATCHED;
        }
        if (found.isEmpty() && event.side() != PortalSide.PLATFORM) {
            log.info("通知事件 {}（企业 {}）没有找到接收人", event.code(), row.enterpriseId());
        } else if (found.isEmpty()) {
            log.warn("给平台人员的通知事件 {} 没有找到接收人：没有人带着对应的角色", event.code());
        }
        JdbcNotifyEventStore.Row eventRow = new JdbcNotifyEventStore.Row(row.enterpriseId(), row.occurredOn(),
                eventId, event.code(), row.dedupKey(), NotifyPayloads.encode(payload.variables()), outcome,
                found.size(), row.sourceApp(), row.createdAt(), now);
        return new Plan(eventRow, deliveryRows, messages, queued);
    }

    /**
     * 唯一键冲突：只有“同一件事已经有事件记录”才算重复，这时把多余的发件箱行删掉；别的冲突按出错处理。
     */
    private Result afterDuplicate(JdbcNotifyOutboxStore.Row row, DuplicateKeyException e) {
        try {
            boolean exists = events.findByDedupKey(row.enterpriseId(), row.occurredOn(), row.eventCode(),
                    row.dedupKey()).isPresent();
            if (exists) {
                outbox.delete(row.outboxId());
                log.info("通知事件 {}（企业 {}）同一件事已经投递过，不重复发", row.eventCode(), row.enterpriseId());
                return Result.DUPLICATE;
            }
        } catch (RuntimeException lookupFailure) {
            return afterFailure(row, lookupFailure);
        }
        return afterFailure(row, e);
    }

    private Result afterFailure(JdbcNotifyOutboxStore.Row row, RuntimeException e) {
        int attempts = row.attempts() + 1;
        String error = limit(e.getClass().getSimpleName());
        try {
            if (attempts >= properties.getDispatcher().getMaxAttempts()) {
                log.error("通知事件 {}（发件箱 {}）试了 {} 次都没有投递成，不再自动重试", row.eventCode(),
                        row.outboxId(), attempts, e);
                outbox.markDead(row.outboxId(), attempts, error);
                return Result.DEAD;
            }
            log.warn("通知事件 {}（发件箱 {}）第 {} 次投递没有成，稍后再试", row.eventCode(), row.outboxId(),
                    attempts, e);
            reschedule(row, error);
        } catch (RuntimeException recordFailure) {
            // 连失败都记不下来（多半是库连不上）：行还在原处，下一轮照样会被取到
            log.error("通知事件（发件箱 {}）投递失败，失败也没有记下来", row.outboxId(), recordFailure);
        }
        return Result.RETRY_LATER;
    }

    private void reschedule(JdbcNotifyOutboxStore.Row row, String error) {
        int attempts = row.attempts() + 1;
        Duration wait = capped(properties.getDispatcher().getRetryBackoff().multipliedBy(attempts));
        outbox.reschedule(row.outboxId(), attempts, NotifyTime.now(clock).plus(wait), error);
    }

    private static Duration capped(Duration wait) {
        return wait.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : wait;
    }

    /** 变量填进去以后可能比列长：截掉多出来的，末尾用省略号表示。 */
    private static String clip(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    private static String limit(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= MAX_ERROR_LENGTH ? text : text.substring(0, MAX_ERROR_LENGTH);
    }

    private record Plan(JdbcNotifyEventStore.Row event, List<JdbcNotifyDeliveryStore.Row> deliveries,
                        List<JdbcNotifyInboxStore.Row> messages, List<JdbcNotifySendQueueStore.Row> queued) {
    }

    /** 这个事件本身有问题，再试多少次也投递不了。说明只是一个固定的原因编码，不带内容。 */
    private static final class UndeliverableException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        UndeliverableException(String reason) {
            super(reason);
        }
    }
}
