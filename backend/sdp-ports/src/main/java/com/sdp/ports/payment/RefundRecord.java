package com.sdp.ports.payment;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 一个退款单的当前情况。
 *
 * @param refundId     端口返回的退款单标识
 * @param paymentId    对应的支付单
 * @param refundNo     本板块的退款单号
 * @param refundAmount 退款金额
 * @param status       状态
 * @param requestedAt  发起时间
 * @param completedAt  退款成功或失败的时间；处理中为 null
 */
public record RefundRecord(String refundId, String paymentId, String refundNo, BigDecimal refundAmount,
                           RefundStatus status, Instant requestedAt, Instant completedAt) {

    /** 金额不进日志。 */
    @Override
    public String toString() {
        return "RefundRecord[refundId=" + refundId + ", paymentId=" + paymentId + ", status=" + status + "]";
    }
}
