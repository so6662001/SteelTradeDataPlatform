package com.sdp.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class SnowflakeIdGeneratorTest {

    private static final long T0 = SnowflakeIdGenerator.EPOCH_MILLIS + 1_000_000;

    /** 固定机器号的替身。只在测试里有，正式代码不提供固定机器号的做法。 */
    private static final class FixedProvider implements WorkerIdProvider {
        private final int workerId;
        private long floor;
        private long ceiling = Long.MAX_VALUE;
        private long releasedWith = -1;

        FixedProvider(int workerId) {
            this.workerId = workerId;
        }

        @Override
        public WorkerGrant grant(long neededMillis) {
            return new WorkerGrant(workerId, floor, ceiling);
        }

        @Override
        public void release(long lastUsedMillis) {
            releasedWith = lastUsedMillis;
        }
    }

    private static SnowflakeIdGenerator generator(WorkerIdProvider provider, AtomicLong clock) {
        return new SnowflakeIdGenerator(provider, clock::get, Duration.ofSeconds(5));
    }

    @Test
    void 标识里能取回时间和机器号_是正数() {
        AtomicLong clock = new AtomicLong(T0);
        long id = generator(new FixedProvider(777), clock).nextId();
        assertThat(id).isPositive();
        assertThat(SnowflakeIdGenerator.timestampMillisOf(id)).isEqualTo(T0);
        assertThat(SnowflakeIdGenerator.workerIdOf(id)).isEqualTo(777);
    }

    @Test
    void 起始时间是东八区二〇二六年元旦零点() {
        assertThat(java.time.Instant.ofEpochMilli(SnowflakeIdGenerator.EPOCH_MILLIS)
                .atZone(java.time.ZoneId.of("Asia/Shanghai")).toLocalDateTime())
                .isEqualTo(java.time.LocalDateTime.of(2026, 1, 1, 0, 0));
    }

    @Test
    void 同一毫秒内不重复_并且递增_用完四千零九十六个就借用下一毫秒() {
        AtomicLong clock = new AtomicLong(T0);
        SnowflakeIdGenerator generator = generator(new FixedProvider(1), clock);
        Set<Long> seen = new HashSet<>();
        long previous = 0;
        for (int i = 0; i < 10_000; i++) {
            long id = generator.nextId();
            assertThat(id).isGreaterThan(previous);
            assertThat(seen.add(id)).isTrue();
            previous = id;
        }
        // 时钟没动，发了一万个：借用了后面两毫秒
        assertThat(SnowflakeIdGenerator.timestampMillisOf(previous)).isEqualTo(T0 + 2);
    }

    @Test
    void 不同机器号在同一毫秒生成的标识不同() {
        AtomicLong clock = new AtomicLong(T0);
        Set<Long> seen = new HashSet<>();
        for (int worker : new int[] {0, 1, 1023}) {
            SnowflakeIdGenerator generator = generator(new FixedProvider(worker), clock);
            for (int i = 0; i < 100; i++) {
                assertThat(seen.add(generator.nextId())).isTrue();
            }
        }
    }

    @Test
    void 时钟小幅回拨_继续生成_不重复不倒退() {
        AtomicLong clock = new AtomicLong(T0);
        SnowflakeIdGenerator generator = generator(new FixedProvider(1), clock);
        long before = generator.nextId();
        clock.set(T0 - 3_000);
        long during = generator.nextId();
        assertThat(during).isGreaterThan(before);
        assertThat(SnowflakeIdGenerator.timestampMillisOf(during)).isEqualTo(T0);
        clock.set(T0 + 10);
        assertThat(generator.nextId()).isGreaterThan(during);
    }

    @Test
    void 时钟大幅回拨_拒绝生成_时钟追上来以后恢复() {
        AtomicLong clock = new AtomicLong(T0);
        SnowflakeIdGenerator generator = generator(new FixedProvider(1), clock);
        long before = generator.nextId();
        clock.set(T0 - 60_000);
        assertThatThrownBy(generator::nextId).isInstanceOf(IdGenerationException.class)
                .hasMessageContaining("时钟");
        clock.set(T0 + 1);
        assertThat(generator.nextId()).isGreaterThan(before);
    }

    @Test
    void 从这个机器号上一个持有者用到的时间戳之后开始() {
        AtomicLong clock = new AtomicLong(T0);
        FixedProvider provider = new FixedProvider(5);
        provider.floor = T0 + 2_000;
        long id = generator(provider, clock).nextId();
        assertThat(SnowflakeIdGenerator.timestampMillisOf(id)).isEqualTo(T0 + 2_001);
    }

    @Test
    void 上一个持有者用到的时间戳比本机时钟超前太多_拒绝生成() {
        AtomicLong clock = new AtomicLong(T0);
        FixedProvider provider = new FixedProvider(5);
        provider.floor = T0 + 60_000;
        assertThatThrownBy(generator(provider, clock)::nextId).isInstanceOf(IdGenerationException.class);
    }

    @Test
    void 超过已登记的时间戳上限_拒绝生成() {
        AtomicLong clock = new AtomicLong(T0);
        FixedProvider provider = new FixedProvider(5);
        provider.ceiling = T0 - 1;
        assertThatThrownBy(generator(provider, clock)::nextId).isInstanceOf(IdGenerationException.class)
                .hasMessageContaining("授权");
    }

    @Test
    void 关闭时归还机器号_带上实际用到的最后一个时间戳_之后不能再生成() {
        AtomicLong clock = new AtomicLong(T0);
        FixedProvider provider = new FixedProvider(5);
        SnowflakeIdGenerator generator = generator(provider, clock);
        generator.nextId();
        clock.set(T0 + 7);
        generator.nextId();
        generator.close();
        assertThat(provider.releasedWith).isEqualTo(T0 + 7);
        assertThatThrownBy(generator::nextId).isInstanceOf(IdGenerationException.class);
        generator.close();
    }

    @Test
    void 机器号超出范围_拒绝() {
        assertThatThrownBy(() -> new WorkerGrant(1024, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkerGrant(-1, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 多个线程同时取_不重复() throws Exception {
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(new FixedProvider(9));
        Set<Long> seen = java.util.concurrent.ConcurrentHashMap.newKeySet();
        Thread[] threads = new Thread[4];
        for (int t = 0; t < threads.length; t++) {
            threads[t] = new Thread(() -> {
                for (int i = 0; i < 5_000; i++) {
                    seen.add(generator.nextId());
                }
            });
            threads[t].start();
        }
        for (Thread thread : threads) {
            thread.join();
        }
        assertThat(seen).hasSize(20_000);
    }
}
