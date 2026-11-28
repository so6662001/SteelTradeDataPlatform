package com.sdp.ports.payment;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;

/**
 * 一个支付单的当前情况。
 *
 * @param paymentId         支付单号（端口返回的，本板块在 PAYMENT 里只记它和结果）
 * @param orderNo           订单号
 * @param payerEnterpriseId 付款企业
 * @param payableAmount     应付金额
 * @param status            状态
 * @param cashierUrl        收银台地址，待支付时让用户去这里付款
 * @param expireAt          支付截止时间
 * @param createdAt         发起时间
 * @param paidAmount        实付金额；没有支付成功时为 null。交易模块要拿它和订单应付金额比较（SM-12“金额一致”）
 * @param paidAt            支付成功的时间；没有支付成功时为 null
 * @param failureReason     支付失败的原因；不是失败状态时为 null
 * @param closeReason       关闭的原因；不是已关闭状态时为 null
 * @param refundedAmount    处理中和已成功的退款合计
 */
public record PaymentRecord(String paymentId, String orderNo, long payerEnterpriseId, BigDecimal payableAmount,
                            PaymentStatus status, URI cashierUrl, Instant expireAt, Instant createdAt,
                            BigDecimal paidAmount, Instant paidAt, PaymentFailureReason failureReason,
                            PaymentCloseReason closeReason, BigDecimal refundedAmount) {

    public boolean isPaid() {
        return status == PaymentStatus.PAID;
    }

    /** 金额不进日志。 */
    @Override
    public String toString() {
        return "PaymentRecord[paymentId=" + paymentId + ", orderNo=" + orderNo + ", status=" + status + "]";
    }
}
