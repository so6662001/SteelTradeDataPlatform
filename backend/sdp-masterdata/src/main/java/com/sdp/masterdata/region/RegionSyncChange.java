package com.sdp.masterdata.region;

/**
 * 一次同步里一个代码的一种变化。
 *
 * @param regionCode     行政区划代码
 * @param type           哪种变化
 * @param level          层级
 * @param oldName        变化之前的名称；新增的为 null
 * @param newName        变化之后的名称
 * @param oldParentCode  变化之前的上级
 * @param newParentCode  变化之后的上级
 * @param successorCode  停用时并入了哪个代码；不是停用或者不知道时为 null
 */
public record RegionSyncChange(String regionCode, RegionSyncChangeType type, RegionLevel level, String oldName,
                               String newName, String oldParentCode, String newParentCode,
                               String successorCode) {
}
