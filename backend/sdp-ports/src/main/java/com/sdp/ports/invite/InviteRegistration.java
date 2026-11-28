package com.sdp.ports.invite;

import com.sdp.ports.support.Masking;
import java.time.Instant;

/**
 * 一家企业凭某个邀请凭据完成了货袋子的注册和企业认证。
 *
 * <p>本板块据此把邀请推进到“已注册认证”（SM-18），并按凭据查出邀请方。带动关系仍须被邀请企业的企业管理员
 * 主动确认才成立（AUTH-10），注册完成不等于确认。
 *
 * @param registrationId 这次注册的标识，用来去重
 * @param inviteRef      邀请凭据
 * @param enterpriseId   完成注册认证的企业
 * @param registeredAt   完成的时间
 */
public record InviteRegistration(String registrationId, String inviteRef, long enterpriseId, Instant registeredAt) {

    /** 凭据不进日志。 */
    @Override
    public String toString() {
        return "InviteRegistration[registrationId=" + registrationId + ", inviteRef=" + Masking.secret(inviteRef)
                + ", enterpriseId=" + enterpriseId + "]";
    }
}
