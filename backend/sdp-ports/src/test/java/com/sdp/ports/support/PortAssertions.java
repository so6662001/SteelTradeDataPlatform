package com.sdp.ports.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

/**
 * 契约测试共用的断言。
 */
public final class PortAssertions {

    private PortAssertions() {
    }

    /** 这次调用必须以指定的错误码失败。 */
    public static void assertFailsWith(ErrorCode expected, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).as("错误码").isEqualTo(expected));
    }

    /** 一条来源不明的回调：没有签名、内容是随手写的。任何实现都不应该接受它。 */
    public static InboundNotification forgedNotification() {
        return new InboundNotification(Map.of("X-Forged", "1"), "forged".getBytes());
    }
}
