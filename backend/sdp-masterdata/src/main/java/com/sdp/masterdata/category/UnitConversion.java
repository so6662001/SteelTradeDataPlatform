package com.sdp.masterdata.category;

import java.math.BigDecimal;

/**
 * 按数量计量的品名可以换算的一个上传单位（MD-22）。
 *
 * @param uploadUnit 上传时的单位写法
 * @param factor     1 个上传单位等于多少个标准数量单位，大于 0
 */
public record UnitConversion(String uploadUnit, BigDecimal factor) {

    /** 比例统一成不带多余的零的写法（1.000000 和 1 是同一个比例），这样两条换算关系能直接比是否相同。 */
    public UnitConversion {
        if (factor != null) {
            factor = factor.stripTrailingZeros();
            if (factor.scale() < 0) {
                factor = factor.setScale(0);
            }
        }
    }
}
