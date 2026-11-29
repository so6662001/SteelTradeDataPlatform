package com.sdp.testsupport.notify;

import com.sdp.common.error.BizException;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.common.notify.NotifyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 放在内存里的通知发布器，给测试用：业务代码发布了哪些通知，测试直接看 {@link #published()}，不往通知的表里写。
 *
 * <p>和正式的发布器一样跟着业务事务走：在事务里发布的，事务提交了才算发布出去，回滚了就没有；
 * 不在事务里发布的马上算。一批超过上限同样拒绝。正式的发布器按幂等键去重是在投递的时候，
 * 这里不去重，同一件事发布了两次就有两条，测试要看“只发布了一次”时直接数。
 */
public final class InMemoryNotificationPublisher implements NotificationPublisher {

    private final List<NotificationRequest> published = new CopyOnWriteArrayList<>();

    @Override
    public void publish(NotificationRequest request) {
        publishAll(List.of(request));
    }

    @Override
    public void publishAll(List<NotificationRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return;
        }
        if (requests.size() > MAX_BATCH || requests.stream().anyMatch(Objects::isNull)) {
            throw new BizException(NotifyErrorCode.PUBLISH_REJECTED);
        }
        List<NotificationRequest> batch = new ArrayList<>(requests);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    published.addAll(batch);
                }
            });
        } else {
            published.addAll(batch);
        }
    }

    /** 到现在为止发布出去的全部通知，按发布的先后。 */
    public List<NotificationRequest> published() {
        return List.copyOf(published);
    }

    /** 某一个事件的。 */
    public List<NotificationRequest> of(NotifyEvent event) {
        return published.stream().filter(request -> request.event() == event).toList();
    }

    public void clear() {
        published.clear();
    }
}
