package com.sdp.notify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * 通知组件里的时间：一律用应用的时钟、东八区，精确到毫秒（库里的列是 DATETIME(3)）。
 * 不用数据库的 NOW()：到期时间要和读出来的值原样比较，多个来源的时间混在一起会对不上。
 */
public final class NotifyTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private NotifyTime() {
    }

    public static LocalDateTime now(Clock clock) {
        return of(clock.instant());
    }

    public static LocalDate today(Clock clock) {
        return now(clock).toLocalDate();
    }

    public static LocalDateTime of(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZONE).truncatedTo(ChronoUnit.MILLIS);
    }
}
