package com.sdp.ports.invite;

/**
 * 邀请凭据的种类（UP-83）。
 */
public enum InviteKind {

    /** 专属邀请链接：每家被邀请企业一个，一次性令牌，用过就失效 */
    EXCLUSIVE_LINK,
    /** 邀请方级的邀请码（二维码承载同一个码）：有效期内可以被多家企业使用 */
    INVITER_CODE
}
