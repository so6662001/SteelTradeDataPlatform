package com.sdp.common.auth.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.auth.AuthTestSupport.MutableClock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class RejectionAuditThrottleTest {

    private final MutableClock clock = new MutableClock();
    private final RejectionAuditThrottle throttle = new RejectionAuditThrottle(clock, Duration.ofMinutes(1), 3);

    @Test
    void 同一个键一个窗口里只放行第一次_后面的只计数() {
        assertThat(throttle.admit("k")).hasValue(0);
        for (int i = 0; i < 5; i++) {
            clock.advance(Duration.ofSeconds(10));
            assertThat(throttle.admit("k")).as("第 " + (i + 2) + " 次，离第一次 " + (i + 1) * 10 + " 秒").isEmpty();
        }
    }

    @Test
    void 窗口过了以后放行_并带出上一个窗口里没有放行的次数() {
        throttle.admit("k");
        throttle.admit("k");
        throttle.admit("k");
        throttle.admit("k");

        clock.advance(Duration.ofSeconds(60));
        assertThat(throttle.admit("k")).as("正好满一个窗口").hasValue(3);
        // 带出去以后从头数
        assertThat(throttle.admit("k")).isEmpty();
        clock.advance(Duration.ofMinutes(5));
        assertThat(throttle.admit("k")).hasValue(1);
        clock.advance(Duration.ofMinutes(5));
        assertThat(throttle.admit("k")).as("上一个窗口里没有被拦下的").hasValue(0);
    }

    @Test
    void 窗口从放行的那一次算起_不是从最近一次算起() {
        throttle.admit("k");
        clock.advance(Duration.ofSeconds(59));
        assertThat(throttle.admit("k")).isEmpty();
        clock.advance(Duration.ofSeconds(1));
        // 一直有人在刷也不会一直不记：离上次放行满一个窗口就再记一行
        assertThat(throttle.admit("k")).hasValue(1);
    }

    @Test
    void 不同的键互不影响() {
        assertThat(throttle.admit("a")).hasValue(0);
        assertThat(throttle.admit("b")).hasValue(0);
        assertThat(throttle.admit("a")).isEmpty();
        assertThat(throttle.admit("b")).isEmpty();
        assertThat(throttle.admit("b")).isEmpty();

        clock.advance(Duration.ofMinutes(1));
        assertThat(throttle.admit("a")).hasValue(1);
        assertThat(throttle.admit("b")).hasValue(2);
    }

    @Test
    void 放行了但没有写进去_这一次和它带着的次数都记回去_窗口不重开() {
        throttle.admit("k");
        throttle.admit("k");
        throttle.admit("k");
        clock.advance(Duration.ofMinutes(1));
        int carried = throttle.admit("k").orElseThrow();
        assertThat(carried).isEqualTo(2);

        throttle.notWritten("k", carried);

        // 审计库出问题期间，同一个键一个窗口里只去写一次
        assertThat(throttle.admit("k")).isEmpty();
        clock.advance(Duration.ofMinutes(1));
        // 原来带着的 2 次 + 没写进去的那 1 次 + 后来被拦下的 1 次
        assertThat(throttle.admit("k")).hasValue(4);
    }

    @Test
    void 键的个数有上限_挤掉最久没出现的_被挤掉的下次出现时重新放行() {
        throttle.admit("a");
        throttle.admit("b");
        throttle.admit("c");
        // a 又出现了一次，现在最久没出现的是 b
        assertThat(throttle.admit("a")).isEmpty();

        assertThat(throttle.admit("d")).hasValue(0);
        assertThat(throttle.size()).isEqualTo(3);

        assertThat(throttle.admit("a")).as("a 还在").isEmpty();
        assertThat(throttle.admit("c")).as("c 还在").isEmpty();
        assertThat(throttle.admit("b")).as("b 被挤掉了，当作第一次：只会多记，不会少记").hasValue(0);
        assertThat(throttle.size()).isEqualTo(3);
    }

    @Test
    void 时钟往回拨了_当作窗口已过_宁可多记() {
        throttle.admit("k");
        throttle.admit("k");
        clock.advance(Duration.ofMinutes(-10));
        assertThat(throttle.admit("k")).hasValue(1);
    }

    @Test
    void 没有放行过的键上报没写进去_什么都不做() {
        throttle.notWritten("never", 3);
        assertThat(throttle.size()).isZero();
        assertThat(throttle.admit("never")).hasValue(0);
    }

    @Test
    void 窗口和上限不能是零或负数() {
        assertThatThrownBy(() -> new RejectionAuditThrottle(clock, Duration.ZERO, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RejectionAuditThrottle(clock, Duration.ofSeconds(-1), 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RejectionAuditThrottle(clock, Duration.ofMinutes(1), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 次数加到整数的上限就不再加() {
        throttle.admit("k");
        throttle.notWritten("k", Integer.MAX_VALUE);
        throttle.notWritten("k", Integer.MAX_VALUE);
        clock.advance(Duration.ofMinutes(1));
        assertThat(throttle.admit("k")).hasValue(Integer.MAX_VALUE);
    }
}
