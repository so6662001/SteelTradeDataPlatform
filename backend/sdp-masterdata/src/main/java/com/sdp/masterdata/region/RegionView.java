package com.sdp.masterdata.region;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一个行政区划代码，带上给人看的全称。
 *
 * @param region   行政区划
 * @param fullName 带上级的全称，见 {@link RegionNames#fullName}
 */
public record RegionView(Region region, String fullName) {

    /** 给一批行政区划配上全称：上级一次取齐，不一个一个去查。 */
    public static List<RegionView> of(List<Region> regions, RegionDirectory directory) {
        Set<String> parentCodes = new HashSet<>();
        for (Region region : regions) {
            if (region.parentCode() != null) {
                parentCodes.add(region.parentCode());
            }
        }
        Map<String, Region> parents = directory.findAll(parentCodes);
        Set<String> provinceCodes = new HashSet<>();
        for (Region parent : parents.values()) {
            if (parent.level() == RegionLevel.CITY && parent.parentCode() != null) {
                provinceCodes.add(parent.parentCode());
            }
        }
        Map<String, Region> provinces = directory.findAll(provinceCodes);
        List<RegionView> views = new ArrayList<>(regions.size());
        for (Region region : regions) {
            Region parent = region.parentCode() == null ? null : parents.get(region.parentCode());
            Region province = region.level() == RegionLevel.CITY ? parent
                    : parent == null || parent.parentCode() == null ? null : provinces.get(parent.parentCode());
            Region city = region.level() == RegionLevel.DISTRICT ? parent : null;
            views.add(new RegionView(region, RegionNames.fullName(region, province, city)));
        }
        return views;
    }
}
