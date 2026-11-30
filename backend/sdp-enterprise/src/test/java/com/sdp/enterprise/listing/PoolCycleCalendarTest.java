package com.sdp.enterprise.listing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** 下一个数据池调整周期从哪天开始（DN-129：画像里去掉的经营大类到那时才失效）。 */
class PoolCycleCalendarTest {

    @Test
    void 每自然月一次_下个月一日零点() {
        PoolCycleCalendar calendar = PoolCycleCalendar.byFrequency(ListingTestParams::defaults);

        assertThat(calendar.nextCycleStart(at(2026, 11, 30, 10))).isEqualTo(at(2026, 12, 1, 0));
        assertThat(calendar.nextCycleStart(at(2026, 12, 1, 0))).as("正好在周期起点上，算下一个周期")
                .isEqualTo(at(2027, 1, 1, 0));
        assertThat(calendar.nextCycleStart(at(2026, 12, 31, 23))).isEqualTo(at(2027, 1, 1, 0));
        assertThat(calendar.nextCycleStart(at(2027, 2, 15, 8))).isEqualTo(at(2027, 3, 1, 0));
    }

    @Test
    void 每季度一次_下个季度第一天零点() {
        PoolCycleCalendar calendar = PoolCycleCalendar.byFrequency(() -> ListingTestParams.reader("QUARTERLY", 3, 10));

        assertThat(calendar.nextCycleStart(at(2026, 10, 1, 0))).isEqualTo(at(2027, 1, 1, 0));
        assertThat(calendar.nextCycleStart(at(2026, 11, 30, 10))).isEqualTo(at(2027, 1, 1, 0));
        assertThat(calendar.nextCycleStart(at(2026, 12, 31, 23))).isEqualTo(at(2027, 1, 1, 0));
        assertThat(calendar.nextCycleStart(at(2027, 1, 1, 0))).isEqualTo(at(2027, 4, 1, 0));
        assertThat(calendar.nextCycleStart(at(2027, 5, 20, 9))).isEqualTo(at(2027, 7, 1, 0));
        assertThat(calendar.nextCycleStart(at(2027, 9, 30, 9))).isEqualTo(at(2027, 10, 1, 0));
    }

    @Test
    void 应用里没有参数中心_按每自然月一次() {
        PoolCycleCalendar calendar = PoolCycleCalendar.byFrequency(() -> null);

        assertThat(calendar.nextCycleStart(at(2026, 11, 30, 10))).isEqualTo(at(2026, 12, 1, 0));
    }

    private static LocalDateTime at(int year, int month, int day, int hour) {
        return LocalDateTime.of(year, month, day, hour, 0);
    }
}
