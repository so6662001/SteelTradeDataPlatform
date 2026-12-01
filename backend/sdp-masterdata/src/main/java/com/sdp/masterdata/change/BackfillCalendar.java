package com.sdp.masterdata.change;

import java.time.LocalDate;

/**
 * 回补生效日怎么算（PRD 08 第 1.7 节：生效日取整周期的首日）。周期是参数 disclosure.backfillFrequency：
 * TEN_DAY 每旬 1 次，生效日为每旬首日（每月 1 日、11 日、21 日），是默认值（需求文档 V0.14，业务方确认的是“每旬 1 次”，
 * 取首日是推断 N-89）；MONTHLY 每自然月 1 次，生效日为每月 1 日；QUARTERLY 每季度 1 次，生效日为季度首月（1、4、7、10 月）1 日。
 *
 * <p>这里算的是全平台的回补生效日。整周期配得比旬粗的大类只在同时是它的整周期首日的那个回补生效日回补
 * （PRD 08 第 1.7 节，推断 N-89），这一条在批次执行时按大类判断（T-M4-10），不在这里。
 */
public final class BackfillCalendar {

    public static final String TEN_DAY = "TEN_DAY";
    public static final String MONTHLY = "MONTHLY";
    public static final String QUARTERLY = "QUARTERLY";

    private BackfillCalendar() {
    }

    /** 晚于 today 的第一个回补生效日。 */
    public static LocalDate next(String frequency, LocalDate today) {
        return onOrAfter(frequency, today.plusDays(1));
    }

    /**
     * 一项变更的待回补项挂到哪个回补生效日：晚于今天、并且不早于这项变更自己的生效日期的第一个回补生效日。
     * 变更还没生效就回补没有意义；和回补生效日同一天生效的赶得上这一批。
     */
    public static LocalDate forChange(String frequency, LocalDate today, LocalDate changeEffectiveDate) {
        LocalDate earliest = today.plusDays(1);
        return onOrAfter(frequency, changeEffectiveDate.isAfter(earliest) ? changeEffectiveDate : earliest);
    }

    /** 不早于 day 的第一个回补生效日。 */
    public static LocalDate onOrAfter(String frequency, LocalDate day) {
        if (TEN_DAY.equals(frequency)) {
            return tenDayStartOnOrAfter(day);
        }
        int step = switch (frequency) {
            case MONTHLY -> 1;
            case QUARTERLY -> 3;
            default -> throw new IllegalArgumentException("不认识的回补生效周期");
        };
        LocalDate first = day.withDayOfMonth(1);
        // 周期的首月：按月是每个月，按季是 1、4、7、10 月
        LocalDate start = first.minusMonths((first.getMonthValue() - 1) % step);
        return start.isBefore(day) ? start.plusMonths(step) : start;
    }

    /** 不早于 day 的第一个旬首日。旬是每月 1 至 10 日、11 至 20 日、21 日至月末，所以 21 日以后的下一个是下月 1 日。 */
    private static LocalDate tenDayStartOnOrAfter(LocalDate day) {
        int dayOfMonth = day.getDayOfMonth();
        if (dayOfMonth == 1) {
            return day;
        }
        if (dayOfMonth <= 11) {
            return day.withDayOfMonth(11);
        }
        if (dayOfMonth <= 21) {
            return day.withDayOfMonth(21);
        }
        return day.withDayOfMonth(1).plusMonths(1);
    }
}
