package com.sdp.ports.notification;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * 通知通道的能力。
 *
 * @param channels                  开通了的通道
 * @param smsToUnregisteredMobile   短信通道能不能向尚未注册的手机号发送（邀请短信要用，INT-15）
 * @param emailToUnregisteredAddress 邮件通道能不能向尚未注册的邮箱发送（邀请邮件要用，INT-15）
 */
public record NotificationCapabilities(Set<NotificationChannel> channels, boolean smsToUnregisteredMobile,
                                       boolean emailToUnregisteredAddress) {

    public NotificationCapabilities {
        EnumSet<NotificationChannel> copy = EnumSet.noneOf(NotificationChannel.class);
        if (channels != null) {
            copy.addAll(channels);
        }
        channels = Collections.unmodifiableSet(copy);
        smsToUnregisteredMobile = smsToUnregisteredMobile && copy.contains(NotificationChannel.SMS);
        emailToUnregisteredAddress = emailToUnregisteredAddress && copy.contains(NotificationChannel.EMAIL);
    }

    public boolean supports(NotificationChannel channel) {
        return channels.contains(channel);
    }
}
