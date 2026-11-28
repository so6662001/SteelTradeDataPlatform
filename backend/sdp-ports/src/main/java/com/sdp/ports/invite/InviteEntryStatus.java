package com.sdp.ports.invite;

/**
 * 邀请凭据在注册流程里的状态。允许的转换见 {@link InviteRegistrationPort}。
 */
public enum InviteEntryStatus {

    /** 有效，可以凭它注册 */
    ACTIVE,
    /** 已使用（只有专属链接会到这个状态） */
    USED,
    /** 已过期 */
    EXPIRED,
    /** 已作废 */
    REVOKED
}
