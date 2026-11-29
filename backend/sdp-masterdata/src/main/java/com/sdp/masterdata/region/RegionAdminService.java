package com.sdp.masterdata.region;

import com.sdp.common.error.BizException;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.region.persistence.biz.JdbcRegionChangeLogStore;
import com.sdp.masterdata.region.persistence.biz.JdbcRegionStore;
import com.sdp.masterdata.region.persistence.biz.JdbcRegionSyncStore;
import com.sdp.masterdata.region.persistence.biz.JdbcWarehouseStore;
import java.util.List;
import java.util.Map;

/**
 * 运营后台“地区与仓库管理”页（PG-O08）里行政区划那一半的查询：地区树、详情、概况、变更日志。
 * 行政区划是国家标准，不提供逐条的新增、修改、删除；要改只能走同步（{@link RegionSyncService}）。
 */
public class RegionAdminService {

    /** 按关键字查找最多返回多少条。 */
    public static final int SEARCH_LIMIT = 200;

    private final JdbcRegionStore regions;
    private final JdbcRegionSyncStore syncs;
    private final JdbcWarehouseStore warehouses;
    private final JdbcRegionChangeLogStore changeLogs;

    public RegionAdminService(JdbcRegionStore regions, JdbcRegionSyncStore syncs, JdbcWarehouseStore warehouses,
            JdbcRegionChangeLogStore changeLogs) {
        this.regions = regions;
        this.syncs = syncs;
        this.warehouses = warehouses;
        this.changeLogs = changeLogs;
    }

    /**
     * 行政区划详情。
     *
     * @param view           行政区划和全称
     * @param parentName     上级的名称；省级没有上级，为 null
     * @param warehouseCount 这个地区里启用和停用的标准仓库数
     */
    public record Detail(RegionView view, String parentName, int warehouseCount) {
    }

    /**
     * 行政区划概况。
     *
     * @param enabledByLevel 各层级启用的代码数
     * @param latest         最新的同步批次，也就是字典现在的版本
     */
    public record Summary(Map<RegionLevel, Integer> enabledByLevel, RegionSyncBatch latest) {
    }

    /**
     * 地区树和级联选择用的列表，按代码升序。给了上级就取它的直接下级；给了关键字就按名称包含或代码开头查找；
     * 都没给就取省级和地级的全部（县级三千多个，要按上级去取）。
     *
     * @param parentCode 上级的代码，可以为 null
     * @param keyword    关键字，可以为 null
     * @param maxLevel   最细到哪一级，可以为 null
     */
    public List<RegionView> list(String parentCode, String keyword, RegionLevel maxLevel) {
        List<Region> found;
        if (parentCode != null && !parentCode.isBlank()) {
            found = regions.children(parentCode);
        } else if (keyword != null && !keyword.isBlank()) {
            found = regions.search(keyword, maxLevel == null ? RegionLevel.DISTRICT : maxLevel, SEARCH_LIMIT);
        } else {
            found = regions.upTo(maxLevel == RegionLevel.PROVINCE ? RegionLevel.PROVINCE : RegionLevel.CITY);
        }
        return RegionView.of(found, regions);
    }

    public Detail detail(String regionCode) {
        Region region = regions.find(regionCode)
                .orElseThrow(() -> new BizException(RegionErrorCode.REGION_NOT_FOUND));
        RegionView view = RegionView.of(List.of(region), regions).get(0);
        String parentName = region.parentCode() == null ? null
                : regions.find(region.parentCode()).map(Region::name).orElse(null);
        int count = warehouses.countByRegion(JdbcWarehouseStore.Scope.of(region.level()), List.of(region.code()))
                .getOrDefault(region.code(), 0);
        return new Detail(view, parentName, count);
    }

    public Summary summary() {
        RegionSyncBatch latest = syncs.latest()
                .orElseThrow(() -> new IllegalStateException("行政区划的初始数据还没有执行（迁移脚本 V46）"));
        return new Summary(regions.countEnabledByLevel(), latest);
    }

    /** 地区与标准仓库的变更日志，从新到旧。 */
    public KeysetPage<RegionChangeLogEntry> changeLogs(String cursor, int pageSize) {
        return changeLogs.page(cursor, pageSize);
    }
}
