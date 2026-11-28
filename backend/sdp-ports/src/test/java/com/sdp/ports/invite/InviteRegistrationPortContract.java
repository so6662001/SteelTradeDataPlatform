package com.sdp.ports.invite;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static com.sdp.ports.support.PortAssertions.forgedNotification;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 邀请注册端口的契约测试（货袋子提供这项机制时）。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口，并扮演货袋子的注册流程和被邀请的企业。
 */
public abstract class InviteRegistrationPortContract {

    protected static final String LINK_TOKEN = "tok-9f8e7d6c5b4a39281706";
    protected static final String INVITER_CODE = "MILL-7Q2K9X";
    protected static final Duration VALIDITY = Duration.ofDays(30);

    protected abstract InviteRegistrationPort port();

    protected abstract Instant now();

    protected abstract void letTimePass(Duration duration);

    /**
     * 一家企业凭这个邀请凭据去货袋子注册并完成企业认证。成功时返回货袋子推来的回调；
     * 货袋子的注册流程拒绝这个凭据时，以对应的错误码失败（已过期、已作废、已使用）。
     */
    protected abstract InboundNotification enterpriseRegistersWith(String inviteRef, long enterpriseId);

    private int sequence;

    protected String nextKey() {
        return "inv-key-" + (++sequence);
    }

    protected InviteEntry registerLink() {
        return port().registerInvite(
                new RegisterInviteCommand(nextKey(), LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, now().plus(VALIDITY)));
    }

    protected InviteEntry registerCode() {
        return port().registerInvite(
                new RegisterInviteCommand(nextKey(), INVITER_CODE, InviteKind.INVITER_CODE, now().plus(VALIDITY)));
    }

    @Test
    void 能力是已提供() {
        assertThat(port().availability()).isEqualTo(PortAvailability.PROVIDED);
    }

    @Test
    void 登记专属链接得到有效的注册入口地址_地址带着这个凭据() {
        Instant expireAt = now().plus(VALIDITY);

        InviteEntry entry = registerLink();

        assertThat(entry.inviteRef()).isEqualTo(LINK_TOKEN);
        assertThat(entry.kind()).isEqualTo(InviteKind.EXCLUSIVE_LINK);
        assertThat(entry.status()).isEqualTo(InviteEntryStatus.ACTIVE);
        assertThat(entry.registrationUrl()).isNotNull();
        assertThat(entry.registrationUrl().toString()).contains(LINK_TOKEN);
        assertThat(entry.expireAt()).isEqualTo(expireAt);
        assertThat(entry.createdAt()).isNotNull();
        assertThat(port().queryInvite(LINK_TOKEN)).isEqualTo(entry);
        assertThat(port().listRegistrations(LINK_TOKEN)).isEmpty();
    }

    @Test
    void 同一个幂等键重复登记返回同样的结果() {
        RegisterInviteCommand command =
                new RegisterInviteCommand(nextKey(), LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, now().plus(VALIDITY));

        InviteEntry first = port().registerInvite(command);
        InviteEntry second = port().registerInvite(command);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 同一个幂等键内容不同报幂等键冲突() {
        String key = nextKey();
        port().registerInvite(
                new RegisterInviteCommand(key, LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, now().plus(VALIDITY)));

        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT, () -> port().registerInvite(
                new RegisterInviteCommand(key, INVITER_CODE, InviteKind.INVITER_CODE, now().plus(VALIDITY))));
    }

