package com.sdp.masterdata.region;

/**
 * 行政区划代码的状态。撤并的代码只停用、不删除：历史数据和标准仓库仍然指得到它。
 */
public enum RegionStatus {
    ENABLED,
    DISABLED
}
