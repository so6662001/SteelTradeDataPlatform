package com.sdp.access;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * 这个模块里的时间都按东八区（PRD 08 的口径），库里存到毫秒。
 */
public final class AccessTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private AccessTime() {
    }

    public static LocalDateTime now(Clock clock) {
        return LocalDateTime.ofInstant(clock.instant(), ZONE).truncatedTo(ChronoUnit.MILLIS);
    }

    /** 给接口用：带东八区的偏移。 */
    public static OffsetDateTime offset(LocalDateTime time) {
        return time == null ? null : time.atZone(ZONE).toOffsetDateTime();
    }
}