    @Test
    void 同一个凭据换幂等键同样的内容再登记返回原来的结果_内容不同被拒绝() {
        Instant expireAt = now().plus(VALIDITY);
        InviteEntry first = port().registerInvite(
                new RegisterInviteCommand(nextKey(), LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, expireAt));

        InviteEntry second = port().registerInvite(
                new RegisterInviteCommand(nextKey(), LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, expireAt));

        assertThat(second).isEqualTo(first);
        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT, () -> port().registerInvite(
                new RegisterInviteCommand(nextKey(), LINK_TOKEN, InviteKind.INVITER_CODE, expireAt)));
    }

    @Test
    void 企业凭专属链接完成注册认证_回调带出凭据和企业_链接变成已使用() {
        registerLink();

        InviteRegistration registration =
                port().handleRegistrationNotification(enterpriseRegistersWith(LINK_TOKEN, 2001L));

        assertThat(registration.registrationId()).isNotBlank();
        assertThat(registration.inviteRef()).isEqualTo(LINK_TOKEN);
        assertThat(registration.enterpriseId()).isEqualTo(2001L);
        assertThat(registration.registeredAt()).isNotNull();
        assertThat(port().queryInvite(LINK_TOKEN).status()).isEqualTo(InviteEntryStatus.USED);
        assertThat(port().listRegistrations(LINK_TOKEN)).containsExactly(registration);
    }

    @Test
    void 同一条注册完成回调重复送达结果相同_不重复记() {
        registerLink();
        InboundNotification notification = enterpriseRegistersWith(LINK_TOKEN, 2001L);

        InviteRegistration first = port().handleRegistrationNotification(notification);
        InviteRegistration second = port().handleRegistrationNotification(notification);

        assertThat(second).isEqualTo(first);
        assertThat(port().listRegistrations(LINK_TOKEN)).hasSize(1);
    }

    @Test
    void 来源不明的回调报回调验证失败() {
        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> port().handleRegistrationNotification(forgedNotification()));
    }

    @Test
    void 专属链接是一次性的_用过之后别的企业不能再用() {
        registerLink();
        enterpriseRegistersWith(LINK_TOKEN, 2001L);

        assertFailsWith(PortErrorCode.INVITE_ALREADY_USED, () -> enterpriseRegistersWith(LINK_TOKEN, 2002L));
        assertThat(port().listRegistrations(LINK_TOKEN)).hasSize(1);
    }

    @Test
    void 邀请码在有效期内可以被多家企业使用_不会变成已使用() {
        registerCode();

        enterpriseRegistersWith(INVITER_CODE, 2001L);
        enterpriseRegistersWith(INVITER_CODE, 2002L);

        assertThat(port().queryInvite(INVITER_CODE).status()).isEqualTo(InviteEntryStatus.ACTIVE);
        assertThat(port().listRegistrations(INVITER_CODE)).extracting(InviteRegistration::enterpriseId)
                .containsExactly(2001L, 2002L);
    }

    @Test
    void 到了有效期的凭据变成已过期_不能用来注册() {
        registerLink();

        letTimePass(VALIDITY);

        assertThat(port().queryInvite(LINK_TOKEN).status()).isEqualTo(InviteEntryStatus.EXPIRED);
        assertFailsWith(PortErrorCode.INVITE_EXPIRED, () -> enterpriseRegistersWith(LINK_TOKEN, 2001L));
        assertThat(port().listRegistrations(LINK_TOKEN)).isEmpty();
    }

    @Test
    void 已过期的凭据延长有效期后恢复有效_可以用来注册() {
        registerLink();
        letTimePass(VALIDITY.plusDays(1));
        Instant newExpireAt = now().plus(VALIDITY);

        InviteEntry extended = port().extendValidity(LINK_TOKEN, newExpireAt);

        assertThat(extended.status()).isEqualTo(InviteEntryStatus.ACTIVE);
        assertThat(extended.expireAt()).isEqualTo(newExpireAt);
        enterpriseRegistersWith(LINK_TOKEN, 2001L);
        assertThat(port().queryInvite(LINK_TOKEN).status()).isEqualTo(InviteEntryStatus.USED);
    }

    @Test
    void 有效的凭据也可以延长有效期_重复设置同一个有效期结果相同() {
        registerCode();
        Instant newExpireAt = now().plus(Duration.ofDays(60));

        InviteEntry first = port().extendValidity(INVITER_CODE, newExpireAt);
        InviteEntry second = port().extendValidity(INVITER_CODE, newExpireAt);

        assertThat(first.expireAt()).isEqualTo(newExpireAt);
        assertThat(second).isEqualTo(first);
        letTimePass(Duration.ofDays(45));
        assertThat(port().queryInvite(INVITER_CODE).status()).isEqualTo(InviteEntryStatus.ACTIVE);
    }

    @Test
    void 新的有效期必须在将来() {
        registerLink();

        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> port().extendValidity(LINK_TOKEN, now().minusSeconds(1)));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().extendValidity(LINK_TOKEN, null));
    }

    @Test
    void 撤回之后注册入口立即失效_重复撤回结果相同() {
        registerLink();

        InviteEntry revoked = port().revokeInvite(LINK_TOKEN);
        InviteEntry again = port().revokeInvite(LINK_TOKEN);

        assertThat(revoked.status()).isEqualTo(InviteEntryStatus.REVOKED);
        assertThat(again).isEqualTo(revoked);
        assertFailsWith(PortErrorCode.INVITE_REVOKED, () -> enterpriseRegistersWith(LINK_TOKEN, 2001L));
    }

    @Test
    void 已作废的凭据不能延长有效期() {
        registerLink();
        port().revokeInvite(LINK_TOKEN);

        assertFailsWith(PortErrorCode.INVITE_REVOKED,
                () -> port().extendValidity(LINK_TOKEN, now().plus(VALIDITY)));
        assertThat(port().queryInvite(LINK_TOKEN).status()).isEqualTo(InviteEntryStatus.REVOKED);
    }

    @Test
    void 已过期的凭据可以作废() {
        registerLink();
        letTimePass(VALIDITY.plusDays(1));

        assertThat(port().revokeInvite(LINK_TOKEN).status()).isEqualTo(InviteEntryStatus.REVOKED);
    }

    @Test
    void 已使用的专属链接不能撤回_不能延长有效期() {
        registerLink();
        enterpriseRegistersWith(LINK_TOKEN, 2001L);

        assertFailsWith(PortErrorCode.INVITE_ALREADY_USED, () -> port().revokeInvite(LINK_TOKEN));
        assertFailsWith(PortErrorCode.INVITE_ALREADY_USED,
                () -> port().extendValidity(LINK_TOKEN, now().plus(VALIDITY)));
        assertThat(port().queryInvite(LINK_TOKEN).status()).isEqualTo(InviteEntryStatus.USED);
    }

    @Test
    void 邀请码作废后_已经凭它注册的企业仍然查得到_新的企业不能再用() {
        registerCode();
        enterpriseRegistersWith(INVITER_CODE, 2001L);

        port().revokeInvite(INVITER_CODE);

        assertThat(port().listRegistrations(INVITER_CODE)).extracting(InviteRegistration::enterpriseId)
                .containsExactly(2001L);
        assertFailsWith(PortErrorCode.INVITE_REVOKED, () -> enterpriseRegistersWith(INVITER_CODE, 2002L));
    }

    @Test
    void 没有登记过的凭据报邀请不存在() {
        assertFailsWith(PortErrorCode.INVITE_NOT_FOUND, () -> port().queryInvite("no-such-invite"));
        assertFailsWith(PortErrorCode.INVITE_NOT_FOUND, () -> port().revokeInvite("no-such-invite"));
        assertFailsWith(PortErrorCode.INVITE_NOT_FOUND, () -> port().listRegistrations("no-such-invite"));
        assertFailsWith(PortErrorCode.INVITE_NOT_FOUND,
                () -> port().extendValidity("no-such-invite", now().plus(VALIDITY)));
    }

    @Test
    void 不合格的请求被拒绝() {
        Instant expireAt = now().plus(VALIDITY);
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING,
                () -> new RegisterInviteCommand(null, LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, expireAt));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING,
                () -> new RegisterInviteCommand(nextKey(), null, InviteKind.EXCLUSIVE_LINK, expireAt));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING,
                () -> new RegisterInviteCommand(nextKey(), LINK_TOKEN, null, expireAt));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING,
                () -> new RegisterInviteCommand(nextKey(), LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, null));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> new RegisterInviteCommand(nextKey(), "short", InviteKind.EXCLUSIVE_LINK, expireAt));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> new RegisterInviteCommand(nextKey(), "has space in it", InviteKind.EXCLUSIVE_LINK, expireAt));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> new RegisterInviteCommand(nextKey(), "a/b?c=d&e", InviteKind.EXCLUSIVE_LINK, expireAt));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> port().registerInvite(
                new RegisterInviteCommand(nextKey(), LINK_TOKEN, InviteKind.EXCLUSIVE_LINK, now().minusSeconds(1))));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().registerInvite(null));
    }

    @Test
    void 凭据不出现在文字描述里() {
        InviteEntry entry = registerLink();
        InviteRegistration registration =
                port().handleRegistrationNotification(enterpriseRegistersWith(LINK_TOKEN, 2001L));
        RegisterInviteCommand command =
                new RegisterInviteCommand(nextKey(), INVITER_CODE, InviteKind.INVITER_CODE, now().plus(VALIDITY));

        assertThat(entry.toString()).doesNotContain(LINK_TOKEN);
        assertThat(registration.toString()).doesNotContain(LINK_TOKEN);
        assertThat(command.toString()).doesNotContain(INVITER_CODE);
    }
}
