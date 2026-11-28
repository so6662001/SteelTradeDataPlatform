package com.sdp.ports.invite;

import com.sdp.ports.support.Masking;
import com.sdp.ports.support.PortArgs;
import java.time.Instant;

/**
 * 把一个邀请凭据登记到货袋子的注册流程。
 *
 * @param idempotencyKey 幂等键
 * @param inviteRef      邀请凭据：专属链接的一次性令牌，或邀请方级的邀请码。由本板块生成，要够长、不可猜
 * @param kind           凭据的种类
 * @param expireAt       有效期
 */
public record RegisterInviteCommand(String idempotencyKey, String inviteRef, InviteKind kind, Instant expireAt) {

    public RegisterInviteCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        inviteRef = requireInviteRef(inviteRef);
        PortArgs.requireNonNull(kind, "kind");
        PortArgs.requireNonNull(expireAt, "expireAt");
    }

    /** 凭据要放进地址里，只允许字母、数字、下划线、连字符，6 到 128 位。 */
    public static String requireInviteRef(String inviteRef) {
        String ref = PortArgs.requireText(inviteRef, "inviteRef");
        if (!ref.matches("[A-Za-z0-9_\\-]{6,128}")) {
            throw PortArgs.invalid("inviteRef");
        }
        return ref;
    }

    /** 凭据不进日志。 */
    @Override
    public String toString() {
        return "RegisterInviteCommand[inviteRef=" + Masking.secret(inviteRef) + ", kind=" + kind + "]";
    }
}
