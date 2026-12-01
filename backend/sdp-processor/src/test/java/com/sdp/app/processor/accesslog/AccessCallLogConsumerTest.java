package com.sdp.app.processor.accesslog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessCallLogWriter;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCallLogCodec;
import com.sdp.common.mq.MqConsumer;
import com.sdp.common.mq.MqDelivery;
import com.sdp.common.mq.MqException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;

/**
 * 调用记录落库的处理顺序：写完才提交、重复的跳过、读不懂的丢掉、库写不进去不提交。
 * 消息队列和库都是替身；真的走一遍见 {@link AccessCallLogConsumerIT}。
 */
class AccessCallLogConsumerTest {

    /** 消息队列的替身：没提交就再取，取到的还是那一批。 */
    private static class FakeQueue implements MqConsumer {
        private final List<MqDelivery> pending = new ArrayList<>();
        private int commits;
        private boolean broken;

        void add(byte[] body) {
            pending.add(new MqDelivery("T", "m" + pending.size(), null, null, Map.of(), body, "b", "a", 0,
                    pending.size()));
        }

        @Override
        public List<MqDelivery> poll(String topic, String group, int maxMessages, Duration idleWait) {
            if (broken) {
                throw new MqException("连不上");
            }
            return List.copyOf(pending.subList(0, Math.min(maxMessages, pending.size())));
        }

        @Override
        public void commit(String group, List<MqDelivery> batch) {
            pending.removeAll(batch);
            commits++;
        }
    }

    /** 库的替身：主键是调用标识，整批写到一半遇到重复的就报错，前面的已经留下了（和分事务提交一个效果）。 */
    private static final class FakeWriter extends AccessCallLogWriter {
        private final Set<Long> rows = new TreeSet<>();
        private boolean down;
        private int calls;

        FakeWriter() {
            super(null, Clock.systemUTC());
        }

        @Override
        public void write(List<AccessCallRecord> records) {
            calls++;
            if (down) {
                throw new DataAccessResourceFailureException("库不可用");
            }
            for (AccessCallRecord record : records) {
                if (!rows.add(record.callId())) {
                    throw new DuplicateKeyException("重复 " + record.callId());
                }
            }
        }
    }

    private final FakeQueue queue = new FakeQueue();
    private final FakeWriter writer = new FakeWriter();
    private final AccessCallLogConsumer consumer =
            new AccessCallLogConsumer(queue, writer, new AccessCallLogConsumerProperties(), null);

    private static AccessCallRecord record(long callId) {
        return new AccessCallRecord(callId, 9_636_001L, AccessEnv.PROD, 7L, "ERP", LocalDateTime.of(2026, 12, 1, 10, 0),
                "GET /ping", null, null, 200, 0, "成功", List.of(), 3, "req-" + callId);
    }

    private static byte[] message(long... callIds) {
        List<AccessCallRecord> records = new ArrayList<>();
        for (long callId : callIds) {
            records.add(record(callId));
        }
        return AccessCallLogCodec.encode(records);
    }

    @Test
    void 取到的消息_里面的记录都写进库_然后才提交() {
        queue.add(message(1, 2));
        queue.add(message(3));

        assertThat(consumer.drainOnce()).isEqualTo(2);

        assertThat(writer.rows).containsExactly(1L, 2L, 3L);
        assertThat(writer.calls).as("一批消息合成一次写").isEqualTo(1);
        assertThat(queue.commits).isEqualTo(1);
        assertThat(queue.pending).isEmpty();
        assertThat(consumer.written()).isEqualTo(3);
    }

    @Test
    void 没有消息_不写库_不提交() {
        assertThat(consumer.drainOnce()).isZero();
        assertThat(writer.calls).isZero();
        assertThat(queue.commits).isZero();
    }

    @Test
    void 库写不进去_不提交_下次取到的还是这一批_库好了就写进去() {
        queue.add(message(1, 2));
        writer.down = true;

        assertThatThrownBy(consumer::drainOnce).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(queue.commits).isZero();
        assertThat(queue.pending).hasSize(1);
        assertThat(consumer.written()).isZero();

        writer.down = false;
        assertThat(consumer.drainOnce()).isEqualTo(1);
        assertThat(writer.rows).containsExactly(1L, 2L);
        assertThat(queue.pending).isEmpty();
    }

    @Test
    void 重复投递_已经在库里的跳过_没写过的补上_不报错() {
        writer.rows.add(2L);
        queue.add(message(1, 2, 3));

        assertThat(consumer.drainOnce()).isEqualTo(1);

        assertThat(writer.rows).containsExactly(1L, 2L, 3L);
        // 1 是整批写到一半时留下的，逐条写的时候它和 2 一样算“已经在库里”；计数只是给人看的大概数，库里的行是准的
        assertThat(consumer.written()).isEqualTo(1);
        assertThat(consumer.duplicates()).isEqualTo(2);
        assertThat(queue.pending).isEmpty();
    }

