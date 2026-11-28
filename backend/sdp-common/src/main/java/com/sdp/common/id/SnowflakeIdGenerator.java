package com.sdp.common.id;

import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * 雪花算法：一个 64 位的正整数，从高到低是 41 位毫秒时间戳、10 位机器号、12 位序号。
 *
 * <ul>
 * <li>时间戳从 2026-01-01 00:00:00（东八区）算起，41 位可以用约 69 年。</li>
 * <li>机器号 0 到 1023，由 {@link WorkerIdProvider} 保证同一时刻不重复。</li>
 * <li>同一毫秒内最多 4096 个；用完了就借用下一毫秒，不停下来等。</li>
 * </ul>
 *
 * <p>时钟回拨：本机的时钟往回走时，继续沿用已经用到的时间戳往后发，不会发出比之前小的值，也就不会重复。
 * 但“已经用到的时间戳”比本机时钟超前太多（默认 5 秒）时拒绝生成，抛 {@link IdGenerationException}：
 * 这说明时钟被大幅回拨，或者发号的速度长时间超过每毫秒 4096 个。时钟追上来以后自动恢复。
 *
 * <p>实例重启以后内存里的“已经用到的时间戳”就没了，这部分靠机器号的租约兜住，见 {@link WorkerGrant}。
 */
public final class SnowflakeIdGenerator implements IdGenerator, AutoCloseable {

    /** 2026-01-01T00:00:00+08:00 */
    public static final long EPOCH_MILLIS = 1_767_196_800_000L;
    public static final int WORKER_ID_BITS = 10;
    public static final int SEQUENCE_BITS = 12;
    public static final int MAX_WORKER_ID = (1 << WORKER_ID_BITS) - 1;
    private static final int MAX_SEQUENCE = (1 << SEQUENCE_BITS) - 1;
    private static final long MAX_TIMESTAMP = (1L << 41) - 1;

    private final WorkerIdProvider workerIdProvider;
    private final LongSupplier clock;
    private final long maxAheadMillis;

    private long lastMillis = -1;
    private int sequence;
    private boolean closed;

    public SnowflakeIdGenerator(WorkerIdProvider workerIdProvider) {
        this(workerIdProvider, System::currentTimeMillis, Duration.ofSeconds(5));
    }

    /**
     * @param clock    取当前时间（毫秒），测试时可以换成假的时钟
     * @param maxAhead 已经用到的时间戳最多可以比时钟超前多少
     */
    public SnowflakeIdGenerator(WorkerIdProvider workerIdProvider, LongSupplier clock, Duration maxAhead) {
        this.workerIdProvider = workerIdProvider;
        this.clock = clock;
        this.maxAheadMillis = maxAhead.toMillis();
    }

    @Override
    public synchronized long nextId() {
        if (closed) {
            throw new IdGenerationException("标识生成器已经关闭");
        }
        long now = clock.getAsLong();
        long millis = Math.max(now, lastMillis);
        int nextSequence = 0;
        if (millis == lastMillis) {
            nextSequence = sequence + 1;
            if (nextSequence > MAX_SEQUENCE) {
                millis = lastMillis + 1;
                nextSequence = 0;
            }
        }
        WorkerGrant grant = workerIdProvider.grant(millis);
        if (millis <= grant.floorMillis()) {
            // 这个机器号以前的持有者用到了更靠后的时间戳，从它之后开始
            millis = grant.floorMillis() + 1;
            nextSequence = 0;
            grant = workerIdProvider.grant(millis);
        }
        if (millis > grant.ceilingMillis() || millis <= grant.floorMillis()) {
            throw new IdGenerationException("机器号的授权覆盖不了当前的时间戳，暂时不能生成标识");
        }
        if (millis - now > maxAheadMillis) {
            throw new IdGenerationException("本机时钟比已经用到的时间戳慢了 " + (millis - now)
                    + " 毫秒，超过允许的 " + maxAheadMillis + " 毫秒，暂时不能生成标识。请检查时钟同步");
        }
        long timestamp = millis - EPOCH_MILLIS;
        if (timestamp < 0 || timestamp > MAX_TIMESTAMP) {
            throw new IdGenerationException("本机时钟不在可用的范围内（2026 年到约 2095 年），不能生成标识");
        }
        lastMillis = millis;
        sequence = nextSequence;
        return (timestamp << (WORKER_ID_BITS + SEQUENCE_BITS)) | ((long) grant.workerId() << SEQUENCE_BITS)
                | nextSequence;
    }

    /** 归还机器号。之后不能再生成标识。 */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        workerIdProvider.release(Math.max(lastMillis, 0));
    }

    /** 从标识里取出生成时间（毫秒）。排查问题用。 */
    public static long timestampMillisOf(long id) {
        return (id >>> (WORKER_ID_BITS + SEQUENCE_BITS)) + EPOCH_MILLIS;
    }

    /** 从标识里取出机器号。排查问题用。 */
    public static int workerIdOf(long id) {
        return (int) ((id >>> SEQUENCE_BITS) & MAX_WORKER_ID);
    }
}
