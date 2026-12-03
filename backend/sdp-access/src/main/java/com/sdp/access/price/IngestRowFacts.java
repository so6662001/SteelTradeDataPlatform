package com.sdp.access.price;

/**
 * 上传来的一行对上标准值以后的几件事，判定这一行的价格收不收要看它们。由上传接口在解析、对上标准值以后填；
 * 不知道的填 null。编码和上传条件规则用的是同一套（字典下发给 ERP 的那一套）。仓库不在这里：它就是这一行自己的 warehouseCode。
 *
 * @param steel        这一行是不是钢材（按吨位统计）；品名还没有对上、不知道是不是钢材为 null
 * @param categoryCode 标准大类编码；没对上为 null
 * @param productCode  标准品名编码（字典下发给 ERP 的写法，品名标识的十进制写法）；没对上为 null
 * @param millCode     品牌编码（字典下发给 ERP 的写法，品牌标识的十进制写法）；没对上为 null
 */
public record IngestRowFacts(Boolean steel, String categoryCode, String productCode, String millCode) {

    /** 什么都不知道。价格一律不收（从严）。 */
    public static final IngestRowFacts UNKNOWN = new IngestRowFacts(null, null, null, null);
}
