package com.sdp.enterprise.ops;

import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;

/**
 * 限流配额的平台默认值，取自参数中心（PRD 08 第 7.5 节）。
 *
 * @param ratePerMinute 每分钟调用上限：参数“限流（每家企业每秒）”乘 60。页面和配额表都按每分钟算
 * @param batchMaxRows  单批最大行数：参数“单次批量上限（行数）”
 */
public record IngestQuotaDefaults(int ratePerMinute, int batchMaxRows) {

    private static final int SECONDS_PER_MINUTE = 60;

    public static IngestQuotaDefaults from(ParamSnapshot params) {
        return new IngestQuotaDefaults(
                params.intValue(PlatformParams.INGEST_RATE_LIMIT_PER_SECOND) * SECONDS_PER_MINUTE,
                params.intValue(PlatformParams.INGEST_BATCH_MAX_ROWS));
    }
}
