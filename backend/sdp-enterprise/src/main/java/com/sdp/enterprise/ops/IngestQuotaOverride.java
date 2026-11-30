package com.sdp.enterprise.ops;

import java.time.LocalDateTime;

/**
 * 运营给一家企业单独定的限流配额，配额表里的一行。
 *
 * @param enterpriseId  企业标识
 * @param ratePerMinute 每分钟调用上限；null 是跟随平台默认值
 * @param batchMaxRows  单批最大行数；null 是跟随平台默认值
 * @param quotaVersion  版本号，从 1 起，每调整一次加 1
 * @param updatedAt     最近一次调整的时间
 */
public record IngestQuotaOverride(long enterpriseId, Integer ratePerMinute, Integer batchMaxRows, long quotaVersion,
        LocalDateTime updatedAt) {
}
