package com.sdp.engine.admission.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.engine.admission.DateSpan;
import com.sdp.engine.admission.QueryTimeGrain;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** PV-133 第 4 点（推断 N-89）：范围跨多个整周期时逐个周期判定——这里只测“拆成哪几个周期”。 */
class WholePeriodsTest {

    private static DateSpan span(String from, String to) {
        return new DateSpan(LocalDate.parse(from), LocalDate.parse(to));
    }

    @Test
    void splitsIntoTenDayPeriods() {
        assertThat(WholePeriods.split(LocalDate.parse("2026-10-21"), LocalDate.parse("2026-11-20"),
                QueryTimeGrain.TEN_DAY)).containsExactly(span("2026-10-21", "2026-10-31"),
                span("2026-11-01", "2026-11-10"), span("2026-11-11", "2026-11-20"));
    }

    @Test
    void splitsIntoMonthsQuartersAndYears() {
        assertThat(WholePeriods.split(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-03-31"),
                QueryTimeGrain.MONTH)).containsExactly(span("2026-01-01", "2026-01-31"),
                span("2026-02-01", "2026-02-28"), span("2026-03-01", "2026-03-31"));
        assertThat(WholePeriods.split(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-09-30"),
                QueryTimeGrain.QUARTER)).containsExactly(span("2026-01-01", "2026-03-31"),
                span("2026-04-01", "2026-06-30"), span("2026-07-01", "2026-09-30"));
        assertThat(WholePeriods.split(LocalDate.parse("2024-01-01"), LocalDate.parse("2025-12-31"),
                QueryTimeGrain.YEAR)).containsExactly(span("2024-01-01", "2024-12-31"),
                span("2025-01-01", "2025-12-31"));
    }

    @Test
    void singlePeriodStaysWhole() {
        assertThat(WholePeriods.split(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"),
                QueryTimeGrain.MONTH)).containsExactly(span("2026-11-01", "2026-11-30"));
    }

    @Test
    void unalignedRangeIsRefused() {
        assertThatThrownBy(() -> WholePeriods.split(LocalDate.parse("2026-11-02"), LocalDate.parse("2026-11-30"),
                QueryTimeGrain.MONTH)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WholePeriods.split(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-29"),
                QueryTimeGrain.MONTH)).isInstanceOf(IllegalArgumentException.class);
    }
}
