package com.sdp.app.biz.region;

import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 这个包里的接口共用的两个小转换。
 */
final class ApiTimes {

    /** 业务库的会话时区。库里读出来的时间不带时区，接口输出时带上。 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private ApiTimes() {
    }

    static OffsetDateTime offset(LocalDateTime time) {
        return time.atZone(ZONE).toOffsetDateTime();
    }

    /**
     * 把接口里字符串形式的标识转成数字。
     *
     * @param notNumeric 不是数字时报哪个错误码：路径里的标识报“不存在”，别的报“格式错误”
     */
    static long id(String text, ErrorCode notNumeric) {
        if (text == null || !text.matches("[0-9]{1,19}")) {
            throw new BizException(notNumeric);
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw new BizException(notNumeric, notNumeric.message(), e);
        }
    }
}
