package com.sdp.enterprise.listing;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 内存里的一小份行政区划：应用没有登记问行政区划字典的实现时用它，只给测试和演示用。
 * 里面是原型示例企业用到的几个省、市（代码是国家标准的行政区划代码，凭记忆写的，只有这几个）。
 */
public final class InMemoryListingRegionLookup implements ListingRegionLookup {

    private final Map<String, RegionFacts> byCode = new LinkedHashMap<>();

    public InMemoryListingRegionLookup(Collection<RegionFacts> regions) {
        regions.forEach(region -> byCode.put(region.code(), region));
    }

    /** 原型示例用到的几个省、市。 */
    public static InMemoryListingRegionLookup prototypeCatalog() {
        List<RegionFacts> regions = new ArrayList<>();
        province(regions, "130000", "河北省", "130100:石家庄市", "130200:唐山市");
        province(regions, "310000", "上海市", "310100:市辖区");
        province(regions, "320000", "江苏省", "320100:南京市", "320200:无锡市", "320500:苏州市");
        province(regions, "330000", "浙江省", "330100:杭州市", "330200:宁波市");
        province(regions, "370000", "山东省", "370100:济南市", "370200:青岛市");
        province(regions, "440000", "广东省", "440100:广州市", "440600:佛山市");
        province(regions, "510000", "四川省", "510100:成都市");
        return new InMemoryListingRegionLookup(regions);
    }

    private static void province(List<RegionFacts> regions, String code, String name, String... cities) {
        regions.add(new RegionFacts(code, name, Level.PROVINCE, null, true));
        for (String city : cities) {
            String[] parts = city.split(":");
            regions.add(new RegionFacts(parts[0], parts[1], Level.CITY, code, true));
        }
    }

    @Override
    public Optional<RegionFacts> find(String regionCode) {
        return Optional.ofNullable(byCode.get(regionCode));
    }

    @Override
    public Map<String, RegionFacts> findAll(Collection<String> regionCodes) {
        Map<String, RegionFacts> found = new LinkedHashMap<>();
        for (String code : regionCodes) {
            RegionFacts region = byCode.get(code);
            if (region != null) {
                found.put(code, region);
            }
        }
        return found;
    }

    @Override
    public List<RegionFacts> provinces() {
        return byCode.values().stream().filter(region -> region.level() == Level.PROVINCE && region.enabled())
                .sorted((a, b) -> a.code().compareTo(b.code())).toList();
    }

    @Override
    public List<RegionFacts> cities(String provinceCode) {
        return byCode.values().stream().filter(region -> region.level() == Level.CITY && region.enabled()
                && region.parentCode().equals(provinceCode)).sorted((a, b) -> a.code().compareTo(b.code())).toList();
    }
}
