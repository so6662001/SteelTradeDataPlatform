package com.sdp.masterdata.region;

/**
 * 同步批次的来历。
 */
public enum RegionSyncOrigin {
    /** 迁移脚本带的初始数据：凭记忆整理的省级、地级代码，没有对照官方文件核对过。 */
    SEED,
    /** 用官方清单同步。 */
    IMPORT
}
