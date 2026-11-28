package com.sdp.ports.payment;

import com.sdp.ports.support.PortArgs;
import java.math.BigDecimal;

/**
 * 对一个已支付的支付单发起退款。
 *
 * @param idempotencyKey 幂等键。同一笔退款单重试时保持不变
 * @param paymentId      要退的支付单
 * @param refundNo       本板块的退款单号
 * @param refundAmount   退款金额，元，最多两位小数，大于零
 */
public record RefundCommand(String idempotencyKey, String paymentId, String refundNo, BigDecimal refundAmount) {

    public RefundCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        paymentId = PortArgs.requireText(paymentId, "paymentId");
        refundNo = PortArgs.requireText(refundNo, "refundNo");
        refundAmount = PortArgs.requirePositiveAmount(refundAmount, "refundAmount");
    }

    /** 金额不进日志。 */
    @Override
    public String toString() {
        return "RefundCommand[paymentId=" + paymentId + ", refundNo=" + refundNo + "]";
    }
}
