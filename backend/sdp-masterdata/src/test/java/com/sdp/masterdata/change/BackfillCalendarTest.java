package com.sdp.masterdata.change;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class BackfillCalendarTest {

    private static LocalDate day(String text) {
        return LocalDate.parse(text);
    }

    @Test
    void 按月_下一个回补生效日是下个月一号_当天是一号也要等下个月() {
        assertThat(BackfillCalendar.next("MONTHLY", day("2026-11-30"))).isEqualTo(day("2026-12-01"));
        assertThat(BackfillCalendar.next("MONTHLY", day("2026-12-01"))).isEqualTo(day("2027-01-01"));
        assertThat(BackfillCalendar.next("MONTHLY", day("2026-12-31"))).isEqualTo(day("2027-01-01"));
        assertThat(BackfillCalendar.next("MONTHLY", day("2027-02-15"))).isEqualTo(day("2027-03-01"));
    }

    @Test
    void 按季_生效日是一四七十月的一号() {
        assertThat(BackfillCalendar.next("QUARTERLY", day("2026-11-30"))).isEqualTo(day("2027-01-01"));
        assertThat(BackfillCalendar.next("QUARTERLY", day("2027-01-01"))).isEqualTo(day("2027-04-01"));
        assertThat(BackfillCalendar.next("QUARTERLY", day("2027-03-31"))).isEqualTo(day("2027-04-01"));
        assertThat(BackfillCalendar.next("QUARTERLY", day("2027-05-20"))).isEqualTo(day("2027-07-01"));
        assertThat(BackfillCalendar.next("QUARTERLY", day("2027-09-30"))).isEqualTo(day("2027-10-01"));
        assertThat(BackfillCalendar.onOrAfter("QUARTERLY", day("2027-10-01"))).isEqualTo(day("2027-10-01"));
    }

    @Test
    void 待回补项挂到晚于今天并且不早于变更生效日期的第一个回补生效日() {
        // 变更在下一个回补生效日之前生效：赶这一批
        assertThat(BackfillCalendar.forChange("MONTHLY", day("2026-11-20"), day("2026-11-25")))
                .isEqualTo(day("2026-12-01"));
        // 和回补生效日同一天生效：赶得上
        assertThat(BackfillCalendar.forChange("MONTHLY", day("2026-11-20"), day("2026-12-01")))
                .isEqualTo(day("2026-12-01"));
        // 变更在下一个回补生效日之后才生效：挂到再下一批
        assertThat(BackfillCalendar.forChange("MONTHLY", day("2026-11-20"), day("2026-12-02")))
                .isEqualTo(day("2027-01-01"));
        // 生效日期已经过了（复核晚了）：也要晚于今天
        assertThat(BackfillCalendar.forChange("MONTHLY", day("2026-12-01"), day("2026-11-25")))
                .isEqualTo(day("2027-01-01"));
        assertThat(BackfillCalendar.forChange("QUARTERLY", day("2026-11-20"), day("2027-01-15")))
                .isEqualTo(day("2027-04-01"));
    }

    @Test
    void 不认识的周期不猜() {
        assertThatThrownBy(() -> BackfillCalendar.next("WEEKLY", day("2026-11-30")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
