package com.sdp.datagen.core;

/**
 * 限制写入速度：平均每秒不超过多少行。几个线程共用一个。
 *
 * <p>为什么要限：测试环境的 TiKV 内存上限只有 3 GB，写得太猛会被撑爆（OQ-050）。
 */
public final class Throttle {

    private final long rowsPerSecond;
    private final Sleeper sleeper;
    private long nextFreeNanos;

    /** 怎么等，测试里可以换掉。 */
    interface Sleeper {
        long nanoTime();

        void sleepNanos(long nanos) throws InterruptedException;
    }

    private static final Sleeper SYSTEM = new Sleeper() {
        @Override
        public long nanoTime() {
            return System.nanoTime();
        }

        @Override
        public void sleepNanos(long nanos) throws InterruptedException {
            Thread.sleep(nanos / 1_000_000L, (int) (nanos % 1_000_000L));
        }
    };

    /**
     * @param rowsPerSecond 每秒最多多少行；0 是不限
     */
    public Throttle(long rowsPerSecond) {
        this(rowsPerSecond, SYSTEM);
    }

    Throttle(long rowsPerSecond, Sleeper sleeper) {
        if (rowsPerSecond < 0) {
            throw new IllegalArgumentException("每秒行数不能是负数");
        }
        this.rowsPerSecond = rowsPerSecond;
        this.sleeper = sleeper;
        this.nextFreeNanos = sleeper.nanoTime();
    }

    /** 准备写 rows 行。写得比限速快了，就在这里等到该写的时候。 */
    public void acquire(int rows) {
        if (rowsPerSecond == 0 || rows <= 0) {
            return;
        }
        long waitNanos;
        synchronized (this) {
            long now = sleeper.nanoTime();
            long start = Math.max(now, nextFreeNanos);
            nextFreeNanos = start + rows * 1_000_000_000L / rowsPerSecond;
            waitNanos = start - now;
        }
        if (waitNanos > 0) {
            try {
                sleeper.sleepNanos(waitNanos);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("等待限速时被打断", e);
            }
        }
    }
}
