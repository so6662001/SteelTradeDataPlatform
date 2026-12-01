package com.sdp.app.gateway.open;

import com.sdp.access.AccessTime;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

/**
 * 网关判断时间用的钟（时间戳偏差、密钥到没到期、调用时间）。单独包一层而不是直接登记一个 Clock：
 * 公共代码里有几处“容器里正好有一个 Clock 就用它”，网关不该顺带改了它们用的钟。
 */
public record OpenClock(Clock clock) {

    public static OpenClock system() {
        return new OpenClock(Clock.system(AccessTime.ZONE));
    }

    public long millis() {
        return clock.millis();
    }

    /** 现在的时间（东八区）。 */
    public LocalDateTime now() {
        return AccessTime.now(clock);
    }

    public OffsetDateTime offsetNow() {
        return AccessTime.offset(now());
    }
}
