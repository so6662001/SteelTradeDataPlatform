package com.sdp.masterdata.region;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 行政区划给人看的名称（照原型 master-region.html 的写法），以及把上报的行政区划代码归到统计用的省、地级。
 */
class RegionNamesTest {

    static final Region JIANGSU = region("320000", "江苏省", RegionLevel.PROVINCE, null);
    static final Region SUZHOU = region("320500", "苏州市", RegionLevel.CITY, "320000");
    static final Region XIANGCHENG = region("320507", "相城区", RegionLevel.DISTRICT, "320500");
    static final Region SHANGHAI = region("310000", "上海市", RegionLevel.PROVINCE, null);
    static final Region SHANGHAI_CITY = region("310100", "市辖区", RegionLevel.CITY, "310000");
    static final Region BAOSHAN = region("310113", "宝山区", RegionLevel.DISTRICT, "310100");
    static final Region CHONGQING = region("500000", "重庆市", RegionLevel.PROVINCE, null);
    static final Region CHONGQING_COUNTY = region("500200", "县", RegionLevel.CITY, "500000");

    static Region region(String code, String name, RegionLevel level, String parent) {
        return new Region(code, name, level, parent, RegionStatus.ENABLED, null);
    }

    /** 放在内存里的字典：只有 find 是真的，别的方法这里用不到。 */
    static RegionDirectory directory(Region... regions) {
        Map<String, Region> all = new HashMap<>();
        for (Region region : regions) {
            all.put(region.code(), region);
        }
        return new RegionDirectory() {
            @Override
            public Optional<Region> find(String regionCode) {
                return Optional.ofNullable(all.get(regionCode));
            }

            @Override
            public Map<String, Region> findAll(Collection<String> regionCodes) {
                Map<String, Region> found = new HashMap<>();
                regionCodes.forEach(code -> find(code).ifPresent(r -> found.put(code, r)));
                return found;
            }

            @Override
            public List<Region> children(String parentCode) {
                return all.values().stream().filter(r -> parentCode.equals(r.parentCode())).toList();
            }

            @Override
            public List<Region> upTo(RegionLevel maxLevel) {
                return all.values().stream().filter(r -> r.level().code() <= maxLevel.code()).toList();
            }

            @Override
            public List<Region> search(String keyword, RegionLevel maxLevel, int limit) {
                return List.of();
            }
        };
    }

    @Test
    void 全称_省级是名称_地级带省_县级带省和市() {
        assertThat(RegionNames.fullName(JIANGSU, null, null)).isEqualTo("江苏省");
        assertThat(RegionNames.fullName(SUZHOU, JIANGSU, null)).isEqualTo("江苏省 · 苏州市");
        assertThat(RegionNames.fullName(XIANGCHENG, JIANGSU, SUZHOU)).isEqualTo("江苏省 · 苏州市 · 相城区");
    }

    @Test
    void 直辖市按省级加市辖区处理_所在市显示直辖市的名称() {
        assertThat(RegionNames.isMunicipalityPart(SHANGHAI_CITY)).isTrue();
        assertThat(RegionNames.isMunicipalityPart(CHONGQING_COUNTY)).isTrue();
        assertThat(RegionNames.isMunicipalityPart(SUZHOU)).isFalse();
        assertThat(RegionNames.fullName(SHANGHAI_CITY, SHANGHAI, null)).isEqualTo("上海市（市辖区）");
        assertThat(RegionNames.fullName(BAOSHAN, SHANGHAI, SHANGHAI_CITY)).isEqualTo("上海市（市辖区） · 宝山区");
        assertThat(RegionNames.fullName(CHONGQING_COUNTY, CHONGQING, null)).isEqualTo("重庆市（县）");
        assertThat(RegionNames.cityDisplayName(SHANGHAI, SHANGHAI_CITY)).isEqualTo("上海市");
        assertThat(RegionNames.cityDisplayName(JIANGSU, SUZHOU)).isEqualTo("苏州市");
    }

    @Test
    void 上级取不到时只用取得到的部分() {
        assertThat(RegionNames.fullName(SUZHOU, null, null)).isEqualTo("苏州市");
        assertThat(RegionNames.fullName(XIANGCHENG, null, null)).isEqualTo("相城区");
        assertThat(RegionNames.cityDisplayName(null, SHANGHAI_CITY)).isEqualTo("市辖区");
    }

    @Test
    void 一批行政区划配全称_上级一次取齐() {
        RegionDirectory directory = directory(JIANGSU, SUZHOU, XIANGCHENG, SHANGHAI, SHANGHAI_CITY, BAOSHAN);

        List<RegionView> views = RegionView.of(List.of(JIANGSU, SUZHOU, XIANGCHENG, SHANGHAI_CITY, BAOSHAN),
                directory);

        assertThat(views).extracting(RegionView::fullName).containsExactly("江苏省", "江苏省 · 苏州市",
                "江苏省 · 苏州市 · 相城区", "上海市（市辖区）", "上海市（市辖区） · 宝山区");
    }

    @Test
    void 上报的行政区划代码归到统计用的省和地级_县级归到上级地级_最细到地级() {
        RegionDirectory directory = directory(JIANGSU, SUZHOU, XIANGCHENG, SHANGHAI, SHANGHAI_CITY, BAOSHAN);

        assertThat(directory.statRegionOf("320507")).contains(new StatRegion("320000", "320500"));
        assertThat(directory.statRegionOf("320500")).contains(new StatRegion("320000", "320500"));
        assertThat(directory.statRegionOf("320000")).contains(new StatRegion("320000", null));
        assertThat(directory.statRegionOf("310113")).contains(new StatRegion("310000", "310100"));
        assertThat(directory.statRegionOf("999999")).isEmpty();
    }

    @Test
    void 层级的上一级() {
        assertThat(RegionLevel.PROVINCE.parent()).isNull();
        assertThat(RegionLevel.CITY.parent()).isEqualTo(RegionLevel.PROVINCE);
        assertThat(RegionLevel.DISTRICT.parent()).isEqualTo(RegionLevel.CITY);
        assertThat(RegionLevel.of(3)).isEqualTo(RegionLevel.DISTRICT);
    }
}
