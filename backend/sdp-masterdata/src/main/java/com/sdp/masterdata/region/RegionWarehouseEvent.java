package com.sdp.masterdata.region;

/**
 * 地区与标准仓库的领域事件，在变更提交以后经 Spring 的事件机制发出。
 *
 * <p>PRD 08 第 8 节的通知事件清单里没有专门针对地区或标准仓库的事件，所以现在只有 {@link RegionWarehouseEventLogger}
 * 在听，只写日志。以后字典要给别的应用读（T-M1-06 的缓存）、仓库合并要通知相关企业、
 * 企业侧的映射要跟着改指（T-M2-09）时，听这些事件，不用回头改这里的业务代码。
 */
public sealed interface RegionWarehouseEvent {

    /**
     * 标准仓库新增、修改、启用、停用了。
     *
     * @param warehouseId   标准仓库标识
     * @param warehouseCode 仓库编码
     * @param cityCode      所在的地级代码
     * @param action        做了什么
     */
    record WarehouseChanged(long warehouseId, String warehouseCode, String cityCode,
                            RegionChangeLogEntry.Action action) implements RegionWarehouseEvent {
    }

    /**
     * 一个标准仓库合并到了另一个。
     *
     * @param sourceId        被合并的仓库
     * @param targetId        合并到的仓库
     * @param cityCode        两个仓库所在的地级代码（只允许同市合并）
     * @param movedAliasCount 迁到目标仓库的名称和别名个数
     */
    record WarehouseMerged(long sourceId, long targetId, String cityCode, int movedAliasCount)
            implements RegionWarehouseEvent {
    }

    /**
     * 行政区划字典同步了一批。
     *
     * @param syncId        批次标识
     * @param version       版本标签
     * @param changeCount   变化的条数
     * @param disabledCount 其中停用的代码数
     */
    record RegionSynced(long syncId, String version, int changeCount, int disabledCount)
            implements RegionWarehouseEvent {
    }
}
