package com.sdp.masterdata.region;

import java.time.LocalDateTime;

/**
 * 平台级的标准仓库（PRD 05 第 3 节的 STD_WAREHOUSE）。不属于哪一家企业：多家企业共用同一个仓库。
 *
 * @param warehouseId   标准仓库标识
 * @param warehouseCode 仓库编码，WH-地级代码-市内序号
 * @param name          标准名称
 * @param provinceCode  所在的省级代码
 * @param cityCode      所在的地级代码。统计的地区口径用它，建好以后不改
 * @param districtCode  所在的县级代码，只用于地址归属；没有填时为 null
 * @param address       详细地址，可以是空串
 * @param status        状态
 * @param dupOfId       疑似和哪个仓库重复；不是疑似重复时为 null
 * @param mergedIntoId  已合并到哪个仓库；没有合并时为 null
 * @param updatedAt     最后一次变更的时间
 */
public record Warehouse(long warehouseId, String warehouseCode, String name, String provinceCode, String cityCode,
                        String districtCode, String address, WarehouseStatus status, Long dupOfId,
                        Long mergedIntoId, LocalDateTime updatedAt) {

    public boolean enabled() {
        return status == WarehouseStatus.ENABLED;
    }

    public boolean merged() {
        return status == WarehouseStatus.MERGED;
    }
}