    @Test
    void 同一批消息原样再来一遍_库里还是一份() {
        queue.add(message(1, 2));
        consumer.drainOnce();
        queue.add(message(1, 2));

        consumer.drainOnce();

        assertThat(writer.rows).containsExactly(1L, 2L);
        assertThat(consumer.written()).isEqualTo(2);
        assertThat(consumer.duplicates()).isEqualTo(2);
    }

    @Test
    void 读不懂的消息丢掉并计数_不堵住同一批里别的消息() {
        queue.add("不是调用记录".getBytes(StandardCharsets.UTF_8));
        queue.add(message(5));
        queue.add("{\"v\":99,\"records\":[]}".getBytes(StandardCharsets.UTF_8));

        assertThat(consumer.drainOnce()).isEqualTo(3);

        assertThat(writer.rows).containsExactly(5L);
        assertThat(consumer.dropped()).isEqualTo(2);
        assertThat(queue.pending).isEmpty();
    }

    @Test
    void 逐条写的时候库又不可用了_不提交() {
        writer.rows.add(1L);
        queue.add(message(1, 2));
        AccessCallLogWriter flaky = new AccessCallLogWriter(null, Clock.systemUTC()) {
            private int calls;

            @Override
            public void write(List<AccessCallRecord> records) {
                calls++;
                if (calls == 1) {
                    throw new DuplicateKeyException("重复");
                }
                throw new DataAccessResourceFailureException("库不可用");
            }
        };
        AccessCallLogConsumer flakyConsumer =
                new AccessCallLogConsumer(queue, flaky, new AccessCallLogConsumerProperties(), null);

        assertThatThrownBy(flakyConsumer::drainOnce).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(queue.commits).isZero();
        assertThat(queue.pending).hasSize(1);
    }

    @Test
    void 消息队列取不到_抛给循环去等_不写库() {
        queue.broken = true;
        assertThatThrownBy(consumer::drainOnce).isInstanceOf(MqException.class);
        assertThat(writer.calls).isZero();
    }

    @Test
    void 没配消息队列或者关掉了_不启动() {
        AccessCallLogConsumer none =
                new AccessCallLogConsumer(null, writer, new AccessCallLogConsumerProperties(), null);
        none.start();
        assertThat(none.isRunning()).isFalse();

        AccessCallLogConsumerProperties off = new AccessCallLogConsumerProperties();
        off.setEnabled(false);
        AccessCallLogConsumer disabled = new AccessCallLogConsumer(queue, writer, off, null);
        disabled.start();
        assertThat(disabled.isRunning()).isFalse();
    }

    @Test
    void 循环_出了错等一会儿接着来_停得下来() throws Exception {
        AccessCallLogConsumerProperties fast = new AccessCallLogConsumerProperties();
        fast.setErrorBackoff(Duration.ofMillis(10));
        fast.setIdleWait(Duration.ofMillis(10));
        FakeQueue slow = new FakeQueue() {
            @Override
            public synchronized List<MqDelivery> poll(String topic, String group, int maxMessages, Duration idleWait) {
                List<MqDelivery> batch = super.poll(topic, group, maxMessages, idleWait);
                if (batch.isEmpty()) {
                    try {
                        Thread.sleep(5);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                return batch;
            }

            @Override
            public synchronized void commit(String group, List<MqDelivery> batch) {
                super.commit(group, batch);
            }
        };
        writer.down = true;
        synchronized (slow) {
            slow.add(message(1));
        }
        AccessCallLogConsumer looping = new AccessCallLogConsumer(slow, writer, fast, null);
        looping.start();
        try {
            assertThat(looping.isRunning()).isTrue();
            Thread.sleep(100);
            assertThat(writer.rows).as("库不可用的时候什么都没写").isEmpty();
            writer.down = false;
            long deadline = System.currentTimeMillis() + 5_000;
            while (writer.rows.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
            assertThat(writer.rows).containsExactly(1L);
        } finally {
            looping.stop();
        }
        assertThat(looping.isRunning()).isFalse();
    }

    @Test
    void 一次取几条消息_配置超出范围_启动时就报错() {
        AccessCallLogConsumerProperties bad = new AccessCallLogConsumerProperties();
        bad.setMaxMessages(33);
        assertThatThrownBy(() -> new AccessCallLogConsumer(queue, writer, bad, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("max-messages");
    }
}
