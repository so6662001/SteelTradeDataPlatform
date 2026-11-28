package com.sdp.ports.payment;

/**
 * 支付单被关闭的原因。
 */
public enum PaymentCloseReason {

    /** 到截止时间还没有支付 */
    EXPIRED,
    /** 本板块主动关闭（订单取消） */
    CLOSED_BY_MERCHANT
}
