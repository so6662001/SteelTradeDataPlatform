package com.sdp.masterdata.dimension;

import java.math.BigDecimal;

/**
 * 型材理论重量表的一行（MD-21）。
 *
 * @param weightId   标识
 * @param productId  品名
 * @param modelCode  型号的标准写法
 * @param matchKey   匹配用的写法
 * @param kgPerMeter 每米的理论重量，千克
 * @param standard   依据的标准；没有记的为 null
 * @param rowVersion 行的版本号
 */
public record TheoryWeight(long weightId, long productId, String modelCode, String matchKey, BigDecimal kgPerMeter,
                           String standard, int rowVersion) {
}
