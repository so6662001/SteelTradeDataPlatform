package com.sdp.params.disclosure;

import static com.sdp.params.disclosure.DisclosureTestKit.value;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.sdp.common.error.BizException;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.disclosure.DisclosureWholePeriods.Basis;
import com.sdp.params.disclosure.DisclosureWholePeriods.ImpactRow;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** 整周期两层取值的说明：实际执行的按哪一条定、默认值改了以后各大类怎么变。 */
class DisclosureWholePeriodsTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 10, 0);
    private static final List<String> CODES = List.of("FOLLOW", "OWN_TEN_DAY", "OWN_MONTH", "OWN_YEAR",
            "MONTHLY_FOLLOW", "NOT_CONFIGURED");

    private static DisclosureGranularitySnapshot snapshot(DisclosureTimeGrain globalTime,
            DisclosureWholePeriod defaultValue) {
        return new DisclosureGranularitySnapshot(List.of(
                row("FOLLOW", "DAY", null),
                row("OWN_TEN_DAY", "DAY", "TEN_DAY"),
                row("OWN_MONTH", "DAY", "MONTH"),
                row("OWN_YEAR", "DAY", "YEAR"),
                // 品名一级只到月，整周期不单独设
                row("MONTHLY_FOLLOW", "MONTH", null)),
                DisclosureRegionGrain.CITY, globalTime, defaultValue, NOW);
    }

    private static CategoryDisclosureGranularity row(String code, String finestTime, String wholePeriod) {
        return new CategoryDisclosureGranularity(code, value("CITY", finestTime, "SPEC_BAND", "NATIONAL", wholePeriod),
                0, null, null);
    }

    private static Map<String, ImpactRow> byCode(List<ImpactRow> rows) {
        return rows.stream().collect(Collectors.toMap(ImpactRow::categoryCode, row -> row));
    }

    @Test
    void 实际执行的按哪一条定_默认值是旬() {
        DisclosureGranularitySnapshot snapshot = snapshot(DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY);

        assertThat(DisclosureWholePeriods.basis(snapshot, "FOLLOW")).isEqualTo(Basis.DEFAULT);
        assertThat(DisclosureWholePeriods.basis(snapshot, "OWN_TEN_DAY")).isEqualTo(Basis.OWN);
        assertThat(DisclosureWholePeriods.basis(snapshot, "OWN_MONTH")).isEqualTo(Basis.OWN);
        assertThat(DisclosureWholePeriods.basis(snapshot, "OWN_YEAR")).isEqualTo(Basis.OWN);
        // 品名一级只到月：默认值旬比它细，按月执行
        assertThat(DisclosureWholePeriods.basis(snapshot, "MONTHLY_FOLLOW")).isEqualTo(Basis.FINEST_TIME);
        assertThat(snapshot.effective("MONTHLY_FOLLOW").wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(DisclosureWholePeriods.basis(snapshot, "NOT_CONFIGURED")).isEqualTo(Basis.DEFAULT);
    }

    @Test
    void 实际执行的按哪一条定_默认值改粗到季以后_比它细的按默认值() {
        DisclosureGranularitySnapshot snapshot = snapshot(DisclosureTimeGrain.DAY, DisclosureWholePeriod.QUARTER);

        assertThat(DisclosureWholePeriods.basis(snapshot, "FOLLOW")).isEqualTo(Basis.DEFAULT);
        assertThat(DisclosureWholePeriods.basis(snapshot, "OWN_TEN_DAY")).isEqualTo(Basis.DEFAULT_OVER_OWN);
        assertThat(DisclosureWholePeriods.basis(snapshot, "OWN_MONTH")).isEqualTo(Basis.DEFAULT_OVER_OWN);
        assertThat(DisclosureWholePeriods.basis(snapshot, "OWN_YEAR")).isEqualTo(Basis.OWN);
        assertThat(DisclosureWholePeriods.basis(snapshot, "MONTHLY_FOLLOW")).isEqualTo(Basis.DEFAULT);
        for (String code : List.of("OWN_TEN_DAY", "OWN_MONTH")) {
            assertThat(snapshot.effective(code).wholePeriod()).as(code).isEqualTo(DisclosureWholePeriod.QUARTER);
        }
    }

    @Test
    void 实际执行的按哪一条定_全平台的最细时间粒度收到月时_旬的都按月() {
        DisclosureGranularitySnapshot snapshot = snapshot(DisclosureTimeGrain.MONTH, DisclosureWholePeriod.TEN_DAY);

        assertThat(DisclosureWholePeriods.basis(snapshot, "FOLLOW")).isEqualTo(Basis.FINEST_TIME);
        assertThat(DisclosureWholePeriods.basis(snapshot, "OWN_TEN_DAY")).isEqualTo(Basis.FINEST_TIME);
        assertThat(DisclosureWholePeriods.basis(snapshot, "OWN_MONTH")).isEqualTo(Basis.OWN);
        assertThat(DisclosureWholePeriods.basis(snapshot, "OWN_YEAR")).isEqualTo(Basis.OWN);
    }

    @Test
    void 默认值从旬改粗到季_影响说明里列出单独设得比季细的大类_它们按季执行() {
        DisclosureGranularitySnapshot snapshot = snapshot(DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY);

        Map<String, ImpactRow> rows = byCode(DisclosureWholePeriods.impact(snapshot, CODES,
                DisclosureWholePeriod.QUARTER));

        assertThat(rows).hasSize(6);
        assertThat(rows.values().stream().filter(ImpactRow::overridden).map(ImpactRow::categoryCode))
                .containsExactlyInAnyOrder("OWN_TEN_DAY", "OWN_MONTH");
        assertThat(rows.get("OWN_TEN_DAY")).isEqualTo(new ImpactRow("OWN_TEN_DAY", DisclosureWholePeriod.TEN_DAY,
                DisclosureWholePeriod.TEN_DAY, DisclosureWholePeriod.QUARTER, true));
        assertThat(rows.get("OWN_MONTH")).isEqualTo(new ImpactRow("OWN_MONTH", DisclosureWholePeriod.MONTH,
                DisclosureWholePeriod.MONTH, DisclosureWholePeriod.QUARTER, true));
        // 没有单独设的跟着变；单独设得更粗的不变
        assertThat(rows.get("FOLLOW")).isEqualTo(new ImpactRow("FOLLOW", null, DisclosureWholePeriod.TEN_DAY,
                DisclosureWholePeriod.QUARTER, false));
        assertThat(rows.get("OWN_YEAR").changed()).isFalse();
        assertThat(rows.get("OWN_YEAR").overridden()).isFalse();
        assertThat(rows.get("MONTHLY_FOLLOW").before()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(rows.get("MONTHLY_FOLLOW").after()).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(rows.get("NOT_CONFIGURED").after()).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(rows.values()).noneMatch(ImpactRow::finer);
    }

    @Test
    void 默认值从季改细到旬_跟默认值的大类变细_单独设的不变() {
        DisclosureGranularitySnapshot snapshot = snapshot(DisclosureTimeGrain.DAY, DisclosureWholePeriod.QUARTER);

        Map<String, ImpactRow> rows = byCode(DisclosureWholePeriods.impact(snapshot, CODES,
                DisclosureWholePeriod.TEN_DAY));

        assertThat(rows.get("FOLLOW").finer()).isTrue();
        assertThat(rows.get("FOLLOW").after()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        // 原来被默认值压着的两个大类回到各自单独设的值
        assertThat(rows.get("OWN_TEN_DAY").after()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(rows.get("OWN_MONTH").after()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(rows.get("OWN_MONTH").overridden()).isFalse();
        assertThat(rows.get("OWN_YEAR").changed()).isFalse();
        // 品名一级只到月的大类最细到月
        assertThat(rows.get("MONTHLY_FOLLOW").after()).isEqualTo(DisclosureWholePeriod.MONTH);
    }

    @Test
    void 默认值不变时_没有大类变_影响说明和读取入口算出来的一样() {
        for (DisclosureWholePeriod defaultValue : DisclosureWholePeriod.values()) {
            DisclosureGranularitySnapshot snapshot = snapshot(DisclosureTimeGrain.DAY, defaultValue);
            for (DisclosureWholePeriod candidate : DisclosureWholePeriod.values()) {
                DisclosureGranularitySnapshot after = snapshot(DisclosureTimeGrain.DAY, candidate);
                for (ImpactRow row : DisclosureWholePeriods.impact(snapshot, CODES, candidate)) {
                    String what = defaultValue + " 改成 " + candidate + "：" + row.categoryCode();
                    assertThat(row.before()).as(what).isEqualTo(snapshot.effective(row.categoryCode()).wholePeriod());
                    assertThat(row.after()).as(what).isEqualTo(after.effective(row.categoryCode()).wholePeriod());
                    assertThat(row.after().finerThan(candidate)).as(what).isFalse();
                    if (candidate == defaultValue) {
                        assertThat(row.changed()).as(what).isFalse();
                    }
                }
            }
        }
    }

    @Test
    void 接口上的整周期写法_只认旬月季年() {
        assertThat(DisclosureWholePeriods.parse("QUARTER")).isEqualTo(DisclosureWholePeriod.QUARTER);
        for (String invalid : new String[] {"DAY", "WEEK", "", "month", null}) {
            BizException error = catchThrowableOfType(BizException.class, () -> DisclosureWholePeriods.parse(invalid));
            assertThat(error).as(String.valueOf(invalid)).isNotNull();
            assertThat(error.errorCode()).isEqualTo(DisclosureParamErrorCode.WHOLE_PERIOD_INVALID);
        }
    }
}
