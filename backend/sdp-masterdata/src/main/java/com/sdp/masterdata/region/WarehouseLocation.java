package com.sdp.masterdata.region;

/**
 * 一个标准仓库在哪里。给的仓库已经合并到别的仓库时，这里是合并以后的那个仓库
 * （只允许同市合并，所以省、地级不会因为合并而变）。
 *
 * @param warehouseId   标准仓库标识（合并以后的）
 * @param warehouseCode 仓库编码
 * @param provinceCode  所在的省级代码
 * @param cityCode      所在的地级代码
 * @param districtCode  所在的县级代码，没有填时为 null。只用于地址归属，不对上游披露
 */
public record WarehouseLocation(long warehouseId, String warehouseCode, String provinceCode, String cityCode,
                                String districtCode) {

    /** 统计用的地区：省级和地级。 */
    public StatRegion statRegion() {
        return new StatRegion(provinceCode, cityCode);
    }
}
