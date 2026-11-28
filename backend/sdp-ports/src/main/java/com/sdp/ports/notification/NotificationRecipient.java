package com.sdp.ports.notification;

/**
 * 通知的接收人。
 *
 * <p>已注册的用户用 {@link PlatformUser}：只传用户标识，手机号、邮箱、微信由货袋子按账号去找，
 * 本板块不收集已注册用户的联系方式。尚未注册的联系人（邀请名单上的）用 {@link ExternalMobile} 或
 * {@link ExternalEmail}，联系方式来自邀请方导入的名单，只用于邀请和催办（16.4）。
 */
public sealed interface NotificationRecipient permits PlatformUser, ExternalMobile, ExternalEmail {

    /** 这个接收人是不是尚未注册的联系人。 */
    boolean external();

    /** 写日志用的脱敏说法。 */
    String masked();
}
