package com.sdp.notify.publish;

import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.notify.NotifyPayloads;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.persistence.biz.JdbcNotifyOutboxStore;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 发布通知事件：往发件箱里写一行，别的什么都不做。
 *
 * <p>写入用的是业务库的连接，所以调用方在业务库的事务里时，这一行和业务数据一起提交、一起回滚。
 * 只用 INSERT：上游查询服务、下游业务服务、数据处理服务的数据库账号对发件箱只有插入权限。
 */
public final class OutboxNotificationPublisher implements NotificationPublisher {

    /** 事情发生的日期最早可以是多少天以前。再早的不收：补发很久以前的通知没有意义，也可能已经没有对应的分区。 */
    static final int MAX_DAYS_BACK = 31;

    private final JdbcNotifyOutboxStore outbox;
    private final IdGenerator ids;
    private final Clock clock;
    private final String sourceApp;

    public OutboxNotificationPublisher(JdbcNotifyOutboxStore outbox, IdGenerator ids, Clock clock, String sourceApp) {
        this.outbox = outbox;
        this.ids = ids;
        this.clock = clock;
        this.sourceApp = sourceApp == null || sourceApp.isBlank() ? "unknown" : limit(sourceApp, 32);
    }

    @Override
    public void publish(NotificationRequest request) {
        publishAll(List.of(request));
    }

    @Override
    public void publishAll(List<NotificationRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return;
        }
        if (requests.size() > MAX_BATCH) {
            throw rejected("一批最多发布 " + MAX_BATCH + " 个通知事件");
        }
        LocalDateTime now = NotifyTime.now(clock);
        LocalDate today = now.toLocalDate();
        List<JdbcNotifyOutboxStore.Row> rows = new ArrayList<>(requests.size());
        for (NotificationRequest request : requests) {
            if (request == null) {
                throw rejected("通知事件不能为空");
            }
            LocalDate occurredOn = request.occurredOn() == null ? today : request.occurredOn();
            if (occurredOn.isAfter(today.plusDays(1)) || occurredOn.isBefore(today.minusDays(MAX_DAYS_BACK))) {
                throw rejected("事情发生的日期要在最近 " + MAX_DAYS_BACK + " 天以内");
            }
            String payload = NotifyPayloads.encode(new NotifyPayloads.Outbox(request.variables(),
                    List.copyOf(request.recipientUserIds()), request.externalMobile()));
            if (payload.length() > NotifyPayloads.MAX_PAYLOAD_LENGTH) {
                throw rejected("通知内容太长");
            }
            rows.add(new JdbcNotifyOutboxStore.Row(ids.nextId(), request.enterpriseKey(), request.event().code(),
                    occurredOn, request.dedupKey(), payload, sourceApp, 0, now, now));
        }
        outbox.insertAll(rows);
    }

    private static BizException rejected(String problem) {
        return new BizException(NotifyErrorCode.PUBLISH_REJECTED, NotifyErrorCode.PUBLISH_REJECTED.message(),
                new IllegalArgumentException(problem));
    }

    private static String limit(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
