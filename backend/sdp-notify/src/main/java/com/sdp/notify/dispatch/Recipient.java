package com.sdp.notify.dispatch;

import com.sdp.notify.NotifyPayloads;

/**
 * 一个接收人：本板块的用户，或者还没有注册的联系人。
 *
 * @param userId 用户标识；未注册的联系人为 0
 * @param mobile 未注册联系人的手机号；用户为 null
 */
public record Recipient(long userId, String mobile) {

    public static Recipient user(long userId) {
        return new Recipient(userId, null);
    }

    public static Recipient externalMobile(String mobile) {
        return new Recipient(0, mobile);
    }

    public boolean registered() {
        return mobile == null;
    }

    /** 写进发送记录的样子：不带手机号明文。 */
    public String masked() {
        return registered() ? "u" + userId : NotifyPayloads.maskMobile(mobile);
    }

    @Override
    public String toString() {
        return "Recipient[" + masked() + "]";
    }
}
