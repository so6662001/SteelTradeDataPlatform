package com.sdp.enterprise.listing;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 画像里的所在地问谁：行政区划存不存在、是哪一级、叫什么、上级是谁。
 *
 * <p>企业模块和主数据模块互相不依赖，所以定义成这个小接口：应用里登记一个问行政区划字典的实现；
 * 没有登记时用模块自带的一小份固定清单（{@link InMemoryListingRegionLookup}），只给测试和演示用。
 */
public interface ListingRegionLookup {

    /** 层级。画像只用到省、地两级。 */
    enum Level {
        PROVINCE, CITY, OTHER
    }

    /**
     * @param code       行政区划代码
     * @param name       名称
     * @param level      层级
     * @param parentCode 上级的代码；省级为 null
     * @param enabled    启用没有
     */
    record RegionFacts(String code, String name, Level level, String parentCode, boolean enabled) {
    }

    Optional<RegionFacts> find(String regionCode);

    /** 一次取多个；不存在的不在结果里。 */
    Map<String, RegionFacts> findAll(Collection<String> regionCodes);

    /** 全部启用的省级，按代码升序。 */
    List<RegionFacts> provinces();

    /** 一个省下面启用的地级，按代码升序；没有这个省时返回空。 */
    List<RegionFacts> cities(String provinceCode);
}
