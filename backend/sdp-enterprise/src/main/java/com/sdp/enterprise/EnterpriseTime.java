package com.sdp.enterprise;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * 业务库里的时间列存的是东八区的时间，精确到毫秒。这个模块取“现在”、把库里的时间变成带时区的时间，都从这里走。
 */
public final class EnterpriseTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private EnterpriseTime() {
    }

    public static LocalDateTime now(Clock clock) {
        return LocalDateTime.ofInstant(clock.instant(), ZONE).truncatedTo(ChronoUnit.MILLIS);
    }

    /** 库里的时间变成带时区偏移的时间；null 还是 null。 */
    public static OffsetDateTime withOffset(LocalDateTime time) {
        return time == null ? null : time.atZone(ZONE).toOffsetDateTime();
    }
}
