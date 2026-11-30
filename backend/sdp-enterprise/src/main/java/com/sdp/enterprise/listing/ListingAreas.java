package com.sdp.enterprise.listing;

import java.util.Map;

/**
 * 省级行政区划属于哪个大区（华北、东北、华东、华中、华南、西南、西北）。匿名编号的开头用它，画像里也显示。
 *
 * <p>主数据里没有“大区”这一层（销售大区是各厂家自定义的，是另一回事），所以这里是一份固定的对照。
 * 原型示例数据（mock.js）里出现的 18 个省份照原型；其余省份按通行的七大区划分补的，凭记忆写的，没有对照来源核对。
 */
public final class ListingAreas {

    /** 对不上的省级代码归到这里（港澳台、以后新增的代码）。 */
    public static final String OTHER = "其他";

    /** 省级代码的前两位 → 大区。 */
    private static final Map<String, String> BY_PREFIX = Map.ofEntries(
            Map.entry("11", "华北"), Map.entry("12", "华北"), Map.entry("13", "华北"), Map.entry("14", "华北"),
            Map.entry("15", "华北"),
            Map.entry("21", "东北"), Map.entry("22", "东北"), Map.entry("23", "东北"),
            Map.entry("31", "华东"), Map.entry("32", "华东"), Map.entry("33", "华东"), Map.entry("34", "华东"),
            Map.entry("35", "华东"), Map.entry("36", "华东"), Map.entry("37", "华东"),
            Map.entry("41", "华中"), Map.entry("42", "华中"), Map.entry("43", "华中"),
            Map.entry("44", "华南"), Map.entry("45", "华南"), Map.entry("46", "华南"),
            Map.entry("50", "西南"), Map.entry("51", "西南"), Map.entry("52", "西南"), Map.entry("53", "西南"),
            Map.entry("54", "西南"),
            Map.entry("61", "西北"), Map.entry("62", "西北"), Map.entry("63", "西北"), Map.entry("64", "西北"),
            Map.entry("65", "西北"));

    private ListingAreas() {
    }

    /** 这个省级（或它下面的）行政区划代码属于哪个大区。 */
    public static String areaOf(String regionCode) {
        if (regionCode == null || regionCode.length() < 2) {
            return OTHER;
        }
        return BY_PREFIX.getOrDefault(regionCode.substring(0, 2), OTHER);
    }
}
