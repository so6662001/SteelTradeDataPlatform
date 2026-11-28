package com.sdp.ports.payment;

/**
 * 支付失败的原因，用本板块自己的说法归类。
 */
public enum PaymentFailureReason {

    /** 余额或额度不足 */
    INSUFFICIENT_FUNDS,
    /** 被支付渠道或银行拒绝 */
    DECLINED,
    /** 其他原因 */
    OTHER
}
