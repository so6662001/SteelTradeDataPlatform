package com.sdp.masterdata.region;

import java.util.Set;

/**
 * 行政区划给人看的名称怎么拼。直辖市按“省级加市辖区”处理（PG-O08 的地区口径说明）：
 * 地级这一层的节点叫“市辖区”“县”，单独显示没有意义，所以显示所在市时用直辖市自己的名称。
 */
public final class RegionNames {

    /** 直辖市下面地级这一层的名称。 */
    private static final Set<String> MUNICIPALITY_CITY_NAMES = Set.of("市辖区", "县");

    private RegionNames() {
    }

    /** 这个地级节点是不是直辖市下面的“市辖区”“县”。 */
    public static boolean isMunicipalityPart(Region city) {
        return city.level() == RegionLevel.CITY && MUNICIPALITY_CITY_NAMES.contains(city.name());
    }

    /** 所在市的显示名称：直辖市显示直辖市的名称，别的显示地级的名称。 */
    public static String cityDisplayName(Region province, Region city) {
        return isMunicipalityPart(city) && province != null ? province.name() : city.name();
    }

    /**
     * 带上级的全称：省级就是名称；地级是“江苏省 · 苏州市”，直辖市的是“上海市（市辖区）”；县级在地级的全称后面再接一段。
     * 上级取不到（传了 null）时只用取得到的部分。
     *
     * @param region   要取全称的代码
     * @param province 它所在的省级；它自己是省级时不用给
     * @param city     它所在的地级；它是省级或地级时不用给
     */
    public static String fullName(Region region, Region province, Region city) {
        switch (region.level()) {
            case PROVINCE:
                return region.name();
            case CITY:
                return cityFullName(province, region);
            default:
                return city == null ? region.name() : cityFullName(province, city) + " · " + region.name();
        }
    }

    private static String cityFullName(Region province, Region city) {
        if (province == null) {
            return city.name();
        }
        return isMunicipalityPart(city) ? province.name() + "（" + city.name() + "）"
                : province.name() + " · " + city.name();
    }
}
