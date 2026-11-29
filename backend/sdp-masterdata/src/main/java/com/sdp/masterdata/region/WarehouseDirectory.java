package com.sdp.masterdata.region;

import java.util.List;
import java.util.Optional;

/**
 * 标准仓库的查询入口，给数据接收、映射、聚合这些后面的任务用。配置了业务库的应用里自动有一个
 * （表级只读授权要另外给，见 backend/README.md“地区与标准仓库”）。
 */
public interface WarehouseDirectory {

    /** 按标识取一个标准仓库，停用的、已合并的也取得到。 */
    Optional<Warehouse> find(long warehouseId);

    /**
     * 一个标准仓库在哪里。仓库已经合并到别的仓库时，沿着合并关系找到现在的那个仓库。
     * 不看启用还是停用：停用只是不再接收新的映射，历史数据的归属不变。仓库不存在时返回空。
     */
    Optional<WarehouseLocation> locate(long warehouseId);

    /**
     * 销量、库存按哪个地区统计：标准仓库所在的省级、地级（已确认 D-20：销量默认按仓库所在地统计；
     * 需求 3.7：库存按仓库所在地）。全系统的“仓库所在地”口径只有这一处，后面的任务都调它，不要自己再去拼。
     * 仓库不存在时返回空。
     */
    default Optional<StatRegion> statRegionOf(long warehouseId) {
        return locate(warehouseId).map(WarehouseLocation::statRegion);
    }

    /**
     * 按企业上传的仓库名找标准仓库：归一以后（{@link WarehouseNames#normalize}）和标准名称、别名精确比对。
     * 只返回启用的仓库。
     *
     * <p>同一个地级市里一个词只指向一个仓库；不同的市可以有同名的仓库，所以不给地级代码时可能返回几个，
     * 这时不能当成确定的匹配。企业自己的映射、待映射队列是标准化与映射任务（T-M2-09）的事，不在这里。
     *
     * @param rawName  企业上传的仓库名，原样
     * @param cityCode 只在这个地级市里找；不知道在哪个市时给 null
     */
    default List<WarehouseMatch> matchByName(String rawName, String cityCode) {
        return matchByName(rawName, cityCode, false);
    }

    /**
     * 同 {@link #matchByName(String, String)}，可以把停用的仓库也算进来（用来告诉企业“这个仓库已停用”）。
     * 已合并的仓库不会出现：它的名称和别名都已经指向合并以后的仓库。
     */
    List<WarehouseMatch> matchByName(String rawName, String cityCode, boolean includeDisabled);
}
