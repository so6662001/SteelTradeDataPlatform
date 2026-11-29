package com.sdp.notify;

import com.sdp.ports.notification.NotificationChannel;
import java.util.Optional;

/**
 * 通知组件里的通道。站内信在本板块落库；其余三个是外部通道，一律走通知端口。
 */
public enum NotifyChannel {

    INBOX("站内信", null),
    SMS("短信", NotificationChannel.SMS),
    EMAIL("邮件", NotificationChannel.EMAIL),
    WECHAT("微信", NotificationChannel.WECHAT);

    private final String label;
    private final NotificationChannel portChannel;

    NotifyChannel(String label, NotificationChannel portChannel) {
        this.label = label;
        this.portChannel = portChannel;
    }

    public String label() {
        return label;
    }

    public boolean external() {
        return portChannel != null;
    }

    /** 对应通知端口的哪个通道；站内信不走端口，调用会抛异常。 */
    public NotificationChannel portChannel() {
        if (portChannel == null) {
            throw new IllegalStateException("站内信不走通知端口");
        }
        return portChannel;
    }

    public static Optional<NotifyChannel> fromCode(String code) {
        for (NotifyChannel channel : values()) {
            if (channel.name().equals(code)) {
                return Optional.of(channel);
            }
        }
        return Optional.empty();
    }
}
