package com.sdp.ports.notification;

import com.sdp.ports.support.PortArgs;

/**
 * 已注册的用户。
 *
 * @param userId 用户标识
 */
public record PlatformUser(long userId) implements NotificationRecipient {

    public PlatformUser {
        PortArgs.requirePositiveId(userId, "recipient.userId");
    }

    @Override
    public boolean external() {
        return false;
    }

    @Override
    public String masked() {
        return "用户" + userId;
    }
}
