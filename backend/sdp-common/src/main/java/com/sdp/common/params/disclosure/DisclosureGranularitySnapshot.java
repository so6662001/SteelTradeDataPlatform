package com.sdp.common.params.disclosure;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 某一时刻读到的各大类现行的披露粒度，连同那一时刻全平台的最细地区、时间粒度。不可变。
 *
 * <p>要在一段处理里前后一致地用（一次查询、一个发布批次），在开始时取一份，全程用它，
 * 并把 {@link #revision()} 记进结果里，以后查得到当时用的是哪一版。
 */
public final class DisclosureGranularitySnapshot {

    private final Map<String, CategoryDisclosureGranularity> byCategory;
    private final DisclosureRegionGrain globalRegion;
    private final DisclosureTimeGrain globalTime;
    private final int revision;
    private final LocalDateTime loadedAt;

    public DisclosureGranularitySnapshot(Collection<CategoryDisclosureGranularity> rows,
            DisclosureRegionGrain globalRegion, DisclosureTimeGrain globalTime, LocalDateTime loadedAt) {
        Map<String, CategoryDisclosureGranularity> map = new LinkedHashMap<>();
        int sum = 0;
        for (CategoryDisclosureGranularity row : rows) {
            map.put(row.categoryCode(), row);
            sum += row.versionNo();
        }
        this.byCategory = Map.copyOf(map);
        this.globalRegion = globalRegion;
        this.globalTime = globalTime;
        this.revision = sum;
        this.loadedAt = loadedAt;
    }

    /** 这个大类自己的配置；表里没有的大类是 {@link CategoryDisclosureGranularity#fallback}。 */
    public CategoryDisclosureGranularity configured(String categoryCode) {
        CategoryDisclosureGranularity row = byCategory.get(categoryCode);
        return row != null ? row : CategoryDisclosureGranularity.fallback(categoryCode);
    }

    /**
     * 这个大类实际起作用的披露粒度：自己的配置和全平台的最细地区、时间粒度合并以后的结果（每一项取较粗的）。
     * 判断一个查询的地区、时间、规格层级够不够粗，用这个，不要用 {@link #configured}。
     */
    public DisclosureGranularity effective(String categoryCode) {
        return configured(categoryCode).granularity().cappedBy(globalRegion, globalTime);
    }

    /** 表里有配置的全部大类。 */
    public List<CategoryDisclosureGranularity> all() {
        return List.copyOf(byCategory.values());
    }

    /** 那一时刻全平台的最细地区粒度。 */
    public DisclosureRegionGrain globalRegion() {
        return globalRegion;
    }

    /** 那一时刻全平台的最细时间粒度。 */
    public DisclosureTimeGrain globalTime() {
        return globalTime;
    }

    /** 这一套配置的修订号：各大类版本号之和，任何一个大类有新版本生效它就变大。不含全平台参数的版本。 */
    public int revision() {
        return revision;
    }

    /** 这份快照是什么时候从库里读的。 */
    public LocalDateTime loadedAt() {
        return loadedAt;
    }
}
