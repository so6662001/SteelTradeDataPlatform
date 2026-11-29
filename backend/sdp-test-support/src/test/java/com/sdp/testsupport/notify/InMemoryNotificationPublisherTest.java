package com.sdp.testsupport.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.common.notify.NotifyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class InMemoryNotificationPublisherTest {

    private final InMemoryNotificationPublisher publisher = new InMemoryNotificationPublisher();

    private static NotificationRequest review(String dedupKey) {
        return NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).enterprise(9_500_201L)
                .dedupKey(dedupKey).variable("result", "通过").build();
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void 不在事务里发布的_马上看得到() {
        publisher.publish(review("a"));
        publisher.publishAll(List.of(review("b"), NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW)
                .dedupKey("c").variable("item", "准入").build()));

        assertThat(publisher.published()).extracting(NotificationRequest::dedupKey).containsExactly("a", "b", "c");
        assertThat(publisher.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);
        publisher.clear();
        assertThat(publisher.published()).isEmpty();
    }

    @Test
    void 在事务里发布的_提交了才算_回滚了就没有() {
        TransactionSynchronizationManager.initSynchronization();
        publisher.publish(review("committed"));
        assertThat(publisher.published()).as("事务还没有提交").isEmpty();
        List<TransactionSynchronization> pending = TransactionSynchronizationManager.getSynchronizations();
        TransactionSynchronizationManager.clearSynchronization();
        pending.forEach(TransactionSynchronization::afterCommit);
        assertThat(publisher.published()).extracting(NotificationRequest::dedupKey).containsExactly("committed");

        TransactionSynchronizationManager.initSynchronization();
        publisher.publish(review("rolled-back"));
        // 回滚：登记的同步不会收到 afterCommit
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        TransactionSynchronizationManager.clearSynchronization();
        assertThat(publisher.published()).extracting(NotificationRequest::dedupKey).containsExactly("committed");
    }

    @Test
    void 一批超过上限_里面有空的_和正式的发布器一样拒绝() {
        List<NotificationRequest> tooMany = new ArrayList<>();
        for (int i = 0; i <= NotificationPublisher.MAX_BATCH; i++) {
            tooMany.add(review("k" + i));
        }
        for (List<NotificationRequest> bad : List.of(tooMany, Arrays.asList(review("x"), null))) {
            assertThatThrownBy(() -> publisher.publishAll(bad)).isInstanceOfSatisfying(BizException.class,
                    e -> assertThat(e.errorCode()).isEqualTo(NotifyErrorCode.PUBLISH_REJECTED));
        }
        publisher.publishAll(List.of());
        publisher.publishAll(null);
        assertThat(publisher.published()).isEmpty();
    }
}
