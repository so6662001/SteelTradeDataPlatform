package com.sdp.common.params.disclosure;

import static com.sdp.common.params.disclosure.DisclosureRegionGrain.CITY;
import static com.sdp.common.params.disclosure.DisclosureRegionGrain.PROVINCE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class DisclosureGranularityTest {

    private static final DisclosureGranularity HOT_ROLLED = new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
            DisclosureSpecLevel.SPEC_BAND, CITY, DisclosureWholePeriod.TEN_DAY);

    @Test
    void 整周期只有旬月季年四档_没有日_没有周() {
        assertThat(Arrays.stream(DisclosureWholePeriod.values()).map(Enum::name))
                .containsExactly("TEN_DAY", "MONTH", "QUARTER", "YEAR");
        assertThat(Arrays.stream(DisclosureWholePeriod.values()).map(DisclosureWholePeriod::label))
                .containsExactly("旬", "月", "季", "年");
    }

    @Test
    void 各项的粗细_地区市比省细_时间按长度比_规格层级越深越细() {
        assertThat(CITY.finerThan(PROVINCE)).isTrue();
        assertThat(PROVINCE.finerThan(CITY)).isFalse();
        assertThat(CITY.finerThan(CITY)).isFalse();
        assertThat(CITY.coarser(PROVINCE)).isEqualTo(PROVINCE);

        assertThat(DisclosureTimeGrain.DAY.finerThan(DisclosureTimeGrain.WEEK)).isTrue();
        assertThat(DisclosureTimeGrain.WEEK.finerThan(DisclosureTimeGrain.TEN_DAY)).isTrue();
        assertThat(DisclosureTimeGrain.TEN_DAY.finerThan(DisclosureTimeGrain.MONTH)).isTrue();
        assertThat(DisclosureTimeGrain.MONTH.coarser(DisclosureTimeGrain.DAY)).isEqualTo(DisclosureTimeGrain.MONTH);

        assertThat(DisclosureSpecLevel.SPEC_BAND.finerThan(DisclosureSpecLevel.MATERIAL)).isTrue();
        assertThat(DisclosureSpecLevel.MATERIAL.finerThan(DisclosureSpecLevel.PRODUCT)).isTrue();
        assertThat(DisclosureSpecLevel.PRODUCT.finerThan(DisclosureSpecLevel.PRODUCT)).isFalse();
        assertThat(DisclosureSpecLevel.PRODUCT.belowProduct()).isFalse();
        assertThat(DisclosureSpecLevel.MATERIAL.belowProduct()).isTrue();
    }

    @Test
    void 规格层级和标准化深度对应_品名2_材质3_规格段4() {
        assertThat(DisclosureSpecLevel.PRODUCT.depth()).isEqualTo(2);
        assertThat(DisclosureSpecLevel.MATERIAL.depth()).isEqualTo(3);
        assertThat(DisclosureSpecLevel.SPEC_BAND.depth()).isEqualTo(4);
    }

    @Test
    void 整周期和品名一级的时间粒度比粗细_旬不比日周旬细_比月细() {
        assertThat(DisclosureWholePeriod.TEN_DAY.finerThan(DisclosureTimeGrain.DAY)).isFalse();
        assertThat(DisclosureWholePeriod.TEN_DAY.finerThan(DisclosureTimeGrain.WEEK)).isFalse();
        assertThat(DisclosureWholePeriod.TEN_DAY.finerThan(DisclosureTimeGrain.TEN_DAY)).isFalse();
        assertThat(DisclosureWholePeriod.TEN_DAY.finerThan(DisclosureTimeGrain.MONTH)).isTrue();
        assertThat(DisclosureWholePeriod.MONTH.finerThan(DisclosureTimeGrain.MONTH)).isFalse();

        assertThat(DisclosureWholePeriod.atLeast(DisclosureTimeGrain.DAY)).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(DisclosureWholePeriod.atLeast(DisclosureTimeGrain.WEEK)).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(DisclosureWholePeriod.atLeast(DisclosureTimeGrain.TEN_DAY))
                .isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(DisclosureWholePeriod.atLeast(DisclosureTimeGrain.MONTH)).isEqualTo(DisclosureWholePeriod.MONTH);
    }

    @Test
    void 五项都必须有() {
        assertThatNullPointerException().isThrownBy(() -> new DisclosureGranularity(null, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.PRODUCT, PROVINCE, DisclosureWholePeriod.MONTH));
        assertThatNullPointerException().isThrownBy(() -> new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.PRODUCT, PROVINCE, null));
    }

    @Test
    void 品名以下比品名一级细的看得出来() {
        DisclosureGranularity regionTooFine = new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.MATERIAL, CITY, DisclosureWholePeriod.MONTH);
        DisclosureGranularity periodTooFine = new DisclosureGranularity(CITY, DisclosureTimeGrain.MONTH,
                DisclosureSpecLevel.MATERIAL, PROVINCE, DisclosureWholePeriod.TEN_DAY);

        assertThat(regionTooFine.subProductRegionTooFine()).isTrue();
        assertThat(regionTooFine.wholePeriodTooFine()).isFalse();
        assertThat(periodTooFine.wholePeriodTooFine()).isTrue();
        assertThat(periodTooFine.subProductRegionTooFine()).isFalse();
        assertThat(HOT_ROLLED.subProductRegionTooFine()).isFalse();
        assertThat(HOT_ROLLED.wholePeriodTooFine()).isFalse();
    }

    @Test
    void 和全平台参数合并_每一项取较粗的_全平台不比大类粗时不变() {
        assertThat(HOT_ROLLED.cappedBy(CITY, DisclosureTimeGrain.DAY)).isEqualTo(HOT_ROLLED);

        DisclosureGranularity coarse = new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY,
                DisclosureSpecLevel.PRODUCT, PROVINCE, DisclosureWholePeriod.QUARTER);
        assertThat(coarse.cappedBy(CITY, DisclosureTimeGrain.DAY)).isEqualTo(coarse);
    }

    @Test
    void 和全平台参数合并_全平台收紧到省和月时_品名以下的地区和整周期跟着不比品名一级细() {
        DisclosureGranularity capped = HOT_ROLLED.cappedBy(PROVINCE, DisclosureTimeGrain.MONTH);

        assertThat(capped).isEqualTo(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.MONTH,
                DisclosureSpecLevel.SPEC_BAND, PROVINCE, DisclosureWholePeriod.MONTH));
        assertThat(capped.subProductRegionTooFine()).isFalse();
        assertThat(capped.wholePeriodTooFine()).isFalse();
    }

    @Test
    void 和全平台参数合并_任何组合的结果都不比两边细() {
        for (DisclosureRegionGrain region : DisclosureRegionGrain.values()) {
            for (DisclosureTimeGrain time : DisclosureTimeGrain.values()) {
                for (DisclosureRegionGrain sub : DisclosureRegionGrain.values()) {
                    for (DisclosureWholePeriod whole : DisclosureWholePeriod.values()) {
                        DisclosureGranularity value = new DisclosureGranularity(region, time,
                                DisclosureSpecLevel.MATERIAL, sub, whole);
                        for (DisclosureRegionGrain globalRegion : DisclosureRegionGrain.values()) {
                            for (DisclosureTimeGrain globalTime : DisclosureTimeGrain.values()) {
                                DisclosureGranularity capped = value.cappedBy(globalRegion, globalTime);
                                assertThat(capped.finerThan(value)).as("%s 合并 %s %s", value, globalRegion, globalTime)
                                        .isFalse();
                                assertThat(capped.finestRegion().finerThan(globalRegion)).isFalse();
                                assertThat(capped.finestTime().finerThan(globalTime)).isFalse();
                                assertThat(capped.subProductRegion().finerThan(capped.finestRegion())).isFalse();
                                assertThat(capped.wholePeriod().finerThan(capped.finestTime())).isFalse();
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void 有一项变细就算变细_哪怕别的项变粗了() {
        DisclosureGranularity before = new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY,
                DisclosureSpecLevel.MATERIAL, PROVINCE, DisclosureWholePeriod.MONTH);

        assertThat(before.finerThan(before)).isFalse();
        assertThat(new DisclosureGranularity(CITY, DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.MATERIAL,
                PROVINCE, DisclosureWholePeriod.MONTH).finerThan(before)).isTrue();
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.DAY, DisclosureSpecLevel.MATERIAL,
                PROVINCE, DisclosureWholePeriod.MONTH).finerThan(before)).isTrue();
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.SPEC_BAND,
                PROVINCE, DisclosureWholePeriod.MONTH).finerThan(before)).isTrue();
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.MATERIAL,
                PROVINCE, DisclosureWholePeriod.TEN_DAY).finerThan(before)).isTrue();
        // 整周期变细、规格层级变粗：仍然算变细
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.PRODUCT,
                PROVINCE, DisclosureWholePeriod.TEN_DAY).finerThan(before)).isTrue();
        // 只变粗
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.MONTH, DisclosureSpecLevel.PRODUCT,
                PROVINCE, DisclosureWholePeriod.YEAR).finerThan(before)).isFalse();
    }

    @Test
    void 没有配置的大类_前四项按最粗的一组_整周期和别的大类一样是旬() {
        // 整周期：需求文档 V0.14（业务方 2026-12-01 确认）所有大类都按旬，以前这里是月
        assertThat(DisclosureGranularity.FALLBACK).isEqualTo(new DisclosureGranularity(PROVINCE,
                DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.PRODUCT, PROVINCE, DisclosureWholePeriod.TEN_DAY));
        assertThat(DisclosureGranularity.FALLBACK.wholePeriodTooFine()).isFalse();
        CategoryDisclosureGranularity fallback = CategoryDisclosureGranularity.fallback("NEW_CATEGORY");
        assertThat(fallback.initial()).isTrue();
        assertThat(fallback.versionNo()).isZero();
        assertThat(fallback.effectiveFrom()).isNull();
        assertThat(fallback.changeId()).isNull();
    }

    @Test
    void 给人看的写法() {
        assertThat(HOT_ROLLED.describe()).isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：地级市、整旬");
    }

    @Test
    void 快照_按大类取配置_没有的大类用最粗的一组_实际起作用的是和全平台合并以后的() {
        LocalDateTime loadedAt = LocalDateTime.of(2026, 11, 30, 10, 0);
        DisclosureGranularitySnapshot snapshot = new DisclosureGranularitySnapshot(List.of(
                new CategoryDisclosureGranularity("HOT_ROLLED_COIL", HOT_ROLLED, 3,
                        LocalDateTime.of(2026, 11, 1, 0, 0), 77L),
                new CategoryDisclosureGranularity("PIPE", DisclosureGranularity.FALLBACK, 0, null, null)),
                PROVINCE, DisclosureTimeGrain.DAY, loadedAt);

        assertThat(snapshot.configured("HOT_ROLLED_COIL").granularity()).isEqualTo(HOT_ROLLED);
        assertThat(snapshot.configured("HOT_ROLLED_COIL").initial()).isFalse();
        assertThat(snapshot.effective("HOT_ROLLED_COIL")).isEqualTo(new DisclosureGranularity(PROVINCE,
                DisclosureTimeGrain.DAY, DisclosureSpecLevel.SPEC_BAND, PROVINCE, DisclosureWholePeriod.TEN_DAY));
        assertThat(snapshot.configured("NO_SUCH").granularity()).isEqualTo(DisclosureGranularity.FALLBACK);
        assertThat(snapshot.configured("NO_SUCH").versionNo()).isZero();
        assertThat(snapshot.effective("NO_SUCH")).isEqualTo(DisclosureGranularity.FALLBACK);
        assertThat(snapshot.all()).hasSize(2);
        assertThat(snapshot.revision()).isEqualTo(3);
        assertThat(snapshot.globalRegion()).isEqualTo(PROVINCE);
        assertThat(snapshot.globalTime()).isEqualTo(DisclosureTimeGrain.DAY);
        assertThat(snapshot.loadedAt()).isEqualTo(loadedAt);
    }
}
