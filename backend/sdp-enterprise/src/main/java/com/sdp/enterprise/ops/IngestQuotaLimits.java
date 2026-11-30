package com.sdp.enterprise.ops;

/**
 * 运营给一家企业调限流配额时能填的范围。
 *
 * <p>PRD 只写了“限流：每秒 20 次，可按企业调整”“单次批量上限 1000 行”（08 第 7.5 节），没有写按企业调整时的上下限，
 * 也没有把上下限列成后台参数。这里照原型企业管理页“限流配额”弹窗里两个输入框的范围定（〔开发设计〕，登记了待确认问题）：
 * 每分钟调用上限 60 到 6000 次，单批最大行数 500 到 5000 行。平台默认值不受这个范围限制，填默认值总是可以的。
 */
public final class IngestQuotaLimits {

    public static final int RATE_PER_MINUTE_MIN = 60;
    public static final int RATE_PER_MINUTE_MAX = 6000;
    public static final int BATCH_MAX_ROWS_MIN = 500;
    public static final int BATCH_MAX_ROWS_MAX = 5000;

    private IngestQuotaLimits() {
    }

    public static boolean rateAllowed(int ratePerMinute) {
        return ratePerMinute >= RATE_PER_MINUTE_MIN && ratePerMinute <= RATE_PER_MINUTE_MAX;
    }

    public static boolean batchAllowed(int batchMaxRows) {
        return batchMaxRows >= BATCH_MAX_ROWS_MIN && batchMaxRows <= BATCH_MAX_ROWS_MAX;
    }
}
