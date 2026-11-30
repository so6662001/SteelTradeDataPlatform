package com.sdp.common.params.disclosure;

import java.time.LocalDateTime;

/**
 * 一个大类某一版的披露粒度。
 *
 * @param categoryCode  大类编码
 * @param granularity   这一版配置的内容（大类自己的配置，没有和全平台参数合并）
 * @param versionNo     第几个生效版本；0 是起步值，还没有生效过任何变更
 * @param effectiveFrom 这一版实际生效的时间（东八区）；起步值为 null
 * @param changeId      对应的变更标识；起步值为 null
 */
public record CategoryDisclosureGranularity(String categoryCode, DisclosureGranularity granularity, int versionNo,
        LocalDateTime effectiveFrom, Long changeId) {

    /** 表里没有配置的大类：按 {@link DisclosureGranularity#FALLBACK}，版本号 0。 */
    public static CategoryDisclosureGranularity fallback(String categoryCode) {
        return new CategoryDisclosureGranularity(categoryCode, DisclosureGranularity.FALLBACK, 0, null, null);
    }

    /** 是不是起步值。 */
    public boolean initial() {
        return versionNo == 0;
    }
}
