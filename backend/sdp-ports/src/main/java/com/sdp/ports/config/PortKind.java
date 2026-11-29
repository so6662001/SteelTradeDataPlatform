package com.sdp.ports.config;

import com.sdp.ports.banktransfer.BankTransferReconciliationPort;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import com.sdp.ports.identity.IdentityPort;
import com.sdp.ports.invite.InviteRegistrationPort;
import com.sdp.ports.invoice.InvoicePort;
import com.sdp.ports.notification.NotificationChannelPort;
import com.sdp.ports.payment.PaymentCashierPort;
import com.sdp.ports.signature.ElectronicSignaturePort;
import com.sdp.ports.storage.ObjectStoragePort;

/**
 * 本模块的端口，以及各自在配置里的名字。
 */
public enum PortKind {

    ENTERPRISE_CERTIFICATION("enterprise-certification", "企业认证", EnterpriseCertificationPort.class, false),
    PAYMENT("payment", "支付收银", PaymentCashierPort.class, false),
    BANK_TRANSFER("bank-transfer", "对公转账核销", BankTransferReconciliationPort.class, true),
    INVOICE("invoice", "发票", InvoicePort.class, false),
    SIGNATURE("signature", "电子签约", ElectronicSignaturePort.class, true),
    NOTIFICATION("notification", "通知通道", NotificationChannelPort.class, false),
    OBJECT_STORAGE("object-storage", "对象存储", ObjectStoragePort.class, false),
    INVITE_REGISTRATION("invite-registration", "邀请注册", InviteRegistrationPort.class, true),
    /** 没有“货袋子不提供”的选项：没有登录态，页面接口就没法判断是谁在用。 */
    IDENTITY("identity", "账号与登录", IdentityPort.class, false);

    private final String configKey;
    private final String displayName;
    private final Class<?> portType;
    private final boolean noneAllowed;

    PortKind(String configKey, String displayName, Class<?> portType, boolean noneAllowed) {
        this.configKey = configKey;
        this.displayName = displayName;
        this.portType = portType;
        this.noneAllowed = noneAllowed;
    }

    /** 配置里的名字，例如 bank-transfer。 */
    public String configKey() {
        return configKey;
    }

    public String displayName() {
        return displayName;
    }

    /** 端口接口。 */
    public Class<?> portType() {
        return portType;
    }

    /** 能不能配置成 none（货袋子不提供，业务走兜底流程）。 */
    public boolean noneAllowed() {
        return noneAllowed;
    }

    /** 选实现的配置项全名，例如 sdp.ports.bank-transfer.provider。 */
    public String providerProperty() {
        return "sdp.ports." + configKey + ".provider";
    }
}
