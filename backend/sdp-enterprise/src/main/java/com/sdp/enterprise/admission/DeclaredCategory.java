package com.sdp.enterprise.admission;

/**
 * 申请里申报的一个经营大类。
 *
 * @param categoryCode 大类编码
 * @param main         是不是主营大类
 */
public record DeclaredCategory(String categoryCode, boolean main) {
}
