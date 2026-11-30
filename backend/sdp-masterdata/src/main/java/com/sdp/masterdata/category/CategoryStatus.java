package com.sdp.masterdata.category;

/**
 * 大类或品名的状态。只有启用和停用，互相可以转；停用不删行，历史数据仍然指得到它。
 */
public enum CategoryStatus {
    ENABLED,
    DISABLED
}
