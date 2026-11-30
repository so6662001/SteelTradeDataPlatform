package com.sdp.enterprise.ops;

import java.time.LocalDateTime;

/**
 * 一家企业现在生效的限流配额：运营单独定了的用定的值，没定的用平台默认值。
 *
 * @param enterpriseId    企业标识
 * @param ratePerMinute   每分钟调用上限，现在生效的值
 * @param batchMaxRows    单批最大行数，现在生效的值
 * @param rateCustomized  每分钟调用上限是不是运营单独定的
 * @param batchCustomized 单批最大行数是不是运营单独定的
 * @param defaults        此刻的平台默认值
 * @param quotaVersion    配额的版本号；从来没有调整过是 0
 * @param updatedAt       最近一次调整的时间；从来没有调整过是 null
 */
public record IngestQuota(long enterpriseId, int ratePerMinute, int batchMaxRows, boolean rateCustomized,
        boolean batchCustomized, IngestQuotaDefaults defaults, long quotaVersion, LocalDateTime updatedAt) {

    /** 把配额表里的一行（没有行传 null）和平台默认值合起来。 */
    public static IngestQuota of(long enterpriseId, IngestQuotaOverride override, IngestQuotaDefaults defaults) {
        if (override == null) {
            return new IngestQuota(enterpriseId, defaults.ratePerMinute(), defaults.batchMaxRows(), false, false,
                    defaults, 0, null);
        }
        boolean rateCustomized = override.ratePerMinute() != null;
        boolean batchCustomized = override.batchMaxRows() != null;
        return new IngestQuota(enterpriseId,
                rateCustomized ? override.ratePerMinute() : defaults.ratePerMinute(),
                batchCustomized ? override.batchMaxRows() : defaults.batchMaxRows(), rateCustomized, batchCustomized,
                defaults, override.quotaVersion(), override.updatedAt());
    }
}
