package com.sdp.ports.invoice;

/**
 * 开票被拒的原因，用本板块自己的说法归类（参照原型“退回原因”的选项）。
 */
public enum InvoiceRejectReason {

    /** 发票抬头与认证主体不一致 */
    TITLE_MISMATCH,
    /** 纳税人识别号有误 */
    TAXPAYER_ID_INVALID,
    /** 开票金额不被接受 */
    AMOUNT_NOT_ACCEPTED,
    /** 开票信息不完整 */
    BUYER_INFO_INCOMPLETE,
    /** 其他原因 */
    OTHER
}
