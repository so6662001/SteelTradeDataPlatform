package com.sdp.params;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * 这个模块里的“现在”：东八区的时间，精确到毫秒（库里的时间列是 DATETIME(3)，PRD 08 的时间口径是东八区）。
 * 生效时间到没到，用的是应用服务器的时钟；各实例的时钟靠机器对时保持一致。
 */
public final class ParamClock {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final Clock clock;

    public ParamClock(Clock clock) {
        this.clock = clock;
    }

    public LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZONE).truncatedTo(ChronoUnit.MILLIS);
    }
}
