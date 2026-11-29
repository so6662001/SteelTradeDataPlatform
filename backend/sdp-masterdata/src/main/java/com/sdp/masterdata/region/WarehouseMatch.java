package com.sdp.masterdata.region;

/**
 * 按名称找到的一个标准仓库。
 *
 * @param warehouse 标准仓库
 * @param matchedBy 是按标准名称对上的，还是按别名对上的
 */
public record WarehouseMatch(Warehouse warehouse, WarehouseAlias.Kind matchedBy) {
}
