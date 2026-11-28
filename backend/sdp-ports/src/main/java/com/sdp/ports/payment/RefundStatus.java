package com.sdp.ports.payment;

/**
 * 退款单的状态。允许的转换只有：处理中 → 已退款、处理中 → 退款失败。
 */
public enum RefundStatus {

    /** 处理中 */
    PROCESSING,
    /** 已退款 */
    SUCCEEDED,
    /** 退款失败 */
    FAILED
}
