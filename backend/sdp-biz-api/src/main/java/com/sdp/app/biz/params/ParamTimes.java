package com.sdp.app.biz.params;

import com.sdp.params.ParamClock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

/**
 * 接口里的时间带时区偏移（契约的 date-time）；参数中心里面的时间是东八区的本地时间，和库里存的一致。
 */
final class ParamTimes {

    private ParamTimes() {
    }

    static OffsetDateTime toApi(LocalDateTime time) {
        return time == null ? null : time.atZone(ParamClock.ZONE).toOffsetDateTime();
    }

    static LocalDateTime fromApi(OffsetDateTime time) {
        return time == null ? null : time.atZoneSameInstant(ParamClock.ZONE).toLocalDateTime();
    }
}
