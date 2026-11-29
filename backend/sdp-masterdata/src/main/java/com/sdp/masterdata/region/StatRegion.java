package com.sdp.masterdata.region;

/**
 * 统计用的地区：省级代码和地级代码。对上游最细披露到地级，所以统计只到这两级。
 *
 * @param provinceCode 省级代码
 * @param cityCode     地级代码；只知道到省级时为 null
 */
public record StatRegion(String provinceCode, String cityCode) {
}
