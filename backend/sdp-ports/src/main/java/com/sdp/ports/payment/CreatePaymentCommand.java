package com.sdp.ports.payment;

import com.sdp.ports.support.PortArgs;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 发起一次在线支付。
 *
 * @param idempotencyKey    幂等键。同一笔订单的同一次支付尝试，重试时保持不变
 * @param orderNo           本板块的订单号
 * @param payerEnterpriseId 付款企业（购买主体里下单的企业），从登录态取
 * @param payableAmount     应付金额，元，最多两位小数，大于零
 * @param originalAmount    抵扣前的金额
 * @param deductionAmount   奖励折扣或抵扣额；没有抵扣时为零
 * @param subject           收银台上显示的订单标题。只写商品，不写别的企业的名称，不写任何数据量
 * @param expireAt          支付截止时间：到时还没付，支付单自动关闭（待支付订单的自动取消时限是参数，由交易模块算出）
 */
public record CreatePaymentCommand(String idempotencyKey, String orderNo, long payerEnterpriseId,
                                   BigDecimal payableAmount, BigDecimal originalAmount, BigDecimal deductionAmount,
                                   String subject, Instant expireAt) {

    public CreatePaymentCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        orderNo = PortArgs.requireText(orderNo, "orderNo");
        PortArgs.requirePositiveId(payerEnterpriseId, "payerEnterpriseId");
        payableAmount = PortArgs.requirePositiveAmount(payableAmount, "payableAmount");
        originalAmount = PortArgs.requirePositiveAmount(originalAmount, "originalAmount");
        deductionAmount = PortArgs.requireNonNegativeAmount(deductionAmount, "deductionAmount");
        if (originalAmount.subtract(deductionAmount).compareTo(payableAmount) != 0) {
            throw PortArgs.invalid("payableAmount");
        }
        subject = PortArgs.requireText(subject, "subject");
        PortArgs.requireNonNull(expireAt, "expireAt");
    }

    /** 没有抵扣的订单。 */
    public static CreatePaymentCommand withoutDeduction(String idempotencyKey, String orderNo, long payerEnterpriseId,
                                                        BigDecimal payableAmount, String subject, Instant expireAt) {
        return new CreatePaymentCommand(idempotencyKey, orderNo, payerEnterpriseId, payableAmount, payableAmount,
                BigDecimal.ZERO, subject, expireAt);
    }

    /** 金额不进日志。 */
    @Override
    public String toString() {
        return "CreatePaymentCommand[orderNo=" + orderNo + ", expireAt=" + expireAt + "]";
    }
}
