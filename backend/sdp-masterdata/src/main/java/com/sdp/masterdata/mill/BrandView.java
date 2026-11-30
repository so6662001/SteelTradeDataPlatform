package com.sdp.masterdata.mill;

import java.util.List;

/**
 * 一个品牌连同它所属的生产厂家、适用的大类和别名。
 *
 * @param brand         品牌
 * @param mill          所属的生产厂家；标准值“无品牌”为 null
 * @param categoryCodes 适用的大类的编码，按登记的先后
 * @param aliases       简称、别名，按登记的先后；不含品牌名称自己
 */
public record BrandView(Brand brand, Mill mill, List<String> categoryCodes, List<String> aliases) {

    public BrandView {
        categoryCodes = List.copyOf(categoryCodes);
        aliases = List.copyOf(aliases);
    }
}
