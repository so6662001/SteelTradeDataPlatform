package com.sdp.masterdata.region;

/**
 * 标准仓库的状态。
 *
 * <p>允许的转换：启用和停用可以互相转；启用、停用都可以转成已合并；已合并是终态，不能再转。
 * PRD 没有给标准仓库单独画状态机，这三种状态和转换照原型 master-region.html 的“启用、停用、合并”〔自行决定〕。
 * “疑似重复”不是状态，是启用的仓库上的一个标记（{@link Warehouse#dupOfId()}）。
 */
public enum WarehouseStatus {

    ENABLED,
    DISABLED,
    MERGED;

    /** 能不能从这个状态转到另一个状态。转到自己不算转换。 */
    public boolean canChangeTo(WarehouseStatus target) {
        return this != MERGED && this != target;
    }
}
