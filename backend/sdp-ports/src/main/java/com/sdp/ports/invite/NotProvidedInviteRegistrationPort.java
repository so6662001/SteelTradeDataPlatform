package com.sdp.ports.invite;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;
import java.time.Instant;
import java.util.List;

/**
 * 货袋子没有邀请注册机制时用的实现（配置 {@code sdp.ports.invite-registration.provider=none}）。
 *
 * <p>这不是替身，可以用在生产环境：它只表达“这项能力没有”，让业务代码把邀请链接指向本板块自己的落地页，
 * 自己关联邀请方。除 {@link #availability()} 以外的方法都报 {@link PortErrorCode#CAPABILITY_NOT_PROVIDED}。
 */
public class NotProvidedInviteRegistrationPort implements InviteRegistrationPort {

    @Override
    public PortAvailability availability() {
        return PortAvailability.NOT_PROVIDED;
    }

    @Override
    public InviteEntry registerInvite(RegisterInviteCommand command) {
        throw notProvided();
    }

    @Override
    public InviteEntry queryInvite(String inviteRef) {
        throw notProvided();
    }

    @Override
    public InviteEntry extendValidity(String inviteRef, Instant newExpireAt) {
        throw notProvided();
    }

    @Override
    public InviteEntry revokeInvite(String inviteRef) {
        throw notProvided();
    }

    @Override
    public List<InviteRegistration> listRegistrations(String inviteRef) {
        throw notProvided();
    }

    @Override
    public InviteRegistration handleRegistrationNotification(InboundNotification notification) {
        throw notProvided();
    }

    private static BizException notProvided() {
        return new BizException(PortErrorCode.CAPABILITY_NOT_PROVIDED);
    }
}
