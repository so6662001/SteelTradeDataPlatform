package com.sdp.ports.invite;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.invite.stub.StubInviteRegistrationPort;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.MutableClock;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 本地替身通过邀请注册端口的契约测试；另外测替身自己的行为（注册入口地址、故障注入）。
 */
class StubInviteRegistrationPortTest extends InviteRegistrationPortContract {

    private final MutableClock clock = MutableClock.atFixedStart();
    private final StubInviteRegistrationPort stub = new StubInviteRegistrationPort(clock);

    @Override
    protected InviteRegistrationPort port() {
        return stub;
    }

    @Override
    protected Instant now() {
        return clock.instant();
    }

    @Override
    protected void letTimePass(Duration duration) {
        clock.advance(duration);
    }

    @Override
    protected InboundNotification enterpriseRegistersWith(String inviteRef, long enterpriseId) {
        return stub.simulateRegistration(inviteRef, enterpriseId);
    }

    @Test
    void 替身的注册入口地址默认是不可解析的地址_前缀可以配置() {
        assertThat(registerLink().registrationUrl().toString())
                .isEqualTo("https://stub.invalid/register?invite=" + LINK_TOKEN);

        StubInviteRegistrationPort local = new StubInviteRegistrationPort(clock, "http://localhost:5173/register");
        InviteEntry entry = local.registerInvite(
                new RegisterInviteCommand("k1", INVITER_CODE, InviteKind.INVITER_CODE, now().plus(VALIDITY)));

        assertThat(entry.registrationUrl().toString())
                .isEqualTo("http://localhost:5173/register?invite=" + INVITER_CODE);
    }

    @Test
    void 同一家企业凭同一个凭据重复注册不重复记() {
        registerCode();

        InviteRegistration first = stub.handleRegistrationNotification(stub.simulateRegistration(INVITER_CODE, 2001L));
        InviteRegistration second =
                stub.handleRegistrationNotification(stub.simulateRegistration(INVITER_CODE, 2001L));

        assertThat(second).isEqualTo(first);
        assertThat(stub.listRegistrations(INVITER_CODE)).hasSize(1);
    }

    @Test
    void 没有登记过的凭据不能用来模拟注册() {
        assertFailsWith(PortErrorCode.INVITE_NOT_FOUND, () -> stub.simulateRegistration("no-such-invite", 2001L));
    }

    @Test
    void 被改过内容的回调验证不过() {
        registerLink();
        InboundNotification genuine = stub.simulateRegistration(LINK_TOKEN, 2001L);
        InboundNotification tampered = new InboundNotification(genuine.headers(),
                genuine.bodyAsUtf8().replace("enterpriseId=2001", "enterpriseId=2002")
                        .getBytes(StandardCharsets.UTF_8));

        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> stub.handleRegistrationNotification(tampered));
    }

    @Test
    void 另一个替身实例发出的回调验证不过() {
        StubInviteRegistrationPort other = new StubInviteRegistrationPort(clock);
        other.registerInvite(
                new RegisterInviteCommand("k1", LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, now().plus(VALIDITY)));
        InboundNotification fromOther = other.simulateRegistration(LINK_TOKEN, 2001L);

        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> stub.handleRegistrationNotification(fromOther));
    }

    @Test
    void 故障注入让下一次登记报外部服务不可用_状态不变_可以用同一个幂等键重试() {
        stub.faults().unavailableOnce();
        RegisterInviteCommand command =
                new RegisterInviteCommand("k1", LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, now().plus(VALIDITY));

        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, () -> stub.registerInvite(command));
        assertFailsWith(PortErrorCode.INVITE_NOT_FOUND, () -> stub.queryInvite(LINK_TOKEN));
        assertThat(stub.registerInvite(command).status()).isEqualTo(InviteEntryStatus.ACTIVE);
    }

    @Test
    void 清空后替身回到初始状态() {
        registerLink();
        stub.simulateRegistration(LINK_TOKEN, 2001L);

        stub.clear();

        assertFailsWith(PortErrorCode.INVITE_NOT_FOUND, () -> stub.queryInvite(LINK_TOKEN));
        assertThat(registerLink().status()).isEqualTo(InviteEntryStatus.ACTIVE);
    }
}
