package com.sdp.ports.payment;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;
import java.util.List;

/**
 * 支付收银端口：订单的在线支付走货袋子的支付能力（INT-05、BL-02、US-U10、SQ-09）。
 *
 * <p>对公转账不走这里，走 {@code BankTransferReconciliationPort}。订单的状态（SM-12）由交易模块维护，
 * 这里只管“支付单”：一笔订单的一次在线支付尝试。
 *
 * <p>支付单的状态和允许的转换：
 * <pre>
 * 待支付 PENDING ──支付成功──▶ 已支付 PAID（终态，之后只能退款）
 *                ──支付失败──▶ 支付失败 FAILED（终态）
 *                ──超时或主动关闭──▶ 已关闭 CLOSED（终态）
 * </pre>
 * 其余转换都不允许：已支付的不能再支付、不能关闭；失败和已关闭的不能再变成已支付。
 *
 * <p>规则：
 * <ul>
 *   <li>发起支付、退款是幂等的：同一个幂等键、同样的内容，返回同一个支付单或退款单；内容不同报
 *       {@link PortErrorCode#IDEMPOTENCY_KEY_CONFLICT}。</li>
 *   <li>一笔订单已经有已支付的支付单，再发起报 {@link PortErrorCode#ORDER_ALREADY_PAID}；已经有待支付的
 *       支付单（换了幂等键），报 {@link PortErrorCode#PAYMENT_IN_PROGRESS}。上一笔失败或关闭后可以重新发起。</li>
 *   <li>订单变成“已支付（待生效）”的条件是金额一致（SM-12）。端口返回实付金额，由交易模块与订单应付金额比较。</li>
 *   <li>应付金额 = 原价 − 抵扣额（INT-05“订单支持奖励折扣或抵扣额”），由交易模块算好传入，端口只校验三者自洽。</li>
 * </ul>
 */
public interface PaymentCashierPort {

    /**
     * 发起支付，得到一个待支付的支付单和收银台地址。幂等。
     */
    PaymentRecord createPayment(CreatePaymentCommand command);

    /**
     * 查支付单的最新状态。回调丢失时用它确认结果。到了截止时间还没付的，查到的是已关闭（超时）。
     *
     * @throws com.sdp.common.error.BizException 支付单不存在报 {@link PortErrorCode#PAYMENT_NOT_FOUND}
     */
    PaymentRecord queryPayment(String paymentId);

    /** 一笔订单的全部支付单，按发起的先后。 */
    List<PaymentRecord> listPaymentsOfOrder(String orderNo);

    /**
     * 关闭待支付的支付单（订单取消时用）。已关闭的再关一次原样返回；已支付、支付失败的报
     * {@link PortErrorCode#PAYMENT_STATE_NOT_ALLOWED}。
     */
    PaymentRecord closePayment(String paymentId);

    /**
     * 处理货袋子推来的支付结果回调：验证来源，返回支付单的最新状态。
     *
     * <p>同一条回调重复送达，返回同样的结果，不会让状态变两次。验证不过报
     * {@link PortErrorCode#CALLBACK_VERIFICATION_FAILED}。回调的 HTTP 入口由交易模块的任务写。
     */
    PaymentRecord handlePaymentNotification(InboundNotification notification);

    /**
     * 对已支付的支付单发起退款（BL-07）。幂等。
     *
     * <p>只有已支付的支付单能退，否则报 {@link PortErrorCode#REFUND_NOT_ALLOWED}；
     * 累计退款（处理中和已成功的）不能超过实付金额，否则报 {@link PortErrorCode#REFUND_EXCEEDS_PAID}。
     * 对公转账付款的订单不走这里，由财务线下原路退回。
     */
    RefundRecord refund(RefundCommand command);

    /**
     * 查退款单的最新状态。
     *
     * @throws com.sdp.common.error.BizException 退款单不存在报 {@link PortErrorCode#REFUND_NOT_FOUND}
     */
    RefundRecord queryRefund(String refundId);
}
