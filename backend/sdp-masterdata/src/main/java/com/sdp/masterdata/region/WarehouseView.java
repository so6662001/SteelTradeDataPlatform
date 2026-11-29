package com.sdp.masterdata.region;

import java.util.List;

/**
 * 一个标准仓库，带上所在地区的名称和别名，给页面用。
 *
 * @param warehouse 标准仓库
 * @param province  所在的省级
 * @param city      所在的地级
 * @param district  所在的县级；没有填时为 null
 * @param aliases   别名的原样，按加进来的先后
 */
public record WarehouseView(Warehouse warehouse, Region province, Region city, Region district,
                            List<String> aliases) {

    public WarehouseView {
        aliases = List.copyOf(aliases);
    }

    /** 所在市的显示名称：直辖市显示直辖市的名称，不显示“市辖区”。 */
    public String cityName() {
        return RegionNames.cityDisplayName(province, city);
    }

    /** 所在地区的全称，例如“江苏省 · 苏州市 · 相城区”。 */
    public String regionName() {
        return district == null ? RegionNames.fullName(city, province, null)
                : RegionNames.fullName(district, province, city);
    }
}
