package com.sdp.masterdata.region;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 行政区划字典的查询入口。配置了业务库的应用里自动有一个（表级只读授权要另外给，见 backend/README.md“地区与标准仓库”）。
 *
 * <p>停用的代码也查得到（撤并后只停用、不删除），用的地方按 {@link Region#status()} 自己判断。
 */
public interface RegionDirectory {

    Optional<Region> find(String regionCode);

    /** 一次取多个代码，返回“代码到行政区划”；不存在的代码不在结果里。 */
    Map<String, Region> findAll(Collection<String> regionCodes);

    /** 一个代码的直接下级，按代码升序。 */
    List<Region> children(String parentCode);

    /** 到某一级为止的全部代码，按代码升序。到县级有三千多个，一般只取到地级。 */
    List<Region> upTo(RegionLevel maxLevel);

    /**
     * 按名称里包含的字、或者代码的开头几位查找，按代码升序。
     *
     * @param limit 最多返回多少个
     */
    List<Region> search(String keyword, RegionLevel maxLevel, int limit);

    /**
     * 把一个行政区划代码归到统计用的省、地级：县级归到它的上级地级，地级就是自己，省级只有省。
     * 上报的数据自带行政区划代码时（开放接口的 warehouseRegionCode）用它。代码不存在时返回空。
     *
     * <p>销量、库存的地区口径按仓库所在地（已确认 D-20）：有标准仓库时用
     * {@link WarehouseDirectory#statRegionOf(long)}，不用这个方法。
     */
    default Optional<StatRegion> statRegionOf(String regionCode) {
        Optional<Region> found = find(regionCode);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Region region = found.get();
        switch (region.level()) {
            case PROVINCE:
                return Optional.of(new StatRegion(region.code(), null));
            case CITY:
                return Optional.of(new StatRegion(region.parentCode(), region.code()));
            default:
                return find(region.parentCode()).map(city -> new StatRegion(city.parentCode(), city.code()));
        }
    }
}
