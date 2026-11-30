package com.sdp.masterdata.change;

import java.time.LocalDate;

/**
 * 回补生效日怎么算（PRD 08 第 1.7 节：生效日取整周期的首日）。周期是参数 disclosure.backfillFrequency：
 * MONTHLY 每自然月 1 次，生效日为每月 1 日；QUARTERLY 每季度 1 次，生效日为季度首月（1、4、7、10 月）1 日。
 */
public final class BackfillCalendar {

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
}
