package com.sdp.common.params.disclosure;

import static com.sdp.common.params.disclosure.DisclosureRegionGrain.CITY;
import static com.sdp.common.params.disclosure.DisclosureRegionGrain.PROVINCE;
import static com.sdp.common.params.disclosure.DisclosureSubProductRegion.NATIONAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class DisclosureGranularityTest {

    private static final DisclosureGranularity HOT_ROLLED = new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
            DisclosureSpecLevel.SPEC_BAND, NATIONAL, null);

    @Test
    void 整周期只有旬月季年四档_没有日_没有周() {
        assertThat(Arrays.stream(DisclosureWholePeriod.values()).map(Enum::name))
                .containsExactly("TEN_DAY", "MONTH", "QUARTER", "YEAR");
        assertThat(Arrays.stream(DisclosureWholePeriod.values()).map(DisclosureWholePeriod::label))
                .containsExactly("旬", "月", "季", "年");
    }

    @Test
    void 品名以下可组合的地区_只有全国能选_省和地级市只为读历史留着() {
        assertThat(Arrays.stream(DisclosureSubProductRegion.values()).map(Enum::name))
                .containsExactly("CITY", "PROVINCE", "NATIONAL");
        assertThat(Arrays.stream(DisclosureSubProductRegion.values()).filter(DisclosureSubProductRegion::selectable))
                .containsExactly(NATIONAL);
        assertThat(NATIONAL.label()).isEqualTo("全国");
        assertThat(DisclosureSubProductRegion.CITY.finerThan(DisclosureSubProductRegion.PROVINCE)).isTrue();
        assertThat(DisclosureSubProductRegion.PROVINCE.finerThan(NATIONAL)).isTrue();
        assertThat(NATIONAL.finerThan(NATIONAL)).isFalse();
        assertThat(NATIONAL.finerThan(DisclosureSubProductRegion.PROVINCE)).isFalse();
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
    void 整周期之间比粗细_旬比月细_月比季细_季比年细_取较粗的() {
        assertThat(DisclosureWholePeriod.TEN_DAY.finerThan(DisclosureWholePeriod.MONTH)).isTrue();
        assertThat(DisclosureWholePeriod.MONTH.finerThan(DisclosureWholePeriod.QUARTER)).isTrue();
        assertThat(DisclosureWholePeriod.QUARTER.finerThan(DisclosureWholePeriod.YEAR)).isTrue();
        assertThat(DisclosureWholePeriod.MONTH.finerThan(DisclosureWholePeriod.MONTH)).isFalse();
        assertThat(DisclosureWholePeriod.YEAR.finerThan(DisclosureWholePeriod.TEN_DAY)).isFalse();
        for (DisclosureWholePeriod a : DisclosureWholePeriod.values()) {
            for (DisclosureWholePeriod b : DisclosureWholePeriod.values()) {
                DisclosureWholePeriod coarser = a.coarser(b);
                assertThat(coarser.ordinal()).as("%s、%s", a, b).isEqualTo(Math.max(a.ordinal(), b.ordinal()));
            }
        }
    }

    @Test
    void 前四项都必须有_整周期可以不单独设() {
        assertThatNullPointerException().isThrownBy(() -> new DisclosureGranularity(null, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.PRODUCT, NATIONAL, DisclosureWholePeriod.MONTH));
        assertThatNullPointerException().isThrownBy(() -> new DisclosureGranularity(CITY, null,
                DisclosureSpecLevel.PRODUCT, NATIONAL, DisclosureWholePeriod.MONTH));
        assertThatNullPointerException().isThrownBy(() -> new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
                null, NATIONAL, DisclosureWholePeriod.MONTH));
        assertThatNullPointerException().isThrownBy(() -> new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.PRODUCT, null, DisclosureWholePeriod.MONTH));

        DisclosureGranularity notSet = new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.PRODUCT, NATIONAL, null);
        assertThat(notSet.wholePeriodSet()).isFalse();
        assertThat(notSet.wholePeriod()).isNull();
        assertThat(new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY, DisclosureSpecLevel.PRODUCT, NATIONAL,
                DisclosureWholePeriod.TEN_DAY).wholePeriodSet()).isTrue();
    }

    @Test
    void 单独设的整周期比品名一级细的看得出来_没有单独设的不算() {
        DisclosureGranularity periodTooFine = new DisclosureGranularity(CITY, DisclosureTimeGrain.MONTH,
                DisclosureSpecLevel.MATERIAL, NATIONAL, DisclosureWholePeriod.TEN_DAY);
        DisclosureGranularity notSet = new DisclosureGranularity(CITY, DisclosureTimeGrain.MONTH,
                DisclosureSpecLevel.MATERIAL, NATIONAL, null);

        assertThat(periodTooFine.wholePeriodTooFine()).isTrue();
        assertThat(notSet.wholePeriodTooFine()).isFalse();
        assertThat(HOT_ROLLED.wholePeriodTooFine()).isFalse();
    }

    @Test
    void 单独设的整周期比默认值细的看得出来_一样粗和更粗的不算_没有单独设的不算() {
        assertThat(own(DisclosureWholePeriod.TEN_DAY).wholePeriodFinerThan(DisclosureWholePeriod.MONTH)).isTrue();
        assertThat(own(DisclosureWholePeriod.MONTH).wholePeriodFinerThan(DisclosureWholePeriod.QUARTER)).isTrue();
        assertThat(own(DisclosureWholePeriod.QUARTER).wholePeriodFinerThan(DisclosureWholePeriod.YEAR)).isTrue();
        assertThat(own(DisclosureWholePeriod.MONTH).wholePeriodFinerThan(DisclosureWholePeriod.MONTH)).isFalse();
        assertThat(own(DisclosureWholePeriod.YEAR).wholePeriodFinerThan(DisclosureWholePeriod.MONTH)).isFalse();
        assertThat(own(null).wholePeriodFinerThan(DisclosureWholePeriod.YEAR)).isFalse();
    }

    private static DisclosureGranularity own(DisclosureWholePeriod wholePeriod) {
        return new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY, DisclosureSpecLevel.SPEC_BAND, NATIONAL,
                wholePeriod);
    }

    @Test
    void 实际执行的整周期_没有单独设的跟默认值() {
        for (DisclosureWholePeriod defaultValue : DisclosureWholePeriod.values()) {
            assertThat(own(null).executedWholePeriod(defaultValue)).isEqualTo(defaultValue);
        }
    }

    @Test
    void 实际执行的整周期_单独设的比默认值粗按单独设的_比默认值细按默认值() {
        assertThat(own(DisclosureWholePeriod.QUARTER).executedWholePeriod(DisclosureWholePeriod.TEN_DAY))
                .isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(own(DisclosureWholePeriod.MONTH).executedWholePeriod(DisclosureWholePeriod.MONTH))
                .isEqualTo(DisclosureWholePeriod.MONTH);
        // 默认值后来改粗了：单独设的旬比默认值月细，按月执行
        assertThat(own(DisclosureWholePeriod.TEN_DAY).executedWholePeriod(DisclosureWholePeriod.MONTH))
                .isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(own(DisclosureWholePeriod.MONTH).executedWholePeriod(DisclosureWholePeriod.YEAR))
                .isEqualTo(DisclosureWholePeriod.YEAR);
    }

    @Test
    void 实际执行的整周期_任何组合都是默认值和单独设的值里更粗的_并且不比品名一级的时间粒度细() {
        for (DisclosureTimeGrain time : DisclosureTimeGrain.values()) {
            for (DisclosureWholePeriod defaultValue : DisclosureWholePeriod.values()) {
                List<DisclosureWholePeriod> owns = new java.util.ArrayList<>(List.of(DisclosureWholePeriod.values()));
                owns.add(null);
                for (DisclosureWholePeriod own : owns) {
                    DisclosureGranularity value = new DisclosureGranularity(CITY, time,
                            DisclosureSpecLevel.MATERIAL, NATIONAL, own);
                    DisclosureWholePeriod executed = value.executedWholePeriod(defaultValue);
                    DisclosureWholePeriod expected = own == null ? defaultValue : defaultValue.coarser(own);
                    expected = expected.coarser(DisclosureWholePeriod.atLeast(time));
                    assertThat(executed).as("%s 默认 %s 单独设 %s", time, defaultValue, own).isEqualTo(expected);
                    assertThat(executed.finerThan(defaultValue)).isFalse();
                    assertThat(executed.finerThan(time)).isFalse();
                    if (own != null) {
                        assertThat(executed.finerThan(own)).isFalse();
                    }
                }
            }
        }
    }

    @Test
    void 和全平台参数合并_每一项取较粗的_全平台不比大类粗时前三项不变_整周期填上实际执行的() {
        assertThat(HOT_ROLLED.cappedBy(CITY, DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY))
                .isEqualTo(new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY, DisclosureSpecLevel.SPEC_BAND,
                        NATIONAL, DisclosureWholePeriod.TEN_DAY));

        DisclosureGranularity coarse = new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY,
                DisclosureSpecLevel.PRODUCT, NATIONAL, DisclosureWholePeriod.QUARTER);
        assertThat(coarse.cappedBy(CITY, DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY)).isEqualTo(coarse);
    }

    @Test
    void 和全平台参数合并_全平台收紧到省和月时_整周期跟着不比品名一级细() {
        DisclosureGranularity capped = HOT_ROLLED.cappedBy(PROVINCE, DisclosureTimeGrain.MONTH,
                DisclosureWholePeriod.TEN_DAY);

        assertThat(capped).isEqualTo(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.MONTH,
                DisclosureSpecLevel.SPEC_BAND, NATIONAL, DisclosureWholePeriod.MONTH));
        assertThat(capped.wholePeriodTooFine()).isFalse();
    }

    @Test
    void 和全平台参数合并_品名以下可组合的地区不管配置里写的是什么_实际执行的都是全国() {
        for (DisclosureSubProductRegion stored : DisclosureSubProductRegion.values()) {
            for (DisclosureRegionGrain globalRegion : DisclosureRegionGrain.values()) {
                DisclosureGranularity legacy = new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
                        DisclosureSpecLevel.SPEC_BAND, stored, DisclosureWholePeriod.TEN_DAY);
                assertThat(legacy.cappedBy(globalRegion, DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY)
                        .subProductRegion()).as("%s 合并 %s", stored, globalRegion).isEqualTo(NATIONAL);
            }
        }
    }

    @Test
    void 和全平台参数合并_任何组合的结果都不比两边细_整周期一定有值_地区一定是全国() {
        List<DisclosureWholePeriod> owns = new java.util.ArrayList<>(List.of(DisclosureWholePeriod.values()));
        owns.add(null);
        for (DisclosureRegionGrain region : DisclosureRegionGrain.values()) {
            for (DisclosureTimeGrain time : DisclosureTimeGrain.values()) {
                for (DisclosureSubProductRegion sub : DisclosureSubProductRegion.values()) {
                    for (DisclosureWholePeriod whole : owns) {
                        DisclosureGranularity value = new DisclosureGranularity(region, time,
                                DisclosureSpecLevel.MATERIAL, sub, whole);
                        for (DisclosureRegionGrain globalRegion : DisclosureRegionGrain.values()) {
                            for (DisclosureTimeGrain globalTime : DisclosureTimeGrain.values()) {
                                for (DisclosureWholePeriod defaultValue : DisclosureWholePeriod.values()) {
                                    DisclosureGranularity capped = value.cappedBy(globalRegion, globalTime,
                                            defaultValue);
                                    String what = value + " 合并 " + globalRegion + " " + globalTime + " "
                                            + defaultValue;
                                    assertThat(capped.finerThan(value, defaultValue)).as(what).isFalse();
                                    assertThat(capped.finestRegion().finerThan(globalRegion)).as(what).isFalse();
                                    assertThat(capped.finestTime().finerThan(globalTime)).as(what).isFalse();
                                    assertThat(capped.subProductRegion()).as(what).isEqualTo(NATIONAL);
                                    assertThat(capped.wholePeriod()).as(what).isNotNull();
                                    assertThat(capped.wholePeriod().finerThan(capped.finestTime())).as(what)
                                            .isFalse();
                                    assertThat(capped.wholePeriod().finerThan(defaultValue)).as(what).isFalse();
                                    if (whole != null) {
                                        assertThat(capped.wholePeriod().finerThan(whole)).as(what).isFalse();
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void 有一项变细就算变细_哪怕别的项变粗了() {
        DisclosureWholePeriod tenDay = DisclosureWholePeriod.TEN_DAY;
        DisclosureGranularity before = new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY,
                DisclosureSpecLevel.MATERIAL, NATIONAL, DisclosureWholePeriod.MONTH);

        assertThat(before.finerThan(before, tenDay)).isFalse();
        assertThat(new DisclosureGranularity(CITY, DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.MATERIAL,
                NATIONAL, DisclosureWholePeriod.MONTH).finerThan(before, tenDay)).isTrue();
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.DAY, DisclosureSpecLevel.MATERIAL,
                NATIONAL, DisclosureWholePeriod.MONTH).finerThan(before, tenDay)).isTrue();
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.SPEC_BAND,
                NATIONAL, DisclosureWholePeriod.MONTH).finerThan(before, tenDay)).isTrue();
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.MATERIAL,
                NATIONAL, DisclosureWholePeriod.TEN_DAY).finerThan(before, tenDay)).isTrue();
        // 整周期变细、规格层级变粗：仍然算变细
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.PRODUCT,
                NATIONAL, DisclosureWholePeriod.TEN_DAY).finerThan(before, tenDay)).isTrue();
        // 只变粗
        assertThat(new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.MONTH, DisclosureSpecLevel.PRODUCT,
                NATIONAL, DisclosureWholePeriod.YEAR).finerThan(before, tenDay)).isFalse();
        // 历史上的省改成全国：变粗
        DisclosureGranularity legacy = new DisclosureGranularity(PROVINCE, DisclosureTimeGrain.TEN_DAY,
                DisclosureSpecLevel.MATERIAL, DisclosureSubProductRegion.PROVINCE, DisclosureWholePeriod.MONTH);
        assertThat(before.finerThan(legacy, tenDay)).isFalse();
        assertThat(legacy.finerThan(before, tenDay)).isTrue();
    }

    @Test
    void 整周期变没变细_比的是实际执行的值() {
        DisclosureGranularity month = new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.MATERIAL, NATIONAL, DisclosureWholePeriod.MONTH);
        DisclosureGranularity notSet = new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.MATERIAL, NATIONAL, null);
        DisclosureGranularity tenDay = new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.MATERIAL, NATIONAL, DisclosureWholePeriod.TEN_DAY);

        // 默认值是旬：月改成不单独设，实际执行的从月变成旬，变细
        assertThat(notSet.finerThan(month, DisclosureWholePeriod.TEN_DAY)).isTrue();
        assertThat(month.finerThan(notSet, DisclosureWholePeriod.TEN_DAY)).isFalse();
        // 默认值是月：月改成不单独设，实际执行的还是月，不算变细；改成单独设旬也还是按月执行，不算变细
        assertThat(notSet.finerThan(month, DisclosureWholePeriod.MONTH)).isFalse();
        assertThat(tenDay.finerThan(month, DisclosureWholePeriod.MONTH)).isFalse();
        // 默认值是季：不单独设改成单独设年，变粗
        assertThat(new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY, DisclosureSpecLevel.MATERIAL, NATIONAL,
                DisclosureWholePeriod.YEAR).finerThan(notSet, DisclosureWholePeriod.QUARTER)).isFalse();
    }

    @Test
    void 没有配置的大类_前三项按最粗的一组_品名以下只到全国_整周期跟全平台默认值() {
        assertThat(DisclosureGranularity.FALLBACK).isEqualTo(new DisclosureGranularity(PROVINCE,
                DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.PRODUCT, NATIONAL, null));
        assertThat(DisclosureGranularity.FALLBACK.wholePeriodSet()).isFalse();
        assertThat(DisclosureGranularity.FALLBACK.wholePeriodTooFine()).isFalse();
        CategoryDisclosureGranularity fallback = CategoryDisclosureGranularity.fallback("NEW_CATEGORY");
        assertThat(fallback.initial()).isTrue();
        assertThat(fallback.versionNo()).isZero();
        assertThat(fallback.effectiveFrom()).isNull();
        assertThat(fallback.changeId()).isNull();
    }

    @Test
    void 给人看的写法() {
        assertThat(HOT_ROLLED.describe()).isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：全国、整周期跟全平台默认值");
        assertThat(own(DisclosureWholePeriod.MONTH).describe())
                .isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：全国、整月");
        assertThat(new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY, DisclosureSpecLevel.SPEC_BAND,
                DisclosureSubProductRegion.CITY, DisclosureWholePeriod.TEN_DAY).describe())
                .isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：地级市、整旬");
    }

    @Test
    void 快照_按大类取配置_没有的大类用最粗的一组_实际执行的是和全平台合并以后的() {
        LocalDateTime loadedAt = LocalDateTime.of(2026, 11, 30, 10, 0);
        DisclosureGranularitySnapshot snapshot = new DisclosureGranularitySnapshot(List.of(
                new CategoryDisclosureGranularity("HOT_ROLLED_COIL", HOT_ROLLED, 3,
                        LocalDateTime.of(2026, 11, 1, 0, 0), 77L),
                new CategoryDisclosureGranularity("PIPE", DisclosureGranularity.FALLBACK, 0, null, null)),
                PROVINCE, DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY, loadedAt);

        assertThat(snapshot.configured("HOT_ROLLED_COIL").granularity()).isEqualTo(HOT_ROLLED);
        assertThat(snapshot.configured("HOT_ROLLED_COIL").initial()).isFalse();
        assertThat(snapshot.effective("HOT_ROLLED_COIL")).isEqualTo(new DisclosureGranularity(PROVINCE,
                DisclosureTimeGrain.DAY, DisclosureSpecLevel.SPEC_BAND, NATIONAL, DisclosureWholePeriod.TEN_DAY));
        assertThat(snapshot.configured("NO_SUCH").granularity()).isEqualTo(DisclosureGranularity.FALLBACK);
        assertThat(snapshot.configured("NO_SUCH").versionNo()).isZero();
        assertThat(snapshot.effective("NO_SUCH")).isEqualTo(new DisclosureGranularity(PROVINCE,
                DisclosureTimeGrain.TEN_DAY, DisclosureSpecLevel.PRODUCT, NATIONAL, DisclosureWholePeriod.TEN_DAY));
        assertThat(snapshot.all()).hasSize(2);
        assertThat(snapshot.revision()).isEqualTo(3);
        assertThat(snapshot.globalRegion()).isEqualTo(PROVINCE);
        assertThat(snapshot.globalTime()).isEqualTo(DisclosureTimeGrain.DAY);
        assertThat(snapshot.defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(snapshot.loadedAt()).isEqualTo(loadedAt);
    }

    @Test
    void 快照_实际执行的整周期_默认值单独设的值里更粗的_没有单独设的跟默认值_地区历史上写的省也按全国() {
        DisclosureGranularity legacyProvince = new DisclosureGranularity(CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.SPEC_BAND, DisclosureSubProductRegion.PROVINCE, DisclosureWholePeriod.TEN_DAY);
        DisclosureGranularitySnapshot snapshot = new DisclosureGranularitySnapshot(List.of(
                new CategoryDisclosureGranularity("FOLLOW", HOT_ROLLED, 0, null, null),
                new CategoryDisclosureGranularity("OWN_COARSER", own(DisclosureWholePeriod.YEAR), 1,
                        LocalDateTime.of(2026, 12, 1, 0, 0), 5L),
                new CategoryDisclosureGranularity("OWN_FINER", legacyProvince, 2,
                        LocalDateTime.of(2026, 11, 1, 0, 0), 4L)),
                CITY, DisclosureTimeGrain.DAY, DisclosureWholePeriod.MONTH, LocalDateTime.of(2026, 12, 3, 10, 0));

        assertThat(snapshot.effective("FOLLOW").wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(snapshot.effective("OWN_COARSER").wholePeriod()).isEqualTo(DisclosureWholePeriod.YEAR);
        assertThat(snapshot.effective("OWN_FINER").wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(snapshot.effective("OWN_FINER").subProductRegion()).isEqualTo(NATIONAL);
        assertThat(snapshot.effective("NO_SUCH").wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        // 配置里写的是什么照原样给，页面要用它显示“比默认值细，按默认值执行”
        assertThat(snapshot.configured("OWN_FINER").granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(snapshot.configured("FOLLOW").granularity().wholePeriod()).isNull();
    }
}
