package com.sdp.ports.payment.stub;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.payment.CreatePaymentCommand;
import com.sdp.ports.payment.PaymentCashierPort;
import com.sdp.ports.payment.PaymentCloseReason;
import com.sdp.ports.payment.PaymentFailureReason;
import com.sdp.ports.payment.PaymentRecord;
import com.sdp.ports.payment.PaymentStatus;
import com.sdp.ports.payment.RefundCommand;
import com.sdp.ports.payment.RefundRecord;
import com.sdp.ports.payment.RefundStatus;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.PortArgs;
import com.sdp.ports.support.StubCallbackCodec;
import com.sdp.ports.support.StubFaults;
import com.sdp.ports.support.StubIdempotency;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 支付收银端口的本地替身。状态放在内存里，不连任何支付渠道，不会真的收款或退款。
 *
 * <p>替身扮演“货袋子支付”这一侧：支付单发起后停在待支付，要有人“去付款”才会变。去付款的办法：
 * <ul>
 *   <li>测试代码直接调 {@link #simulatePaid}、{@link #simulateFailed}、{@link #simulateExpired}，
 *       或者把时钟拨过截止时间。前两个方法返回一条回调通知，交给 {@link #handlePaymentNotification}
 *       就走了一遍“支付回调”的路径；不处理这条通知，就是“回调丢失”，之后用 {@link #queryPayment} 也能查到结果。</li>
 *   <li>按金额尾数的规则 {@link #simulateUserPays}：应付金额的分位是 01 的支付失败（余额不足），
 *       02 的一直不付（到截止时间自动关闭），其余的支付成功。</li>
 *   <li>配置 {@code sdp.ports.payment.stub.auto-settle=true} 时，查询待支付的支付单会自动按上面的金额尾数规则结算，
 *       方便没有测试代码的联调环境把流程走下去。默认关闭。</li>
 * </ul>
 * 退款默认立即成功；退款金额的分位是 08 的停在处理中（用 {@link #simulateRefundResult} 给结果），09 的退款失败。
 */
public class StubPaymentCashierPort implements PaymentCashierPort, LocalStub {

    private static final Logger log = LoggerFactory.getLogger(StubPaymentCashierPort.class);

    private static final class Payment {
        String paymentId;
        CreatePaymentCommand command;
        PaymentStatus status = PaymentStatus.PENDING;
        Instant createdAt;
        BigDecimal paidAmount;
        Instant paidAt;
        PaymentFailureReason failureReason;
        PaymentCloseReason closeReason;
    }

    private static final class Refund {
        String refundId;
        RefundCommand command;
        RefundStatus status;
        Instant requestedAt;
        Instant completedAt;
    }

    private final Clock clock;
    private final boolean autoSettle;
    private final String cashierBaseUrl;
    private final StubFaults faults = new StubFaults();
    private final StubCallbackCodec codec = new StubCallbackCodec("payment");
    private final StubIdempotency createKeys = new StubIdempotency();
    private final StubIdempotency refundKeys = new StubIdempotency();
    private final Map<String, Payment> payments = new LinkedHashMap<>();
    private final Map<String, Refund> refunds = new LinkedHashMap<>();
    private long sequence;

    public StubPaymentCashierPort(Clock clock) {
        this(clock, false, "https://stub.invalid/cashier");
    }

    /**
     * @param autoSettle     查询时是否自动按金额尾数规则结算
     * @param cashierBaseUrl 收银台地址的前缀。替身没有收银台页面，默认用不可解析的 .invalid 域名
     */
    public StubPaymentCashierPort(Clock clock, boolean autoSettle, String cashierBaseUrl) {
        this.clock = clock;
        this.autoSettle = autoSettle;
        this.cashierBaseUrl = cashierBaseUrl;
    }

    @Override
    public synchronized PaymentRecord createPayment(CreatePaymentCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String paymentId = createKeys.execute(command.idempotencyKey(), command, () -> {
            Instant now = clock.instant();
            if (!command.expireAt().isAfter(now)) {
                throw PortArgs.invalid("expireAt");
            }
            for (Payment existing : payments.values()) {
                if (!existing.command.orderNo().equals(command.orderNo())) {
                    continue;
                }
                refreshExpiry(existing);
                if (existing.status == PaymentStatus.PAID) {
                    throw new BizException(PortErrorCode.ORDER_ALREADY_PAID);
                }
                if (existing.status == PaymentStatus.PENDING) {
                    throw new BizException(PortErrorCode.PAYMENT_IN_PROGRESS);
                }
            }
            Payment payment = new Payment();
            payment.paymentId = "STUBPAY-" + (++sequence);
            payment.command = command;
            payment.createdAt = now;
            payments.put(payment.paymentId, payment);
            log.info("替身支付：发起支付单 {}，订单 {}", payment.paymentId, command.orderNo());
            return payment.paymentId;
        });
        return snapshot(refreshExpiry(payments.get(paymentId)));
    }

    @Override
    public synchronized PaymentRecord queryPayment(String paymentId) {
        faults.check();
        Payment payment = refreshExpiry(requirePayment(paymentId));
        if (autoSettle && payment.status == PaymentStatus.PENDING) {
            settleByAmountRule(payment);
        }
        return snapshot(payment);
    }

    @Override
    public synchronized List<PaymentRecord> listPaymentsOfOrder(String orderNo) {
        faults.check();
        String no = PortArgs.requireText(orderNo, "orderNo");
        List<PaymentRecord> result = new ArrayList<>();
        for (Payment payment : payments.values()) {
            if (payment.command.orderNo().equals(no)) {
                result.add(snapshot(refreshExpiry(payment)));
            }
        }
        return result;
    }

    @Override
    public synchronized PaymentRecord closePayment(String paymentId) {
        faults.check();
        Payment payment = refreshExpiry(requirePayment(paymentId));
        if (payment.status == PaymentStatus.PENDING) {
            payment.status = PaymentStatus.CLOSED;
            payment.closeReason = PaymentCloseReason.CLOSED_BY_MERCHANT;
            log.info("替身支付：支付单 {} 已关闭", payment.paymentId);
        } else if (payment.status != PaymentStatus.CLOSED) {
            throw new BizException(PortErrorCode.PAYMENT_STATE_NOT_ALLOWED);
        }
        return snapshot(payment);
    }

    @Override
    public synchronized PaymentRecord handlePaymentNotification(InboundNotification notification) {
        faults.check();
        Map<String, String> fields = codec.decode(notification);
        return snapshot(refreshExpiry(requirePayment(fields.get("paymentId"))));
    }

    @Override
    public synchronized RefundRecord refund(RefundCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String refundId = refundKeys.execute(command.idempotencyKey(), command, () -> {
            Payment payment = requirePayment(command.paymentId());
            if (payment.status != PaymentStatus.PAID) {
                throw new BizException(PortErrorCode.REFUND_NOT_ALLOWED);
            }
            if (refundedAmount(payment.paymentId).add(command.refundAmount()).compareTo(payment.paidAmount) > 0) {
                throw new BizException(PortErrorCode.REFUND_EXCEEDS_PAID);
            }
            Refund refund = new Refund();
            refund.refundId = "STUBREF-" + (++sequence);
            refund.command = command;
            refund.requestedAt = clock.instant();
            int cents = cents(command.refundAmount());
            if (cents == 8) {
                refund.status = RefundStatus.PROCESSING;
            } else {
                refund.status = cents == 9 ? RefundStatus.FAILED : RefundStatus.SUCCEEDED;
                refund.completedAt = refund.requestedAt;
            }
            refunds.put(refund.refundId, refund);
            log.info("替身支付：支付单 {} 发起退款 {}，结果 {}", payment.paymentId, refund.refundId, refund.status);
            return refund.refundId;
        });
        return snapshot(refunds.get(refundId));
    }

    @Override
    public synchronized RefundRecord queryRefund(String refundId) {
        faults.check();
        return snapshot(requireRefund(refundId));
    }

    @Override
    public StubFaults faults() {
        return faults;
    }

    // ---------- 以下是替身专有的方法：扮演付款的人和货袋子 ----------

    /** 模拟用户按应付金额付款成功。返回货袋子会推来的回调通知。 */
    public synchronized InboundNotification simulatePaid(String paymentId) {
        Payment payment = refreshExpiry(requirePayment(paymentId));
        return markPaid(payment, payment.command.payableAmount());
    }

    /** 模拟用户付了一个与应付不同的金额，用来测交易模块“金额不一致不生效”的分支。 */
    public synchronized InboundNotification simulatePaid(String paymentId, BigDecimal paidAmount) {
        Payment payment = refreshExpiry(requirePayment(paymentId));
        return markPaid(payment, PortArgs.requirePositiveAmount(paidAmount, "paidAmount"));
    }

    /** 模拟支付失败。返回货袋子会推来的回调通知。 */
    public synchronized InboundNotification simulateFailed(String paymentId, PaymentFailureReason reason) {
        Payment payment = refreshExpiry(requirePayment(paymentId));
        requirePending(payment);
        payment.status = PaymentStatus.FAILED;
        payment.failureReason = reason == null ? PaymentFailureReason.OTHER : reason;
        return notificationOf(payment);
    }

    /** 模拟到了截止时间还没付：支付单变成已关闭（超时）。也可以直接把时钟拨过截止时间。 */
    public synchronized void simulateExpired(String paymentId) {
        Payment payment = refreshExpiry(requirePayment(paymentId));
        requirePending(payment);
        payment.status = PaymentStatus.CLOSED;
        payment.closeReason = PaymentCloseReason.EXPIRED;
    }

    /**
     * 模拟用户去付款，结果按金额尾数规则定：分位 01 失败（余额不足），02 不付（没有回调），其余成功。
     *
     * @return 货袋子会推来的回调通知；用户没付时为空
     */
    public synchronized Optional<InboundNotification> simulateUserPays(String paymentId) {
        Payment payment = refreshExpiry(requirePayment(paymentId));
        requirePending(payment);
        return settleByAmountRule(payment);
    }

    /** 给停在处理中的退款一个结果。 */
    public synchronized RefundRecord simulateRefundResult(String refundId, boolean succeeded) {
        Refund refund = requireRefund(refundId);
        if (refund.status != RefundStatus.PROCESSING) {
            throw new BizException(PortErrorCode.REFUND_STATE_NOT_ALLOWED);
        }
        refund.status = succeeded ? RefundStatus.SUCCEEDED : RefundStatus.FAILED;
        refund.completedAt = clock.instant();
        return snapshot(refund);
    }

    public synchronized void clear() {
        payments.clear();
        refunds.clear();
        createKeys.clear();
        refundKeys.clear();
        faults.clear();
    }

    private Optional<InboundNotification> settleByAmountRule(Payment payment) {
        int cents = cents(payment.command.payableAmount());
        if (cents == 1) {
            payment.status = PaymentStatus.FAILED;
            payment.failureReason = PaymentFailureReason.INSUFFICIENT_FUNDS;
            return Optional.of(notificationOf(payment));
        }
        if (cents == 2) {
            return Optional.empty();
        }
        return Optional.of(markPaid(payment, payment.command.payableAmount()));
    }

    private InboundNotification markPaid(Payment payment, BigDecimal paidAmount) {
        requirePending(payment);
        payment.status = PaymentStatus.PAID;
        payment.paidAmount = paidAmount;
        payment.paidAt = clock.instant();
        log.info("替身支付：支付单 {} 已支付", payment.paymentId);
        return notificationOf(payment);
    }

    /** 已支付的不能再支付；失败、已关闭的不能再变。 */
    private void requirePending(Payment payment) {
        if (payment.status == PaymentStatus.PAID) {
            throw new BizException(PortErrorCode.ORDER_ALREADY_PAID);
        }
        if (payment.status != PaymentStatus.PENDING) {
            throw new BizException(PortErrorCode.PAYMENT_STATE_NOT_ALLOWED);
        }
    }

    private InboundNotification notificationOf(Payment payment) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("paymentId", payment.paymentId);
        fields.put("status", payment.status.name());
        return codec.encode(fields);
    }

    private Payment refreshExpiry(Payment payment) {
        if (payment.status == PaymentStatus.PENDING && !clock.instant().isBefore(payment.command.expireAt())) {
            payment.status = PaymentStatus.CLOSED;
            payment.closeReason = PaymentCloseReason.EXPIRED;
        }
        return payment;
    }

    private Payment requirePayment(String paymentId) {
        Payment payment = payments.get(PortArgs.requireText(paymentId, "paymentId"));
        if (payment == null) {
            throw new BizException(PortErrorCode.PAYMENT_NOT_FOUND);
        }
        return payment;
    }

    private Refund requireRefund(String refundId) {
        Refund refund = refunds.get(PortArgs.requireText(refundId, "refundId"));
        if (refund == null) {
            throw new BizException(PortErrorCode.REFUND_NOT_FOUND);
        }
        return refund;
    }

    private BigDecimal refundedAmount(String paymentId) {
        BigDecimal total = BigDecimal.ZERO.setScale(PortArgs.AMOUNT_SCALE);
        for (Refund refund : refunds.values()) {
            if (refund.command.paymentId().equals(paymentId) && refund.status != RefundStatus.FAILED) {
                total = total.add(refund.command.refundAmount());
            }
        }
        return total;
    }

    private static int cents(BigDecimal amount) {
        return amount.remainder(BigDecimal.ONE).movePointRight(PortArgs.AMOUNT_SCALE).intValueExact();
    }

    private PaymentRecord snapshot(Payment payment) {
        CreatePaymentCommand command = payment.command;
        return new PaymentRecord(payment.paymentId, command.orderNo(), command.payerEnterpriseId(),
                command.payableAmount(), payment.status, URI.create(cashierBaseUrl + "/" + payment.paymentId),
                command.expireAt(), payment.createdAt, payment.paidAmount, payment.paidAt, payment.failureReason,
                payment.closeReason, refundedAmount(payment.paymentId));
    }

    private RefundRecord snapshot(Refund refund) {
        RefundCommand command = refund.command;
        return new RefundRecord(refund.refundId, command.paymentId(), command.refundNo(), command.refundAmount(),
                refund.status, refund.requestedAt, refund.completedAt);
    }
}
