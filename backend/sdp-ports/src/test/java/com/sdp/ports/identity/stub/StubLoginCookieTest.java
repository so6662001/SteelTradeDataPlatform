package com.sdp.ports.identity.stub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.ports.identity.AuthenticationResult.RejectReason;
import com.sdp.ports.support.MutableClock;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class StubLoginCookieTest {

    private static final byte[] KEY = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);

    private final MutableClock clock = MutableClock.atFixedStart();
    private final StubLoginCookie cookie = new StubLoginCookie(KEY, Duration.ofMinutes(30), clock);

    @Test
    void 签发的值验证通过_能拿到账号和过期时刻() {
        StubLoginCookie.Verification verification = cookie.verify(cookie.issue("dn_admin"));
        assertThat(verification.ok()).isTrue();
        assertThat(verification.verified().account()).isEqualTo("dn_admin");
        assertThat(verification.verified().expiresAtEpochSecond())
                .isEqualTo(clock.instant().getEpochSecond() + 1800);
        assertThat(verification.rejectReason()).isNull();
    }

    @Test
    void 值的格式是版本_内容_签名三段_只用地址里能用的字符() {
        assertThat(cookie.issue("dn_admin")).matches("v1\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]{43}");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"v1", "v1.", "v1..", "v1.a", "a.b.c.d", "v1.YQ.YQ.YQ", " ", "v0.YQ.YQ"})
    void 格式不对的一律不通过(String value) {
        StubLoginCookie.Verification verification = cookie.verify(value);
        assertThat(verification.ok()).isFalse();
        assertThat(verification.rejectReason()).isEqualTo(RejectReason.MALFORMED);
    }

    @Test
    void 密钥不能短于32字节_有效期必须是正的() {
        assertThatThrownBy(() -> new StubLoginCookie(new byte[31], Duration.ofHours(1), clock))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StubLoginCookie(null, Duration.ofHours(1), clock))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StubLoginCookie(KEY, Duration.ZERO, clock))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StubLoginCookie(KEY, Duration.ofSeconds(-1), clock))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a|b", "A", "a b", "a.b", "张三"})
    void 账号里不能有分隔符和别的怪字符(String account) {
        assertThatThrownBy(() -> cookie.issue(account)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 改了外面传进来的密钥数组_不影响已经建好的对象() {
        byte[] key = KEY.clone();
        StubLoginCookie own = new StubLoginCookie(key, Duration.ofMinutes(30), clock);
        String value = own.issue("dn_admin");
        key[0] ^= 0x55;
        assertThat(own.verify(value).ok()).isTrue();
        assertThat(cookie.verify(value).ok()).isTrue();
    }
}
