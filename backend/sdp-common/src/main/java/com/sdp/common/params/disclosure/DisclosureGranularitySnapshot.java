package com.sdp.common.params.disclosure;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 某一时刻读到的各大类现行的披露粒度，连同那一时刻全平台的最细地区、时间粒度和“品名以下查询的整周期”的全平台默认值。不可变。
 *
 * <p>要在一段处理里前后一致地用（一次查询、一个发布批次），在开始时取一份，全程用它，
 * 并把 {@link #revision()} 记进结果里，以后查得到当时用的是哪一版。
 */
public final class DisclosureGranularitySnapshot {

    private final Map<String, CategoryDisclosureGranularity> byCategory;
    private final DisclosureRegionGrain globalRegion;
    private final DisclosureTimeGrain globalTime;
    private final DisclosureWholePeriod defaultWholePeriod;
    private final int revision;
    private final LocalDateTime loadedAt;

    public DisclosureGranularitySnapshot(Collection<CategoryDisclosureGranularity> rows,
            DisclosureRegionGrain globalRegion, DisclosureTimeGrain globalTime,
            DisclosureWholePeriod defaultWholePeriod, LocalDateTime loadedAt) {
        Map<String, CategoryDisclosureGranularity> map = new LinkedHashMap<>();
        int sum = 0;
        for (CategoryDisclosureGranularity row : rows) {
            map.put(row.categoryCode(), row);
            sum += row.versionNo();
        }
        this.byCategory = Map.copyOf(map);
        this.globalRegion = Objects.requireNonNull(globalRegion, "globalRegion");
        this.globalTime = Objects.requireNonNull(globalTime, "globalTime");
        this.defaultWholePeriod = Objects.requireNonNull(defaultWholePeriod, "defaultWholePeriod");
        this.revision = sum;
        this.loadedAt = loadedAt;
    }

    /**
     * 这个大类自己的配置；表里没有的大类是 {@link CategoryDisclosureGranularity#fallback}。
     * 里面的整周期是单独设的值，没有单独设的为空；品名以下可组合的地区是配置里写的（历史上可能是省、地级市）。
     * 只给配置页面和历史用，判断查询用 {@link #effective}。
     */
    public CategoryDisclosureGranularity configured(String categoryCode) {
        CategoryDisclosureGranularity row = byCategory.get(categoryCode);
        return row != null ? row : CategoryDisclosureGranularity.fallback(categoryCode);
    }

    /**
     * 这个大类实际执行的披露粒度：自己的配置和全平台的最细地区、时间粒度合并以后的结果（每一项取较粗的）。
     * 判断一个查询的地区、时间、规格层级够不够粗，用这个，不要用 {@link #configured}。
     *
     * <p>里面的整周期（{@link DisclosureGranularity#wholePeriod()}，一定有值）是实际执行的：全平台默认值、
     * 这个大类单独设的值、不比品名一级的最细时间粒度细的最细整周期，三者里最粗的。没有单独设的大类跟默认值；
     * 单独设的比默认值细的按默认值执行。品名以下可组合的地区一定是全国。
     */
    public DisclosureGranularity effective(String categoryCode) {
        return configured(categoryCode).granularity().cappedBy(globalRegion, globalTime, defaultWholePeriod);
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

    /** 那一时刻“品名以下查询的整周期”的全平台默认值（平台参数 disclosure.wholePeriod）。 */
    public DisclosureWholePeriod defaultWholePeriod() {
        return defaultWholePeriod;
    }

    /** 这一套配置的修订号：各大类版本号之和，任何一个大类有新版本生效它就变大。不含全平台参数的版本
     * （整周期的全平台默认值变了它不变，要连同 ParamSnapshot.revision() 一起记）。 */
    public int revision() {
        return revision;
    }

    /** 这份快照是什么时候从库里读的。 */
    public LocalDateTime loadedAt() {
        return loadedAt;
    }
}
