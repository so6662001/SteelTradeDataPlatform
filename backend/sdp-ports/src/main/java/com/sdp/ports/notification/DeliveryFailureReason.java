package com.sdp.ports.notification;

/**
 * 发送失败的原因，用本板块自己的说法归类。
 */
public enum DeliveryFailureReason {

    /** 通道拒收 */
    CHANNEL_REJECTED,
    /** 接收人无法送达（空号、邮箱不存在、用户没有绑定这个通道） */
    RECIPIENT_UNREACHABLE,
    /** 接收人已退订 */
    RECIPIENT_OPTED_OUT,
    /** 其他原因 */
    OTHER
}
