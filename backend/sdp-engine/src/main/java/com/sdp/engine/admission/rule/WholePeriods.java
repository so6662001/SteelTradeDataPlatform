package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.DateSpan;
import com.sdp.engine.admission.QueryTimeGrain;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 把品名以下查询的时间范围拆成一个个整周期（PV-133 第 4 点）：范围跨多个整周期时，按大类配置的那一级逐个周期判定，
 * 有一个周期不可见的格子在整个范围里不单独显示（PRD 08 第 1.1 节第 11 步）。这里只负责拆，判定是引擎后面的事。
 *
 * <p><b>“逐个周期判定”是需求文档的推断（N-89），业务方还没有确认</b>，所以单独放在这里：
 * 要改成别的办法（比如只判整个范围），改这个类的拆法就行。
 */
public final class WholePeriods {

    private WholePeriods() {
    }

    /**
     * 拆成整周期，从早到晚。范围要已经对齐到这一级的整周期（{@link WholePeriodRule} 保证）。
     */
    public static List<DateSpan> split(LocalDate from, LocalDate to, QueryTimeGrain period) {
        if (!period.startsPeriod(from) || !period.endsPeriod(to)) {
            throw new IllegalArgumentException("时间范围没有对齐到整周期");
        }
        List<DateSpan> spans = new ArrayList<>();
        LocalDate start = from;
        while (!start.isAfter(to)) {
            LocalDate end = period.periodEnd(start);
            spans.add(new DateSpan(start, end));
            start = end.plusDays(1);
        }
        return spans;
    }
}
