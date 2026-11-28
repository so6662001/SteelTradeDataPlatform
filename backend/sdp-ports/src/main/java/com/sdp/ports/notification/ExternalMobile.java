package com.sdp.ports.notification;

import com.sdp.ports.support.Masking;
import com.sdp.ports.support.PortArgs;

/**
 * 尚未注册的联系人的手机号。只能配短信通道。
 *
 * @param mobile 手机号，11 位
 */
public record ExternalMobile(String mobile) implements NotificationRecipient {

    public ExternalMobile {
        mobile = PortArgs.requireMobile(mobile, "recipient.mobile");
    }

    @Override
    public boolean external() {
        return true;
    }

    @Override
    public String masked() {
        return Masking.mobile(mobile);
    }

    /** 手机号全文不进日志。 */
    @Override
    public String toString() {
        return "ExternalMobile[" + masked() + "]";
    }
}
