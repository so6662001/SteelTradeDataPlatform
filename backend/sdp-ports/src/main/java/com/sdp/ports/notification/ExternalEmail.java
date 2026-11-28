package com.sdp.ports.notification;

import com.sdp.ports.support.Masking;
import com.sdp.ports.support.PortArgs;

/**
 * 尚未注册的联系人的邮箱。只能配邮件通道。
 *
 * @param email 邮箱
 */
public record ExternalEmail(String email) implements NotificationRecipient {

    public ExternalEmail {
        email = PortArgs.requireEmail(email, "recipient.email");
    }

    @Override
    public boolean external() {
        return true;
    }

    @Override
    public String masked() {
        return Masking.email(email);
    }

    /** 邮箱全文不进日志。 */
    @Override
    public String toString() {
        return "ExternalEmail[" + masked() + "]";
    }
}
