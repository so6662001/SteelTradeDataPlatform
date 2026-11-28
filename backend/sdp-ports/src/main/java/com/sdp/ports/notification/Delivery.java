package com.sdp.ports.notification;

import java.time.Instant;

/**
 * 一条发送记录的当前情况。
 *
 * @param deliveryId    端口返回的发送记录标识
 * @param channel       通道
 * @param status        状态
 * @param failureReason 失败原因；不是失败状态为 null
 * @param acceptedAt    受理时间
 * @param completedAt   送达或失败的时间；还在已受理状态为 null
 */
public record Delivery(String deliveryId, NotificationChannel channel, DeliveryStatus status,
                       DeliveryFailureReason failureReason, Instant acceptedAt, Instant completedAt) {

    public boolean isDelivered() {
        return status == DeliveryStatus.DELIVERED;
    }
}
