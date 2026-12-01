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
    void 按旬_生效日是每月一号十一号二十一号_当天是旬首日也要等下一个() {
        assertThat(BackfillCalendar.next("TEN_DAY", day("2026-11-30"))).isEqualTo(day("2026-12-01"));
        assertThat(BackfillCalendar.next("TEN_DAY", day("2026-12-01"))).isEqualTo(day("2026-12-11"));
        assertThat(BackfillCalendar.next("TEN_DAY", day("2026-12-05"))).isEqualTo(day("2026-12-11"));
        assertThat(BackfillCalendar.next("TEN_DAY", day("2026-12-10"))).isEqualTo(day("2026-12-11"));
        assertThat(BackfillCalendar.next("TEN_DAY", day("2026-12-11"))).isEqualTo(day("2026-12-21"));
        assertThat(BackfillCalendar.next("TEN_DAY", day("2026-12-20"))).isEqualTo(day("2026-12-21"));
        // 下旬到月末为止，不管这个月有 28、29、30 还是 31 天，下一个都是下月 1 日
        assertThat(BackfillCalendar.next("TEN_DAY", day("2026-12-21"))).isEqualTo(day("2027-01-01"));
        assertThat(BackfillCalendar.next("TEN_DAY", day("2026-12-31"))).isEqualTo(day("2027-01-01"));
        assertThat(BackfillCalendar.next("TEN_DAY", day("2027-02-21"))).isEqualTo(day("2027-03-01"));
        assertThat(BackfillCalendar.next("TEN_DAY", day("2027-02-28"))).isEqualTo(day("2027-03-01"));
        assertThat(BackfillCalendar.next("TEN_DAY", day("2028-02-29"))).isEqualTo(day("2028-03-01"));
        assertThat(BackfillCalendar.onOrAfter("TEN_DAY", day("2026-12-01"))).isEqualTo(day("2026-12-01"));
        assertThat(BackfillCalendar.onOrAfter("TEN_DAY", day("2026-12-11"))).isEqualTo(day("2026-12-11"));
        assertThat(BackfillCalendar.onOrAfter("TEN_DAY", day("2026-12-21"))).isEqualTo(day("2026-12-21"));
        assertThat(BackfillCalendar.onOrAfter("TEN_DAY", day("2026-12-22"))).isEqualTo(day("2027-01-01"));
    }

    @Test
    void 按旬_一年有三十六个回补生效日_都落在一号十一号二十一号() {
        LocalDate cursor = day("2026-12-31");
        int count = 0;
        while (true) {
            cursor = BackfillCalendar.next("TEN_DAY", cursor);
            if (cursor.getYear() != 2027) {
                break;
            }
            assertThat(cursor.getDayOfMonth()).isIn(1, 11, 21);
            count++;
        }
        assertThat(count).isEqualTo(36);
    }

    @Test
    void 按旬_待回补项挂到晚于今天并且不早于变更生效日期的第一个旬首日() {
        assertThat(BackfillCalendar.forChange("TEN_DAY", day("2026-11-20"), day("2026-11-21")))
                .isEqualTo(day("2026-11-21"));
        assertThat(BackfillCalendar.forChange("TEN_DAY", day("2026-11-20"), day("2026-11-25")))
                .isEqualTo(day("2026-12-01"));
        assertThat(BackfillCalendar.forChange("TEN_DAY", day("2026-11-20"), day("2026-12-02")))
                .isEqualTo(day("2026-12-11"));
        // 生效日期已经过了：也要晚于今天
        assertThat(BackfillCalendar.forChange("TEN_DAY", day("2026-12-01"), day("2026-11-25")))
                .isEqualTo(day("2026-12-11"));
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
