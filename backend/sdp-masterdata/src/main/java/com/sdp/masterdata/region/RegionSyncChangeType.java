package com.sdp.masterdata.region;

/**
 * 一次同步里一个代码的变化。一个代码可以同时有几种（例如既更名又改了上级）。
 */
public enum RegionSyncChangeType {
    ADDED,
    RENAMED,
    MOVED,
    DISABLED,
    REENABLED
}
