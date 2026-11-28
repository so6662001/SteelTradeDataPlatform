package com.sdp.ports.banktransfer;

/**
 * 到账流水的匹配结果。按“金额 + 付款户名”匹配（原型 admin/billing.html 的对公到账核销页签）。
 */
public enum ReceiptMatch {

    /** 已匹配：金额、付款户名都一致，可以核销 */
    MATCHED,
    /** 未匹配到到账流水，款项可能在途 */
    RECEIPT_NOT_FOUND,
    /** 金额不一致 */
    AMOUNT_MISMATCH,
    /** 付款户名不一致 */
    PAYER_MISMATCH
}
