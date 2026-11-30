package com.sdp.access;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 给页面看的一个应用：应用本身、现行的那把密钥（只有编号、末四位和有效期）、最近一次调用的时间。
 *
 * @param app          应用
 * @param secret       现行的密钥；正常情况下一定有
 * @param lastCalledAt 调用日志保留期内最近一次调用的时间；保留期内没有调用为 null
 */
public record AccessAppView(AccessApp app, AccessSecret secret, LocalDateTime lastCalledAt) {

    /** 密钥有效期的最后一天。 */
    public LocalDate secretExpiresOn() {
        return secret == null ? null : lastDayBefore(secret.expiresAt());
    }

    /** 并行期的最后一天（这一天结束旧密钥失效）；不在轮换中为 null。 */
    public LocalDate parallelUntil() {
        return app.rotationEndsAt() == null ? null : lastDayBefore(app.rotationEndsAt());
    }

    /**
     * 打了码的应用标识，给平台运营看：开头四位和末四位，中间是圆点（原型 admin/enterprises.html 的写法）。
     * 运营认是哪个应用靠来源系统，用不着完整的应用标识。
     */
    public String maskedAppKey() {
        String appKey = app.appKey();
        int shown = 4;
        if (appKey.length() <= shown * 2) {
            return "••••";
        }
        return appKey.substring(0, shown) + "••••" + appKey.substring(appKey.length() - shown);
    }

    /** 页面上的密钥掩码用：环境的开头，后面由页面补圆点和末四位。 */
    public String secretPrefix() {
        return app.env().secretPrefix();
    }

    /**
     * 到期和并行期在库里记的是“不含的那一刻”，都落在某一天的零点；页面上说的是最后还有效的那一天。
     */
    static LocalDate lastDayBefore(LocalDateTime exclusiveEnd) {
        return exclusiveEnd.minusNanos(1).toLocalDate();
    }

    /** 最后有效的那一天对应的“不含的那一刻”：第二天零点。 */
    static LocalDateTime endOfDay(LocalDate lastDay) {
        return lastDay.plusDays(1).atStartOfDay();
    }
}
