package com.sdp.masterdata.category;

/**
 * 计量类型（MD-18）。由主数据决定，不由上传方选择；吨位和数量分列存储，不互相换算，不合并相加。
 */
public enum MeasureType {
    /** 按吨位。钢材都按吨位。 */
    TONNAGE,
    /** 按数量。每个品名有一个标准数量单位（MD-22）。 */
    QUANTITY
}
