package com.sdp.app.gateway.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCallLogCodec;
import com.sdp.common.mq.MqException;
import com.sdp.common.mq.MqMessage;
import com.sdp.common.mq.MqProducer;
import com.sdp.common.mq.MqSendReceipt;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/**
 * 调用记录攒批发消息队列：攒批、到时间就发、队列满了丢、发不出去丢、都不拖住交记录的线程。
 * 消息队列用的是内存里的替身；连真的消息队列一直写到库里的是 AccessCallLogPipelineIT。
 */
class MqCallLogSinkTest {

    private static final String TOPIC = "IT_GW_UNIT_CALL_LOG";

    /** 内存里的消息队列：可以让它卡住、让它报错。 */
    private static final class FakeProducer implements MqProducer {

        final List<MqMessage> sent = new CopyOnWriteArrayList<>();
        final CountDownLatch release = new CountDownLatch(1);
        volatile boolean blocked;
        volatile boolean failing;

        @Override
        public MqSendReceipt send(MqMessage message, String orderKey) {
            if (blocked) {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (failing) {
                throw new MqException("消息队列连不上（测试里假装的）");
            }
            sent.add(message);
            return new MqSendReceipt("id-" + sent.size(), "broker-a", 0, sent.size());
        }

        List<AccessCallRecord> records() {
            List<AccessCallRecord> all = new ArrayList<>();
            sent.forEach(message -> all.addAll(AccessCallLogCodec.decode(message.body())));
            return all;
        }
    }

    private final FakeProducer producer = new FakeProducer();
    private final GatewayMeter meter = new GatewayMeter(null);

    private static AccessCallRecord record(long callId) {
        return new AccessCallRecord(callId, 9_635_020L, AccessEnv.PROD, 7L, "ERP-NC",
                LocalDateTime.of(2026, 12, 1, 10, 0, 0), "GET /ping", null, null, 200, 0, "成功", List.of(), 3,
                "req-" + callId);
    }

    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("等了五秒还没有：" + what).isLessThan(deadline);
            Thread.sleep(5);
        }
    }

    @Test
    void 攒够一批就发_一条消息装一批_内容原样() throws Exception {
        try (MqCallLogSink sink = new MqCallLogSink(producer, TOPIC, 1000, 50, Duration.ofSeconds(30), meter)) {
            for (int i = 1; i <= 120; i++) {
                sink.accept(record(i));
            }
            await("前两批发出去", () -> producer.sent.size() >= 2);
            assertThat(producer.sent).as("第三批没攒满，也没到时间，还不发").hasSize(2);
            assertThat(producer.sent).allSatisfy(message -> {
                assertThat(message.topic()).isEqualTo(TOPIC);
                assertThat(AccessCallLogCodec.decode(message.body())).hasSize(50);
            });
        }
        // 关闭时把剩下的发完
        assertThat(producer.records()).extracting(AccessCallRecord::callId)
                .containsExactlyElementsOf(LongStream.rangeClosed(1, 120).boxed().toList());
        assertThat(producer.records().get(0)).isEqualTo(record(1));
        assertThat(meter.callLogSent()).isEqualTo(120);
        assertThat(meter.callLogDropped()).isZero();
    }

    @Test
    void 攒不满一批_到时间也发() throws Exception {
        try (MqCallLogSink sink = new MqCallLogSink(producer, TOPIC, 1000, 500, Duration.ofMillis(50), meter)) {
            sink.accept(record(1));
            sink.accept(record(2));
            await("到时间发出去", () -> producer.records().size() == 2);
        }
    }

    @Test
    void 消息队列卡住时_交记录的线程不等_队列满了以后的直接丢_丢了多少记着() throws Exception {
        producer.blocked = true;
        try (MqCallLogSink sink = new MqCallLogSink(producer, TOPIC, 100, 10, Duration.ofMillis(10), meter)) {
            long start = System.nanoTime();
            for (int i = 1; i <= 5000; i++) {
                sink.accept(record(i));
            }
            long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

            assertThat(elapsedMillis).as("五千次交记录一共用的毫秒数").isLessThan(1000);
            // 发送线程手上最多拿着一批（10 条），队列里最多 100 条，其余的都丢了
            assertThat(meter.callLogDropped()).isBetween(4890L, 4900L);
            producer.blocked = false;
            producer.release.countDown();
        }
        assertThat(producer.records().size() + meter.callLogDropped()).as("每一条不是发了就是记了丢").isEqualTo(5000);
    }

    @Test
    void 消息队列发不出去_这一批丢掉并计数_不重试_后面的照常发() throws Exception {
        producer.failing = true;
        try (MqCallLogSink sink = new MqCallLogSink(producer, TOPIC, 1000, 10, Duration.ofMillis(20), meter)) {
            for (int i = 1; i <= 10; i++) {
                sink.accept(record(i));
            }
            await("第一批丢掉", () -> meter.callLogDropped() == 10);
            producer.failing = false;
            sink.accept(record(11));
            await("后面的照常发", () -> producer.records().size() == 1);
        }
        assertThat(producer.records()).extracting(AccessCallRecord::callId).containsExactly(11L);
        assertThat(meter.callLogDropped()).isEqualTo(10);
    }

    @Test
    void 关闭以后再交的记录直接丢() {
        MqCallLogSink sink = new MqCallLogSink(producer, TOPIC, 1000, 10, Duration.ofMillis(20), meter);
        sink.close();

        sink.accept(record(1));

        assertThat(meter.callLogDropped()).isEqualTo(1);
        assertThat(producer.sent).isEmpty();
    }
}
