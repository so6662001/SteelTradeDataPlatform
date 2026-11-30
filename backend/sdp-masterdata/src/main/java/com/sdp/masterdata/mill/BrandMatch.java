package com.sdp.masterdata.mill;

/**
 * 上报的生产厂家或品牌写法归到的标准项。
 *
 * @param brandId   品牌标识
 * @param brandName 品牌名称
 * @param millId    所属的生产厂家；标准值“无品牌”为 null
 * @param millName  所属的生产厂家的标准名；标准值“无品牌”为 null
 * @param noBrand   是不是标准值“无品牌”（计入“其他品牌”，不是任何厂家的本厂品牌）
 */
public record BrandMatch(long brandId, String brandName, Long millId, String millName, boolean noBrand) {
}
