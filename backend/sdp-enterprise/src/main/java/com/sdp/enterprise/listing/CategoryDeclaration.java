package com.sdp.enterprise.listing;

import java.time.LocalDateTime;

/**
 * 经营大类申报的一行（DN-129）：一家企业的一个大类，从什么时候起、到什么时候止算申报了。
 *
 * @param enterpriseId  企业标识
 * @param categoryCode  大类编码
 * @param version       画像的第几版申报的；准入时申报、还没有画像的是 0
 * @param main          在那一版里是不是主营
 * @param effectiveFrom 从什么时候起
 * @param effectiveTo   到什么时候止（不含）；还在生效时为 null
 */
public record CategoryDeclaration(long enterpriseId, String categoryCode, int version, boolean main,
        LocalDateTime effectiveFrom, LocalDateTime effectiveTo) {

    /** 在 at 这一刻算不算申报了。 */
    public boolean effectiveAt(LocalDateTime at) {
        return !effectiveFrom.isAfter(at) && (effectiveTo == null || effectiveTo.isAfter(at));
    }
}
