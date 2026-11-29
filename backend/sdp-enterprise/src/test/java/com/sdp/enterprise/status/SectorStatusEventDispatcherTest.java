package com.sdp.enterprise.status;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 事件分发的规则：按顺序、至少一次、前一个没发成不发后一个、事务提交以后才发。
 * 发件箱用内存里的替身；真的 TiDB 上的行为在 SectorStatusServiceIT 里测。
 */
class SectorStatusEventDispatcherTest {

    private static final long A = 9_530_001L;
    private static final long B = 9_530_002L;

    private final MemoryStore store = new MemoryStore();
    private final List<String> delivered = new ArrayList<>();
    private final List<SectorStatusListener> listeners = new ArrayList<>();
    private final TransactionTemplate transaction = new TransactionTemplate(new NoResourceTransactionManager());
    private SectorStatusEventDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        listeners.add(event -> delivered.add(event.enterpriseId() + "#" + event.statusVersion()));
        dispatcher = new SectorStatusEventDispatcher(store, () -> listeners, transaction, Duration.ofSeconds(60));
    }

    @Test
    void 一家企业的事件按版本号从小到大交付_交付完标成已发出() {
        store.add(A, 3);
        store.add(A, 1);
        store.add(A, 2);

        assertThat(dispatcher.dispatchPending(A)).isTrue();

        assertThat(delivered).containsExactly(A + "#1", A + "#2", A + "#3");
        assertThat(store.pendingOf(A, 10)).isEmpty();
    }

    @Test
    void 已经发出的不再发() {
        store.add(A, 1);
        dispatcher.dispatchPending(A);
        delivered.clear();

        assertThat(dispatcher.dispatchPending(A)).isTrue();

        assertThat(delivered).isEmpty();
    }

    @Test
    void 订阅方抛异常_这个事件没发成_后面的也不发_下次从它开始重发() {
        store.add(A, 1);
        store.add(A, 2);
        store.add(A, 3);
        boolean[] broken = {true};
        listeners.add(event -> {
            if (broken[0] && event.statusVersion() == 2) {
                throw new IllegalStateException("订阅方处理不了");
            }
        });

        assertThat(dispatcher.dispatchPending(A)).isFalse();
        assertThat(delivered).containsExactly(A + "#1", A + "#2");
        assertThat(store.pendingOf(A, 10)).extracting(SectorStatusChangedEvent::statusVersion).containsExactly(2L, 3L);
        assertThat(store.row(A, 2).claimed).as("没发成要放开占用").isFalse();

        broken[0] = false;
        assertThat(dispatcher.dispatchPending(A)).isTrue();
        // 第 2 个事件第一个订阅方收到了两次：至少一次
        assertThat(delivered).containsExactly(A + "#1", A + "#2", A + "#2", A + "#3");
        assertThat(store.row(A, 2).attempts).isEqualTo(2);
    }

    @Test
    void 别的实例正占着的事件不碰_也不越过它发后面的() {
        store.add(A, 1);
        store.add(A, 2);
        store.row(A, 1).claimed = true;

        assertThat(dispatcher.dispatchPending(A)).isFalse();

        assertThat(delivered).isEmpty();
    }

    @Test
    void 补发把所有企业待发出的都发一遍_一家没发成不影响别家() {
        store.add(A, 1);
        store.add(B, 1);
        store.add(B, 2);
        listeners.add(event -> {
            if (event.enterpriseId() == A) {
                throw new IllegalStateException("订阅方处理不了");
            }
        });

        assertThat(dispatcher.redispatch()).isEqualTo(1);

        assertThat(delivered).containsExactly(A + "#1", B + "#1", B + "#2");
        assertThat(store.pendingOf(A, 10)).hasSize(1);
        assertThat(store.pendingOf(B, 10)).isEmpty();
    }

    @Test
    void 没有事务时马上发() {
        store.add(A, 1);

        dispatcher.dispatchAfterCommit(A);

        assertThat(delivered).containsExactly(A + "#1");
    }

    @Test
    void 在事务里要等提交以后才发() {
        transaction.executeWithoutResult(tx -> {
            store.add(A, 1);
            dispatcher.dispatchAfterCommit(A);
            assertThat(delivered).as("事务还没提交").isEmpty();
        });

        assertThat(delivered).containsExactly(A + "#1");
    }

    @Test
    void 事务回滚了不发() {
        transaction.executeWithoutResult(tx -> {
            dispatcher.dispatchAfterCommit(A);
            tx.setRollbackOnly();
        });
        // 回滚以后发件箱里本来也没有这个事件；这里放一个进去，证明不是因为没有才没发
        store.add(A, 1);

        assertThat(delivered).isEmpty();
    }

    @Test
    void 发不成不向改状态的一方抛异常() {
        store.add(A, 1);
        listeners.add(event -> {
            throw new IllegalStateException("订阅方处理不了");
        });

        dispatcher.dispatchAfterCommit(A);

        assertThat(store.pendingOf(A, 10)).hasSize(1);
    }

    // ------------------------------------------------------------ 替身

    private static final class MemoryStore implements SectorStatusEventStore {

        private static final class Row {
            private final SectorStatusChangedEvent event;
            private boolean dispatched;
            private boolean claimed;
            private int attempts;

            private Row(SectorStatusChangedEvent event) {
                this.event = event;
            }
        }

        private final TreeMap<String, Row> rows = new TreeMap<>();

        void add(long enterpriseId, long version) {
            append(new SectorStatusChangedEvent(enterpriseId * 100 + version, enterpriseId, SectorTransition.PAUSE,
                    SectorStatus.NORMAL, SectorStatus.PAUSED, version, LocalDateTime.of(2026, 11, 29, 10, 0),
                    StatusActorType.ENTERPRISE, StatusActorType.ENTERPRISE, null), null, null);
        }

        Row row(long enterpriseId, long version) {
            return rows.get(key(enterpriseId, version));
        }

        @Override
        public void append(SectorStatusChangedEvent event, Long actorUserId, String reason) {
            rows.put(key(event.enterpriseId(), event.statusVersion()), new Row(event));
        }

        @Override
        public List<SectorStatusChangedEvent> pendingOf(long enterpriseId, int limit) {
            return rows.values().stream().filter(row -> !row.dispatched && row.event.enterpriseId() == enterpriseId)
                    .map(row -> row.event).sorted(Comparator.comparingLong(SectorStatusChangedEvent::statusVersion))
                    .limit(limit).toList();
        }

        @Override
        public List<Long> enterprisesWithPending(long afterEnterpriseId, int limit) {
            return rows.values().stream().filter(row -> !row.dispatched).map(row -> row.event.enterpriseId())
                    .filter(id -> id > afterEnterpriseId).distinct().sorted().limit(limit).toList();
        }

        @Override
        public boolean claim(long enterpriseId, long statusVersion, Duration hold) {
            Row row = row(enterpriseId, statusVersion);
            if (row == null || row.dispatched || row.claimed) {
                return false;
            }
            row.claimed = true;
            row.attempts++;
            return true;
        }

        @Override
        public void markDispatched(long enterpriseId, long statusVersion) {
            Row row = row(enterpriseId, statusVersion);
            row.dispatched = true;
            row.claimed = false;
        }

        @Override
        public void release(long enterpriseId, long statusVersion) {
            row(enterpriseId, statusVersion).claimed = false;
        }

        private static String key(long enterpriseId, long version) {
            return String.format("%020d#%020d", enterpriseId, version);
        }
    }

    /** 不连任何资源的事务管理器：只为了让事务的开始、提交、回滚和提交后的回调照常发生。 */
    private static final class NoResourceTransactionManager extends AbstractPlatformTransactionManager {

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
