package com.sdp.ports.payment;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.payment.stub.StubPaymentCashierPort;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.MutableClock;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 本地替身通过支付收银端口的契约测试；另外测替身自己的规则（金额尾数、故障注入）。
 */
class StubPaymentCashierPortTest extends PaymentCashierPortContract {

    private final MutableClock clock = MutableClock.atFixedStart();
    private final StubPaymentCashierPort stub = new StubPaymentCashierPort(clock);

    @Override
    protected PaymentCashierPort port() {
        return stub;
    }

    @Override
    protected Instant now() {
        return clock.instant();
    }

    @Override
    protected void letTimePass(Duration duration) {
        clock.advance(duration);
    }

    @Override
    protected InboundNotification payerPays(String paymentId) {
        return stub.simulatePaid(paymentId);
    }

    @Override
    protected InboundNotification payerFailsToPay(String paymentId) {
        return stub.simulateFailed(paymentId, PaymentFailureReason.DECLINED);
    }

    @Test
    void 替身的收银台地址是不可解析的地址() {
        PaymentRecord created = stub.createPayment(command(nextKey(), "ORD-1", "1200.00"));

        assertThat(created.cashierUrl().getHost()).isEqualTo("stub.invalid");
    }

    @Test
    void 应付金额分位是01时模拟付款的结果是失败() {
        PaymentRecord created = stub.createPayment(command(nextKey(), "ORD-1", "1200.01"));

        assertThat(stub.simulateUserPays(created.paymentId())).isPresent();

        PaymentRecord queried = stub.queryPayment(created.paymentId());
        assertThat(queried.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(queried.failureReason()).isEqualTo(PaymentFailureReason.INSUFFICIENT_FUNDS);
    }

    @Test
    void 应付金额分位是02时模拟付款的人一直不付到期后超时关闭() {
        PaymentRecord created = stub.createPayment(command(nextKey(), "ORD-1", "1200.02"));

        assertThat(stub.simulateUserPays(created.paymentId())).isEmpty();
        assertThat(stub.queryPayment(created.paymentId()).status()).isEqualTo(PaymentStatus.PENDING);

        clock.advance(Duration.ofMinutes(31));
        PaymentRecord queried = stub.queryPayment(created.paymentId());
        assertThat(queried.status()).isEqualTo(PaymentStatus.CLOSED);
        assertThat(queried.closeReason()).isEqualTo(PaymentCloseReason.EXPIRED);
    }

    @Test
    void 其余金额模拟付款的结果是成功() {
        PaymentRecord created = stub.createPayment(command(nextKey(), "ORD-1", "1200.00"));

        InboundNotification notification = stub.simulateUserPays(created.paymentId()).orElseThrow();

        assertThat(stub.handlePaymentNotification(notification).status()).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    void 默认不自动结算查询不会改变待支付的状态() {
        PaymentRecord created = stub.createPayment(command(nextKey(), "ORD-1", "1200.00"));

        assertThat(stub.queryPayment(created.paymentId()).status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void 打开自动结算后查询时按金额尾数规则给出结果() {
        StubPaymentCashierPort auto = new StubPaymentCashierPort(clock, true, "https://stub.invalid/cashier");
        PaymentRecord ok = auto.createPayment(command("k1", "ORD-1", "1200.00"));
        PaymentRecord fail = auto.createPayment(command("k2", "ORD-2", "1200.01"));
        PaymentRecord unpaid = auto.createPayment(command("k3", "ORD-3", "1200.02"));

        assertThat(auto.queryPayment(ok.paymentId()).status()).isEqualTo(PaymentStatus.PAID);
        assertThat(auto.queryPayment(fail.paymentId()).status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(auto.queryPayment(unpaid.paymentId()).status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void 可以模拟实付金额与应付不一致() {
        PaymentRecord created = stub.createPayment(command(nextKey(), "ORD-1", "1200.00"));

        stub.simulatePaid(created.paymentId(), new BigDecimal("1100.00"));

        PaymentRecord queried = stub.queryPayment(created.paymentId());
        assertThat(queried.status()).isEqualTo(PaymentStatus.PAID);
        assertThat(queried.paidAmount()).isEqualByComparingTo("1100.00");
        assertThat(queried.payableAmount()).isEqualByComparingTo("1200.00");
    }

    @Test
    void 已支付的支付单不能再模拟付款() {
        PaymentRecord paid = paid("ORD-1", "1200.00");

        assertFailsWith(PortErrorCode.ORDER_ALREADY_PAID, () -> stub.simulatePaid(paid.paymentId()));
    }

    @Test
    void 失败和已关闭的支付单不能再变成已支付() {
        PaymentRecord failed = stub.createPayment(command(nextKey(), "ORD-1", "1200.00"));
        stub.simulateFailed(failed.paymentId(), PaymentFailureReason.DECLINED);
        PaymentRecord closed = stub.createPayment(command(nextKey(), "ORD-2", "1200.00"));
        stub.closePayment(closed.paymentId());
        PaymentRecord expired = stub.createPayment(command(nextKey(), "ORD-3", "1200.00"));
        stub.simulateExpired(expired.paymentId());

        assertFailsWith(PortErrorCode.PAYMENT_STATE_NOT_ALLOWED, () -> stub.simulatePaid(failed.paymentId()));
        assertFailsWith(PortErrorCode.PAYMENT_STATE_NOT_ALLOWED, () -> stub.simulatePaid(closed.paymentId()));
        assertFailsWith(PortErrorCode.PAYMENT_STATE_NOT_ALLOWED, () -> stub.simulatePaid(expired.paymentId()));
        assertFailsWith(PortErrorCode.PAYMENT_STATE_NOT_ALLOWED,
                () -> stub.simulateFailed(closed.paymentId(), PaymentFailureReason.OTHER));
        assertThat(stub.queryPayment(expired.paymentId()).closeReason()).isEqualTo(PaymentCloseReason.EXPIRED);
    }

    @Test
    void 被改过内容的回调验证不过() {
        PaymentRecord created = stub.createPayment(command(nextKey(), "ORD-1", "1200.00"));
        InboundNotification genuine = stub.simulatePaid(created.paymentId());
        InboundNotification tampered = new InboundNotification(genuine.headers(),
                genuine.bodyAsUtf8().replace("PAID", "FAILED").getBytes());

        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED, () -> stub.handlePaymentNotification(tampered));
    }

    @Test
    void 另一个替身实例发出的回调验证不过() {
        StubPaymentCashierPort other = new StubPaymentCashierPort(clock);
        PaymentRecord created = other.createPayment(command("k1", "ORD-1", "1200.00"));
        InboundNotification fromOther = other.simulatePaid(created.paymentId());

        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED, () -> stub.handlePaymentNotification(fromOther));
    }

    @Test
    void 退款金额分位是08时停在处理中可以再给结果() {
        PaymentRecord paid = paid("ORD-1", "1200.00");

        RefundRecord processing = stub.refund(
                new RefundCommand("refund-key-1", paid.paymentId(), "RF-1", new BigDecimal("100.08")));
        assertThat(processing.status()).isEqualTo(RefundStatus.PROCESSING);
        assertThat(processing.completedAt()).isNull();

        RefundRecord done = stub.simulateRefundResult(processing.refundId(), true);
        assertThat(done.status()).isEqualTo(RefundStatus.SUCCEEDED);
        assertThat(stub.queryRefund(processing.refundId()).completedAt()).isNotNull();
        assertFailsWith(PortErrorCode.REFUND_STATE_NOT_ALLOWED,
                () -> stub.simulateRefundResult(processing.refundId(), false));
    }

    @Test
    void 退款金额分位是09时退款失败并且不占用可退金额() {
        PaymentRecord paid = paid("ORD-1", "1200.00");

        RefundRecord failed = stub.refund(
                new RefundCommand("refund-key-1", paid.paymentId(), "RF-1", new BigDecimal("100.09")));

        assertThat(failed.status()).isEqualTo(RefundStatus.FAILED);
        assertThat(stub.queryPayment(paid.paymentId()).refundedAmount()).isEqualByComparingTo("0.00");
        RefundRecord full = stub.refund(
                new RefundCommand("refund-key-2", paid.paymentId(), "RF-2", new BigDecimal("1200.00")));
        assertThat(full.status()).isEqualTo(RefundStatus.SUCCEEDED);
    }

    @Test
    void 处理中的退款失败后释放可退金额() {
        PaymentRecord paid = paid("ORD-1", "1200.00");
        RefundRecord processing = stub.refund(
                new RefundCommand("refund-key-1", paid.paymentId(), "RF-1", new BigDecimal("1100.08")));
        assertFailsWith(PortErrorCode.REFUND_EXCEEDS_PAID, () -> stub.refund(
                new RefundCommand("refund-key-2", paid.paymentId(), "RF-2", new BigDecimal("200.00"))));

        stub.simulateRefundResult(processing.refundId(), false);

        assertThat(stub.refund(new RefundCommand("refund-key-2", paid.paymentId(), "RF-2",
                new BigDecimal("200.00"))).status()).isEqualTo(RefundStatus.SUCCEEDED);
    }

    @Test
    void 故障注入让下一次调用报外部服务不可用状态不变可以用同一个幂等键重试() {
        stub.faults().unavailableOnce();
        String key = nextKey();

        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE,
                () -> stub.createPayment(command(key, "ORD-1", "1200.00")));
        assertThat(stub.listPaymentsOfOrder("ORD-1")).isEmpty();

        assertThat(stub.createPayment(command(key, "ORD-1", "1200.00")).status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void 故障注入可以模拟调用超时() {
        PaymentRecord created = stub.createPayment(command(nextKey(), "ORD-1", "1200.00"));
        stub.faults().timeoutOnce();

        assertFailsWith(PortErrorCode.UPSTREAM_TIMEOUT, () -> stub.queryPayment(created.paymentId()));
        assertThat(stub.queryPayment(created.paymentId()).status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void 清空后替身回到初始状态() {
        PaymentRecord created = stub.createPayment(command(nextKey(), "ORD-1", "1200.00"));

        stub.clear();

        assertFailsWith(PortErrorCode.PAYMENT_NOT_FOUND, () -> stub.queryPayment(created.paymentId()));
        assertThat(stub.listPaymentsOfOrder("ORD-1")).isEmpty();
    }
}
