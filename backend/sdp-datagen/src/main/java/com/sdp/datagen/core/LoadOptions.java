package com.sdp.datagen.core;

/**
 * 写库时的三个限制。
 *
 * @param batchRows     每批（一条语句、一个事务）多少行，1 到 1000
 * @param threads       几个线程同时写，1 到 {@link #MAX_THREADS}
 * @param rowsPerSecond 每秒最多写多少行，0 是不限
 */
public record LoadOptions(int batchRows, int threads, long rowsPerSecond) {

    public static final int MAX_BATCH_ROWS = 1_000;
    public static final int MAX_THREADS = 16;
    public static final int DEFAULT_BATCH_ROWS = 500;

    /** 默认：每批 500 行，一个线程，不限速。 */
    public static final LoadOptions DEFAULT = new LoadOptions(DEFAULT_BATCH_ROWS, 1, 0);

    public LoadOptions {
        if (batchRows < 1 || batchRows > MAX_BATCH_ROWS) {
            throw new IllegalArgumentException("每批的行数要在 1 到 " + MAX_BATCH_ROWS + " 之间：" + batchRows);
        }
        if (threads < 1 || threads > MAX_THREADS) {
            throw new IllegalArgumentException("线程数要在 1 到 " + MAX_THREADS + " 之间：" + threads);
        }
        if (rowsPerSecond < 0) {
            throw new IllegalArgumentException("每秒行数不能是负数：" + rowsPerSecond);
        }
    }
}
