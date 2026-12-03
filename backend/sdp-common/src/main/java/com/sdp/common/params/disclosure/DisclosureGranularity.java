package com.sdp.common.params.disclosure;

import java.util.Objects;

/**
 * 一个大类的披露粒度（PRD 08 第 7.1 节“分品类的最细地区、时间、规格层级”“品名以下查询的整周期”）。不可变。
 *
 * <p>同一个类型有两种用法，区别只在 {@code wholePeriod} 能不能为空：
 * <ul>
 *   <li>大类自己的配置（{@link DisclosureGranularitySnapshot#configured}、历史版本、变更单的内容）：
 *       {@code wholePeriod} 为空表示这个大类没有单独设整周期，跟全平台默认值。</li>
 *   <li>实际执行的（{@link DisclosureGranularitySnapshot#effective}，由 {@link #cappedBy} 算出）：
 *       五项都有值，{@code subProductRegion} 一定是全国，{@code wholePeriod} 是默认值、单独设的值、
 *       品名一级的最细时间粒度三者里最粗的。判断一个查询合不合要求只用这一种。</li>
 * </ul>
 *
 * @param finestRegion     品名一级及以上最细可查的地区
 * @param finestTime       品名一级及以上最细可查的时间
 * @param specLevel        最细可查的规格层级
 * @param subProductRegion 品名以下层级（材质、规格段、实际取值）可组合的地区；只能是全国，历史版本里可能是省、地级市
 * @param wholePeriod      品名以下查询的整周期，也就是品名以下层级可组合的最细时间。大类自己的配置里为空表示不单独设
 */
public record DisclosureGranularity(DisclosureRegionGrain finestRegion, DisclosureTimeGrain finestTime,
        DisclosureSpecLevel specLevel, DisclosureSubProductRegion subProductRegion, DisclosureWholePeriod wholePeriod) {

    /**
     * 表里没有配置的大类按这一组算：前三项都取最粗的常用档〔自行决定〕，依据是 PV-61
     * “样本稀疏的品类默认更粗（如地区到省、时间到旬）”。品名以下可组合的地区只能是全国（需求文档 21.21）。
     * 品名以下查询的整周期不单独设，跟全平台默认值（需求文档 21.23；默认值的起步值是旬，N-89）。
     * 新建的大类在运营给它提交配置并复核生效之前，一直按这一组。
     */
    public static final DisclosureGranularity FALLBACK = new DisclosureGranularity(DisclosureRegionGrain.PROVINCE,
            DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.PRODUCT, DisclosureSubProductRegion.NATIONAL, null);

    public DisclosureGranularity {
        Objects.requireNonNull(finestRegion, "finestRegion");
        Objects.requireNonNull(finestTime, "finestTime");
        Objects.requireNonNull(specLevel, "specLevel");
        Objects.requireNonNull(subProductRegion, "subProductRegion");
    }

    /** 这个大类有没有单独设整周期。没有单独设的跟全平台默认值。 */
    public boolean wholePeriodSet() {
        return wholePeriod != null;
    }

    /** 单独设的整周期比品名一级的时间粒度更细。合法的配置里不会这样；没有单独设的不算。 */
    public boolean wholePeriodTooFine() {
        return wholePeriod != null && wholePeriod.finerThan(finestTime);
    }

    /** 单独设的整周期比全平台默认值更细（旬比月细、月比季细、季比年细）。没有单独设的不算。 */
    public boolean wholePeriodFinerThan(DisclosureWholePeriod defaultWholePeriod) {
        return wholePeriod != null && wholePeriod.finerThan(defaultWholePeriod);
    }

    /**
     * 这份配置在这个全平台默认值下实际执行的整周期：默认值、单独设的值（有的话）、
     * 不比品名一级的最细时间粒度细的最细整周期，三者里最粗的。
     * 永远不会比默认值细：默认值改粗的变更生效时，单独设得更细的大类在同一个事务里随它变粗
     * （业务方 2026-12-03 确认，OQ-351；sdp-params 的 DisclosureWholePeriodFollowUp），正常情况下配置里不会有比默认值细的；
     * 这里仍取更粗的，是为了万一有（以前留下的、两条变更同时生效互相看不到的）也不出更细的数。
     */
    public DisclosureWholePeriod executedWholePeriod(DisclosureWholePeriod defaultWholePeriod) {
        Objects.requireNonNull(defaultWholePeriod, "defaultWholePeriod");
        DisclosureWholePeriod period = defaultWholePeriod.coarser(DisclosureWholePeriod.atLeast(finestTime));
        return wholePeriod == null ? period : period.coarser(wholePeriod);
    }

    /**
     * 实际执行的披露粒度：和全平台的最细地区、时间粒度合并（每一项取两者里较粗的），整周期取
     * {@link #executedWholePeriod}，品名以下可组合的地区固定是全国（不管这份配置里写的是什么）。
     * 大类的配置只能在全平台参数的基础上调粗，不能调细（PG-O11）；全平台参数后来被收紧时，各大类跟着收紧，不用逐个改。
     */
    public DisclosureGranularity cappedBy(DisclosureRegionGrain globalRegion, DisclosureTimeGrain globalTime,
            DisclosureWholePeriod defaultWholePeriod) {
        DisclosureRegionGrain region = finestRegion.coarser(globalRegion);
        DisclosureTimeGrain time = finestTime.coarser(globalTime);
        DisclosureWholePeriod period = executedWholePeriod(defaultWholePeriod)
                .coarser(DisclosureWholePeriod.atLeast(time));
        return new DisclosureGranularity(region, time, specLevel, DisclosureSubProductRegion.NATIONAL, period);
    }

    /**
     * 相对 before，有没有哪一项变细了。有一项变细就算放宽披露。
     * 整周期比的是在这个全平台默认值下各自实际执行的值：从单独设改成不单独设、实际执行的变细了，算变细。
     */
    public boolean finerThan(DisclosureGranularity before, DisclosureWholePeriod defaultWholePeriod) {
        return finestRegion.finerThan(before.finestRegion) || finestTime.finerThan(before.finestTime)
                || specLevel.finerThan(before.specLevel) || subProductRegion.finerThan(before.subProductRegion)
                || executedWholePeriod(defaultWholePeriod).finerThan(before.executedWholePeriod(defaultWholePeriod));
    }

    /** 给人看的写法，例如“品名一级：地级市、日；规格层级：规格段；品名以下：全国、整月”。 */
    public String describe() {
        return "品名一级：" + finestRegion.label() + "、" + finestTime.label() + "；规格层级：" + specLevel.label()
                + "；品名以下：" + subProductRegion.label() + "、"
                + (wholePeriod == null ? "整周期跟全平台默认值" : "整" + wholePeriod.label());
    }
}
