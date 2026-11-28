package com.sdp.ports.invoice;

/**
 * 发票的状态。允许的转换只有：开具中 → 已开具、开具中 → 开票被拒、已开具 → 已作废。
 */
public enum InvoiceStatus {

    /** 开具中 */
    ISSUING,
    /** 已开具 */
    ISSUED,
    /** 开票被拒 */
    REJECTED,
    /** 已作废 */
    VOIDED
}
