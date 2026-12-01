package com.sdp.common.params.disclosure;

import java.util.Objects;

/**
 * 一个大类的披露粒度（PRD 08 第 7.1 节“分品类的最细地区、时间、规格层级”“品名以下查询的整周期”）。不可变。
 *
 * @param finestRegion     品名一级及以上最细可查的地区
 * @param finestTime       品名一级及以上最细可查的时间
 * @param specLevel        最细可查的规格层级
 * @param subProductRegion 品名以下层级（材质、规格段、实际取值）可组合的最细地区；不比 finestRegion 细
 * @param wholePeriod      品名以下查询的整周期，也就是品名以下层级可组合的最细时间；不比 finestTime 细
 */
public record DisclosureGranularity(DisclosureRegionGrain finestRegion, DisclosureTimeGrain finestTime,
        DisclosureSpecLevel specLevel, DisclosureRegionGrain subProductRegion, DisclosureWholePeriod wholePeriod) {

    /**
     * 表里没有配置的大类按这一组算：前四项都取最粗的常用档〔自行决定〕，依据是 PV-61
     * “样本稀疏的品类默认更粗（如地区到省、时间到旬）”，品名以下的地区取 N-63 的起步值省。
     * 品名以下查询的整周期取旬：业务方 2026-12-01 确认所有大类都按旬（需求文档 V0.14，N-89；以前这里是月）。
     * 新建的大类在运营给它提交配置并复核生效之前，一直按这一组。
     */
    public static final DisclosureGranularity FALLBACK = new DisclosureGranularity(DisclosureRegionGrain.PROVINCE,
            DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.PRODUCT, DisclosureRegionGrain.PROVINCE,
            DisclosureWholePeriod.TEN_DAY);

    public DisclosureGranularity {
        Objects.requireNonNull(finestRegion, "finestRegion");
        Objects.requireNonNull(finestTime, "finestTime");
        Objects.requireNonNull(specLevel, "specLevel");
        Objects.requireNonNull(subProductRegion, "subProductRegion");
        Objects.requireNonNull(wholePeriod, "wholePeriod");
    }

    /** 品名以下可组合的地区比品名一级的更细。合法的配置里不会这样。 */
    public boolean subProductRegionTooFine() {
        return subProductRegion.finerThan(finestRegion);
    }

    /** 整周期比品名一级的时间粒度更细。合法的配置里不会这样。 */
    public boolean wholePeriodTooFine() {
        return wholePeriod.finerThan(finestTime);
    }

    /**
     * 和全平台的最细地区、时间粒度合并：每一项取两者里较粗的，品名以下的两项跟着不比品名一级细。
     * 大类的配置只能在全平台参数的基础上调粗，不能调细（PG-O11）；全平台参数后来被收紧时，各大类跟着收紧，不用逐个改。
     */
    public DisclosureGranularity cappedBy(DisclosureRegionGrain globalRegion, DisclosureTimeGrain globalTime) {
        DisclosureRegionGrain region = finestRegion.coarser(globalRegion);
        DisclosureTimeGrain time = finestTime.coarser(globalTime);
        DisclosureWholePeriod floor = DisclosureWholePeriod.atLeast(time);
        return new DisclosureGranularity(region, time, specLevel, subProductRegion.coarser(region),
                wholePeriod.finerThan(floor) ? floor : wholePeriod);
    }

    /** 相对 before，有没有哪一项变细了。有一项变细就算放宽披露。 */
    public boolean finerThan(DisclosureGranularity before) {
        return finestRegion.finerThan(before.finestRegion) || finestTime.finerThan(before.finestTime)
                || specLevel.finerThan(before.specLevel) || subProductRegion.finerThan(before.subProductRegion)
                || wholePeriod.finerThan(before.wholePeriod);
    }

    /** 给人看的写法，例如“品名一级：地级市、日；规格层级：规格段；品名以下：省、整月”。 */
    public String describe() {
        return "品名一级：" + finestRegion.label() + "、" + finestTime.label() + "；规格层级：" + specLevel.label()
                + "；品名以下：" + subProductRegion.label() + "、整" + wholePeriod.label();
    }
}
