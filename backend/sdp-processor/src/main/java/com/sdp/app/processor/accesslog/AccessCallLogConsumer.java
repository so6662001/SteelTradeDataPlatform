package com.sdp.app.processor.accesslog;

import com.sdp.access.AccessCallLogWriter;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.gateway.AccessCallLogCodec;
import com.sdp.common.mq.MqConsumer;
import com.sdp.common.mq.MqDelivery;
import com.sdp.common.mq.MqException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;

/**
 * 把开放接入网关发来的调用记录写进调用日志表（OQ-184：网关对业务库只读，日志由数据处理服务替它落库）。
 *
 * <p>一条消息是网关攒的一批记录。取一批消息，全部写进库以后才提交消费位置，所以：
 * <ul>
 *   <li>库写不进去（库不可用、没有授权、没有分区）时不提交，隔一会儿原样再来，不丢；</li>
 *   <li>消息会重复投递（上次写了一半、提交之前断了）：整批写遇到主键冲突就改成逐条写，已经在库里的跳过。
 *       调用标识是网关受理时生成的，重写一遍还是它，所以不会写出两份；</li>
 *   <li>读不懂的消息（不是这个版本写的）记一条错误日志后丢掉，不让它堵住后面的。</li>
 * </ul>
 */
public class AccessCallLogConsumer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(AccessCallLogConsumer.class);
    private static final long LOG_EVERY_MILLIS = 60_000;

    private final MqConsumer consumer;
    private final AccessCallLogWriter writer;
    private final AccessCallLogConsumerProperties properties;
    private final Counter written;
    private final Counter duplicates;
    private final Counter dropped;
    private final AtomicLong writtenCount = new AtomicLong();
    private final AtomicLong duplicateCount = new AtomicLong();
    private final AtomicLong droppedCount = new AtomicLong();

    private volatile boolean running;
    private volatile Thread thread;
    private long lastProblemLogged;

    /**
     * @param consumer 没配消息队列时是 null：不收，启动时说一声
     * @param meters   可以是 null
     */
    public AccessCallLogConsumer(MqConsumer consumer, AccessCallLogWriter writer,
            AccessCallLogConsumerProperties properties, MeterRegistry meters) {
        if (properties.getMaxMessages() < 1 || properties.getMaxMessages() > 32) {
            throw new IllegalArgumentException("sdp.processor.access-log.max-messages 要在 1 到 32 之间");
        }
        this.consumer = consumer;
        this.writer = writer;
        this.properties = properties;
        this.written = meters == null ? null : meters.counter("sdp.processor.calllog.written");
        this.duplicates = meters == null ? null : meters.counter("sdp.processor.calllog.duplicate");
        this.dropped = meters == null ? null : meters.counter("sdp.processor.calllog.dropped");
    }

    /**
     * 取一批消息、写库、提交位置。
     *
     * @return 取到了几条消息
     * @throws MqException         取不到或者提交不了
     * @throws DataAccessException 写不进库（这一批没有提交，下次还会取到）
     */
    public int drainOnce() {
        List<MqDelivery> batch = consumer.poll(properties.getTopic(), properties.getGroup(),
                properties.getMaxMessages(), properties.getIdleWait());
        if (batch.isEmpty()) {
            return 0;
        }
        List<AccessCallRecord> records = new ArrayList<>();
        for (MqDelivery delivery : batch) {
            try {
                records.addAll(AccessCallLogCodec.decode(delivery.body()));
            } catch (IllegalArgumentException e) {
                count(droppedCount, dropped, 1);
                log.error("调用记录的消息读不懂，丢掉这一条：{}（{}）", delivery, e.getMessage());
            }
        }
        write(records);
        consumer.commit(properties.getGroup(), batch);
        return batch.size();
    }

    private void write(List<AccessCallRecord> records) {
        if (records.isEmpty()) {
            return;
        }
        try {
            writer.write(records);
            count(writtenCount, written, records.size());
            return;
        } catch (DuplicateKeyException e) {
            // 重复投递。整批写是分几个事务提交的，哪些已经在库里不知道，逐条来
            log.info("调用记录这一批里有已经写过的（{} 条里），改成逐条写", records.size());
        }
        for (AccessCallRecord record : records) {
            try {
                writer.write(List.of(record));
                count(writtenCount, written, 1);
            } catch (DuplicateKeyException e) {
                count(duplicateCount, duplicates, 1);
            }
        }
    }

    private static void count(AtomicLong total, Counter counter, int n) {
        total.addAndGet(n);
        if (counter != null) {
            counter.increment(n);
        }
    }

    /** 写进库的条数。 */
    public long written() {
        return writtenCount.get();
    }

    /** 因为已经在库里而跳过的条数。 */
    public long duplicates() {
        return duplicateCount.get();
    }

    /** 读不懂丢掉的消息数。 */
    public long dropped() {
        return droppedCount.get();
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        if (!properties.isEnabled()) {
            log.info("调用记录落库没有开（sdp.processor.access-log.enabled=false）");
            return;
        }
        if (consumer == null) {
            log.warn("没有配消息队列（sdp.mq.name-server），调用记录不会落库");
            return;
        }
        running = true;
        Thread worker = new Thread(this::loop, "access-call-log-consumer");
        worker.setDaemon(true);
        thread = worker;
        worker.start();
        log.info("开始收调用记录：主题 {}，消费组 {}", properties.getTopic(), properties.getGroup());
    }

    private void loop() {
        while (running) {
            try {
                drainOnce();
            } catch (MqException | DataAccessException e) {
                problem(e);
                pause(properties.getErrorBackoff());
            } catch (RuntimeException e) {
                log.error("收调用记录时出了没想到的错，稍后再试", e);
                pause(properties.getErrorBackoff());
            }
        }
    }

    /** 同一类问题一分钟说一次，免得消息队列或者库不可用时刷屏。 */
    private void problem(RuntimeException e) {
        long now = System.currentTimeMillis();
        if (now - lastProblemLogged >= LOG_EVERY_MILLIS) {
            lastProblemLogged = now;
            log.warn("调用记录暂时落不了库，{} 后再试：{}", properties.getErrorBackoff(), e.toString());
        }
    }

    private void pause(Duration duration) {
        try {
            Thread.sleep(Math.max(1, duration.toMillis()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running = false;
        }
    }

    @Override
    public void stop() {
        running = false;
        Thread worker = thread;
        if (worker != null) {
            worker.interrupt();
            try {
                worker.join(properties.getIdleWait().toMillis() + 5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            thread = null;
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
