package com.sdp.engine.admission;

import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Optional;

/**
 * 查询用的时间粒度和它的周期边界。业务日期按日历算，不涉及时区。
 *
 * <p>旬、月、季、年是互相嵌套的一套自然周期（PV-133）：旬是每月 1 至 10 日、11 至 20 日、21 日至月末。
 * 周和这一套不嵌套。周从周一到周日〔自行决定〕：PRD 没有写周从哪天起。
 */
public enum QueryTimeGrain {

    DAY("日", 1, false),
    WEEK("周", 7, false),
    TEN_DAY("旬", 10, true),
    MONTH("月", 30, true),
    QUARTER("季", 90, true),
    YEAR("年", 365, true);

    private final String label;
    private final int days;
    private final boolean nested;

    QueryTimeGrain(String label, int days, boolean nested) {
        this.label = label;
        this.days = days;
        this.nested = nested;
    }

    public String label() {
        return label;
    }

    /** 属于旬、月、季、年这一套互相嵌套的整周期。日和周不算。 */
    public boolean wholePeriodKind() {
        return nested;
    }

    public boolean finerThan(QueryTimeGrain other) {
        return days < other.days;
    }

    /** date 所在周期的第一天。 */
    public LocalDate periodStart(LocalDate date) {
        return switch (this) {
            case DAY -> date;
            case WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case TEN_DAY -> date.withDayOfMonth(date.getDayOfMonth() <= 10 ? 1 : date.getDayOfMonth() <= 20 ? 11 : 21);
            case MONTH -> date.withDayOfMonth(1);
            case QUARTER -> LocalDate.of(date.getYear(), (date.getMonthValue() - 1) / 3 * 3 + 1, 1);
            case YEAR -> date.withDayOfYear(1);
        };
    }

    /** date 所在周期的最后一天。 */
    public LocalDate periodEnd(LocalDate date) {
        return switch (this) {
            case DAY -> date;
            case WEEK -> date.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
            case TEN_DAY -> date.getDayOfMonth() <= 10 ? date.withDayOfMonth(10)
                    : date.getDayOfMonth() <= 20 ? date.withDayOfMonth(20)
                    : date.with(TemporalAdjusters.lastDayOfMonth());
            case MONTH -> date.with(TemporalAdjusters.lastDayOfMonth());
            case QUARTER -> periodStart(date).plusMonths(2).with(TemporalAdjusters.lastDayOfMonth());
            case YEAR -> date.with(TemporalAdjusters.lastDayOfYear());
        };
    }

    /** date 是不是某个周期的第一天。 */
    public boolean startsPeriod(LocalDate date) {
        return periodStart(date).equals(date);
    }

    /** date 是不是某个周期的最后一天。 */
    public boolean endsPeriod(LocalDate date) {
        return periodEnd(date).equals(date);
    }

    public static QueryTimeGrain of(DisclosureTimeGrain grain) {
        return switch (grain) {
            case DAY -> DAY;
            case WEEK -> WEEK;
            case TEN_DAY -> TEN_DAY;
            case MONTH -> MONTH;
        };
    }

    public static QueryTimeGrain of(DisclosureWholePeriod period) {
        return switch (period) {
            case TEN_DAY -> TEN_DAY;
            case MONTH -> MONTH;
            case QUARTER -> QUARTER;
            case YEAR -> YEAR;
        };
    }

    /** 按编码找；不认识的返回空。 */
    public static Optional<QueryTimeGrain> ofCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (QueryTimeGrain grain : values()) {
            if (grain.name().equals(code.trim())) {
                return Optional.of(grain);
            }
        }
        return Optional.empty();
    }
}
