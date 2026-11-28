package com.sdp.ports.notification;

import com.sdp.ports.support.PortArgs;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * 发一条通知。
 *
 * @param idempotencyKey 幂等键。同一条通知重试时保持不变
 * @param channel        通道
 * @param recipient      接收人
 * @param templateCode   模板编码。只能用在通道一侧报备过的固定模板
 * @param templateParams 模板参数。不携带单家企业的数量信息；不写价格、客户名称
 */
public record SendNotificationCommand(String idempotencyKey, NotificationChannel channel,
                                      NotificationRecipient recipient, String templateCode,
                                      Map<String, String> templateParams) {

    public SendNotificationCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        PortArgs.requireNonNull(channel, "channel");
        PortArgs.requireNonNull(recipient, "recipient");
        if (recipient instanceof ExternalMobile && channel != NotificationChannel.SMS) {
            throw PortArgs.invalid("recipient");
        }
        if (recipient instanceof ExternalEmail && channel != NotificationChannel.EMAIL) {
            throw PortArgs.invalid("recipient");
        }
        templateCode = PortArgs.requireText(templateCode, "templateCode");
        templateParams = templateParams == null
                ? Map.of()
                : Collections.unmodifiableMap(new TreeMap<>(templateParams));
    }

    /** 模板参数和接收人的联系方式不进日志。 */
    @Override
    public String toString() {
        return "SendNotificationCommand[channel=" + channel + ", recipient=" + recipient.masked()
                + ", templateCode=" + templateCode + "]";
    }
}
