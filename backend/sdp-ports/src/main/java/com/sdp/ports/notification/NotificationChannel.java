package com.sdp.ports.notification;

/**
 * 通知通道（PRD 05 的 NOTIFICATION.channel：站内信、短信、邮件、微信）。
 */
public enum NotificationChannel {

    /** 货袋子的站内信。本板块自己实现站内信时不走端口，这个通道在能力里是关的 */
    IN_APP,
    /** 短信 */
    SMS,
    /** 邮件 */
    EMAIL,
    /** 微信 */
    WECHAT
}
