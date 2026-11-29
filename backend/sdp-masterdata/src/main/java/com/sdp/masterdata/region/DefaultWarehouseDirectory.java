package com.sdp.masterdata.region;

import com.sdp.masterdata.region.persistence.biz.JdbcWarehouseStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link WarehouseDirectory} 的实现：直接查业务库，不带缓存（字典的多级缓存是 T-M1-06 的事）。
 */
public final class DefaultWarehouseDirectory implements WarehouseDirectory {

    /** 沿合并关系最多找几层。合并时已经把关系压成一层，这里只是防着数据不对时转圈。 */
    private static final int MAX_MERGE_HOPS = 8;

    private final JdbcWarehouseStore store;

    public DefaultWarehouseDirectory(JdbcWarehouseStore store) {
        this.store = store;
    }

    @Override
    public Optional<Warehouse> find(long warehouseId) {
        return store.find(warehouseId);
    }

    @Override
    public Optional<WarehouseLocation> locate(long warehouseId) {
        Optional<Warehouse> current = store.find(warehouseId);
        for (int hop = 0; hop < MAX_MERGE_HOPS && current.isPresent() && current.get().merged()
                && current.get().mergedIntoId() != null; hop++) {
            Optional<Warehouse> next = store.find(current.get().mergedIntoId());
            if (next.isEmpty()) {
                break;
            }
            current = next;
        }
        return current.map(row -> new WarehouseLocation(row.warehouseId(), row.warehouseCode(), row.provinceCode(),
                row.cityCode(), row.districtCode()));
    }

    @Override
    public List<WarehouseMatch> matchByName(String rawName, String cityCode, boolean includeDisabled) {
        String norm = WarehouseNames.normalize(rawName);
        if (norm.isEmpty()) {
            return List.of();
        }
        List<WarehouseAlias> words = store.match(norm, cityCode == null || cityCode.isBlank() ? null : cityCode);
        if (words.isEmpty()) {
            return List.of();
        }
        Map<Long, Warehouse> warehouses = store.findAll(words.stream().map(WarehouseAlias::warehouseId).toList());
        List<WarehouseMatch> matches = new ArrayList<>();
        for (WarehouseAlias word : words) {
            Warehouse row = warehouses.get(word.warehouseId());
            if (row != null && (row.enabled() || includeDisabled && row.status() == WarehouseStatus.DISABLED)) {
                matches.add(new WarehouseMatch(row, word.kind()));
            }
        }
        matches.sort(Comparator.comparing(match -> match.warehouse().warehouseCode()));
        return matches;
    }
}
