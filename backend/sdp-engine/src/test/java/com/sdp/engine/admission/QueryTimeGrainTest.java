package com.sdp.engine.admission;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 周期的边界（PV-133：旬为每月 1 至 10 日、11 至 20 日、21 日至月末）。 */
class QueryTimeGrainTest {

    @ParameterizedTest(name = "{0} {1} 所在的周期是 {2} 至 {3}")
    @CsvSource({
            "DAY,     2026-11-15, 2026-11-15, 2026-11-15",
            "WEEK,    2026-12-03, 2026-11-30, 2026-12-06",
            "WEEK,    2026-11-30, 2026-11-30, 2026-12-06",
            "WEEK,    2026-12-06, 2026-11-30, 2026-12-06",
            "TEN_DAY, 2026-11-01, 2026-11-01, 2026-11-10",
            "TEN_DAY, 2026-11-10, 2026-11-01, 2026-11-10",
            "TEN_DAY, 2026-11-11, 2026-11-11, 2026-11-20",
            "TEN_DAY, 2026-11-20, 2026-11-11, 2026-11-20",
            "TEN_DAY, 2026-11-21, 2026-11-21, 2026-11-30",
            "TEN_DAY, 2026-11-30, 2026-11-21, 2026-11-30",
            "TEN_DAY, 2026-10-31, 2026-10-21, 2026-10-31",
            "TEN_DAY, 2026-02-28, 2026-02-21, 2026-02-28",
            "TEN_DAY, 2028-02-29, 2028-02-21, 2028-02-29",
            "MONTH,   2026-02-14, 2026-02-01, 2026-02-28",
            "MONTH,   2028-02-14, 2028-02-01, 2028-02-29",
            "QUARTER, 2026-01-01, 2026-01-01, 2026-03-31",
            "QUARTER, 2026-05-20, 2026-04-01, 2026-06-30",
            "QUARTER, 2026-09-30, 2026-07-01, 2026-09-30",
            "QUARTER, 2026-12-03, 2026-10-01, 2026-12-31",
            "YEAR,    2026-12-03, 2026-01-01, 2026-12-31",
    })
    void periodBounds(QueryTimeGrain grain, LocalDate date, LocalDate start, LocalDate end) {
        assertThat(grain.periodStart(date)).isEqualTo(start);
        assertThat(grain.periodEnd(date)).isEqualTo(end);
        assertThat(grain.startsPeriod(start)).isTrue();
        assertThat(grain.endsPeriod(end)).isTrue();
        assertThat(grain.startsPeriod(date)).isEqualTo(date.equals(start));
        assertThat(grain.endsPeriod(date)).isEqualTo(date.equals(end));
    }

    @Test
    void orderFromFineToCoarse() {
        QueryTimeGrain[] grains = QueryTimeGrain.values();
        for (int i = 0; i < grains.length; i++) {
            for (int j = 0; j < grains.length; j++) {
                assertThat(grains[i].finerThan(grains[j])).as("%s 比 %s 细", grains[i], grains[j]).isEqualTo(i < j);
            }
        }
    }

    @Test
    void wholePeriodsAreTenDayMonthQuarterYearWithoutWeek() {
        assertThat(QueryTimeGrain.values()).filteredOn(QueryTimeGrain::wholePeriodKind)
                .containsExactly(QueryTimeGrain.TEN_DAY, QueryTimeGrain.MONTH, QueryTimeGrain.QUARTER,
                        QueryTimeGrain.YEAR);
    }

    @Test
    void everyConfiguredGrainMapsToItsNamesake() {
        for (DisclosureTimeGrain grain : DisclosureTimeGrain.values()) {
            assertThat(QueryTimeGrain.of(grain).name()).isEqualTo(grain.name());
        }
        for (DisclosureWholePeriod period : DisclosureWholePeriod.values()) {
            assertThat(QueryTimeGrain.of(period).name()).isEqualTo(period.name());
            assertThat(QueryTimeGrain.of(period).wholePeriodKind()).isTrue();
        }
    }

    @Test
    void unknownCodeIsEmpty() {
        assertThat(QueryTimeGrain.ofCode("HOUR")).isEmpty();
        assertThat(QueryTimeGrain.ofCode(null)).isEmpty();
        assertThat(QueryTimeGrain.ofCode("month")).isEmpty();
        assertThat(QueryTimeGrain.ofCode("MONTH")).contains(QueryTimeGrain.MONTH);
    }
}
