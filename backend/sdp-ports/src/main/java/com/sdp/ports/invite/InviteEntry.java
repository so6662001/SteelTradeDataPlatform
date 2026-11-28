package com.sdp.ports.invite;

import com.sdp.ports.support.Masking;
import java.net.URI;
import java.time.Instant;

/**
 * 一个邀请凭据在货袋子注册流程里的当前情况。
 *
 * @param inviteRef       邀请凭据
 * @param kind            种类
 * @param status          状态
 * @param registrationUrl 带着这个凭据的注册入口地址。专属链接、二维码都指向它
 * @param expireAt        有效期
 * @param createdAt       登记时间
 */
public record InviteEntry(String inviteRef, InviteKind kind, InviteEntryStatus status, URI registrationUrl,
                          Instant expireAt, Instant createdAt) {

    /** 凭据和带凭据的地址不进日志。 */
    @Override
    public String toString() {
        return "InviteEntry[inviteRef=" + Masking.secret(inviteRef) + ", kind=" + kind + ", status=" + status + "]";
    }
}
