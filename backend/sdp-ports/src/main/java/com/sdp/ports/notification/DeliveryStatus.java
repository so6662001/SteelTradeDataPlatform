package com.sdp.ports.notification;

/**
 * 发送记录的状态。允许的转换只有：已受理 → 已送达、已受理 → 发送失败。
 */
public enum DeliveryStatus {

    /** 已受理，等通道回执 */
    ACCEPTED,
    /** 已送达 */
    DELIVERED,
    /** 发送失败 */
    FAILED
}
