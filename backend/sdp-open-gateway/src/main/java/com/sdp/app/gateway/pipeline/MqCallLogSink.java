package com.sdp.app.gateway.pipeline;

import com.sdp.access.AccessCallRecord;
import com.sdp.access.gateway.AccessCallLogCodec;
import com.sdp.common.mq.MqMessage;
import com.sdp.common.mq.MqProducer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 调用记录的去向：先放进内存里一个有上限的队列，后台一个线程攒成批发到消息队列，数据处理服务收下来写调用日志表。
 *
 * <p>受理的线程只做“往队列里放一下”：队列满了直接丢。消息队列发不出去也丢，不重试、不落盘。
 * 丢了多少条都记在 {@link GatewayMeter} 里。所以调用日志可能缺（网关进程挂掉时队列里的也没了），
 * 它是给人排查问题用的，不是对账的依据。
 */
public final class MqCallLogSink implements CallLogSink, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(MqCallLogSink.class);
    private static final long WARN_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);
    private static final long CLOSE_WAIT_MILLIS = 3_000;

    private final MqProducer producer;
    private final String topic;
    private final int batchSize;
    private final long flushIntervalNanos;
    private final GatewayMeter meter;
    private final BlockingQueue<AccessCallRecord> queue;
    private final Thread worker;
    private volatile boolean closed;
    private long lastWarnNanos = System.nanoTime() - WARN_INTERVAL_NANOS;

    public MqCallLogSink(MqProducer producer, String topic, int queueCapacity, int batchSize, Duration flushInterval,
            GatewayMeter meter) {
        this.producer = producer;
        this.topic = topic;
        this.batchSize = Math.max(1, batchSize);
        this.flushIntervalNanos = Math.max(1, flushInterval.toNanos());
        this.meter = meter;
        this.queue = new ArrayBlockingQueue<>(Math.max(1, queueCapacity));
        this.worker = new Thread(this::run, "gateway-call-log");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    @Override
    public void accept(AccessCallRecord record) {
        if (closed || !queue.offer(record)) {
            meter.callLogDropped(1);
        }
    }

    private void run() {
        List<AccessCallRecord> batch = new ArrayList<>(batchSize);
        while (true) {
            try {
                long deadline = System.nanoTime() + flushIntervalNanos;
                while (batch.size() < batchSize) {
                    long wait = deadline - System.nanoTime();
                    if (wait <= 0) {
                        break;
                    }
                    AccessCallRecord record = queue.poll(wait, TimeUnit.NANOSECONDS);
                    if (record == null) {
                        break;
                    }
                    batch.add(record);
                    queue.drainTo(batch, batchSize - batch.size());
                }
            } catch (InterruptedException e) {
                // 关闭时被打断：把手上的和队列里剩下的发完再走
                queue.drainTo(batch);
                for (int from = 0; from < batch.size(); from += batchSize) {
                    send(batch.subList(from, Math.min(batch.size(), from + batchSize)));
                }
                return;
            }
            if (!batch.isEmpty()) {
                send(batch);
                batch.clear();
            }
        }
    }

    private void send(List<AccessCallRecord> batch) {
        try {
            // 同一家企业的记录不要求先后，不用保序的键
            producer.send(MqMessage.of(topic, String.valueOf(batch.get(0).callId()), AccessCallLogCodec.encode(batch)),
                    null);
            meter.callLogSent(batch.size());
        } catch (RuntimeException e) {
            meter.callLogDropped(batch.size());
            long now = System.nanoTime();
            if (now - lastWarnNanos >= WARN_INTERVAL_NANOS) {
                lastWarnNanos = now;
                log.warn("调用记录发不到消息队列，丢弃（到现在一共丢了 {} 条）：{}", meter.callLogDropped(), e.getMessage());
            }
        }
    }

    @Override
    public void close() {
        closed = true;
        worker.interrupt();
        try {
            worker.join(CLOSE_WAIT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
