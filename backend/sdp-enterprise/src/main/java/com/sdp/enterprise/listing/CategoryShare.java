package com.sdp.enterprise.listing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 一个大类在一家企业上传数据里的占比。只有比例，没有数量和金额。
 *
 * @param categoryCode 大类编码
 * @param percent      占比（百分比），0 到 100，保留一位小数
 */
public record CategoryShare(String categoryCode, BigDecimal percent) {

    public CategoryShare {
        if (categoryCode == null || !categoryCode.matches("[A-Z0-9_]{1,32}")) {
            throw new IllegalArgumentException("大类编码不合法");
        }
        if (percent == null || percent.signum() < 0 || percent.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("占比要在 0 到 100 之间");
        }
        percent = percent.setScale(1, RoundingMode.DOWN);
    }
}
