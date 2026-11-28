package com.sdp.ports.invite;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static com.sdp.ports.support.PortAssertions.forgedNotification;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.LocalStub;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 货袋子没有邀请注册机制时的实现：只表达“没有这项能力”，邀请链接指向本板块自己的落地页。
 */
class NotProvidedInviteRegistrationPortTest {

    private final InviteRegistrationPort port = new NotProvidedInviteRegistrationPort();

    @Test
    void 能力是不提供() {
        assertThat(port.availability()).isEqualTo(PortAvailability.NOT_PROVIDED);
    }

    @Test
    void 每个操作都报这项能力货袋子不提供() {
        Instant expireAt = Instant.parse("2026-04-01T00:00:00Z");

        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.registerInvite(
                new RegisterInviteCommand("k1", "tok-123456", InviteKind.EXCLUSIVE_LINK, expireAt)));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.queryInvite("tok-123456"));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.extendValidity("tok-123456", expireAt));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.revokeInvite("tok-123456"));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.listRegistrations("tok-123456"));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED,
                () -> port.handleRegistrationNotification(forgedNotification()));
    }

    @Test
    void 它不是本地替身_可以用在生产环境() {
        assertThat(port).isNotInstanceOf(LocalStub.class);
    }
}
