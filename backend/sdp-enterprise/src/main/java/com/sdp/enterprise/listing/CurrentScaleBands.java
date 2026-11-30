package com.sdp.enterprise.listing;

import java.time.LocalDateTime;

/**
 * 现行的规模档（非钢材）分界值。
 *
 * @param bands         分界值
 * @param versionNo     规则的第几个生效版本；用的是默认值时为 0
 * @param effectiveFrom 这一版实际生效的时间；用的是默认值时为 null
 */
public record CurrentScaleBands(NonSteelScaleBands bands, int versionNo, LocalDateTime effectiveFrom) {

    public static final CurrentScaleBands DEFAULT = new CurrentScaleBands(NonSteelScaleBands.DEFAULT, 0, null);
}
