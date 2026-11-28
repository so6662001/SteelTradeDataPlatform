package com.sdp.ports.payment;

/**
 * 支付单的状态。允许的转换只有：待支付 → 已支付、待支付 → 支付失败、待支付 → 已关闭。
 */
public enum PaymentStatus {

    /** 待支付 */
    PENDING,
    /** 已支付 */
    PAID,
    /** 支付失败 */
    FAILED,
    /** 已关闭：超时未支付，或订单取消时主动关闭 */
    CLOSED;

    public boolean isTerminal() {
        return this != PENDING;
    }
}
