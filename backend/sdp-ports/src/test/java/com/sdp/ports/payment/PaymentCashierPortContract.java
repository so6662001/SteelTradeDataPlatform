package com.sdp.ports.payment;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static com.sdp.ports.support.PortAssertions.forgedNotification;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 支付收银端口的契约测试。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口，并扮演“端口外面的世界”：付款的人、时间。
 */
public abstract class PaymentCashierPortContract {

    protected abstract PaymentCashierPort port();

    /** 端口所用时钟的当前时刻。 */
    protected abstract Instant now();

    /** 让时间过去这么久。 */
    protected abstract void letTimePass(Duration duration);

    /** 付款的人按应付金额付款成功。返回货袋子推来的回调。 */
    protected abstract InboundNotification payerPays(String paymentId);

    /** 付款的人付款失败。返回货袋子推来的回调。 */
    protected abstract InboundNotification payerFailsToPay(String paymentId);

    private int sequence;

    protected String nextKey() {
        return "pay-key-" + (++sequence);
    }

    protected CreatePaymentCommand command(String key, String orderNo, String amount) {
        return CreatePaymentCommand.withoutDeduction(key, orderNo, 1001L, new BigDecimal(amount), "数据服务订单",
                now().plus(Duration.ofMinutes(30)));
    }

    protected PaymentRecord paid(String orderNo, String amount) {
        PaymentRecord created = port().createPayment(command(nextKey(), orderNo, amount));
        payerPays(created.paymentId());
        return port().queryPayment(created.paymentId());
    }

    @Test
    void 发起支付得到待支付的支付单和收银台地址() {
        PaymentRecord created = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));

        assertThat(created.paymentId()).isNotBlank();
        assertThat(created.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(created.orderNo()).isEqualTo("ORD-1");
        assertThat(created.payerEnterpriseId()).isEqualTo(1001L);
        assertThat(created.payableAmount()).isEqualByComparingTo("1200.00");
        assertThat(created.cashierUrl()).isNotNull();
        assertThat(created.paidAmount()).isNull();
        assertThat(created.paidAt()).isNull();
        assertThat(created.isPaid()).isFalse();
        assertThat(port().queryPayment(created.paymentId()).status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void 同一个幂等键重复发起返回同一个支付单() {
        String key = nextKey();
        PaymentRecord first = port().createPayment(command(key, "ORD-1", "1200.00"));
        PaymentRecord second = port().createPayment(command(key, "ORD-1", "1200.00"));

        assertThat(second.paymentId()).isEqualTo(first.paymentId());
        assertThat(port().listPaymentsOfOrder("ORD-1")).hasSize(1);
    }

    @Test
    void 支付成功之后用同一个幂等键重试仍返回原支付单() {
        String key = nextKey();
        PaymentRecord first = port().createPayment(command(key, "ORD-1", "1200.00"));
        payerPays(first.paymentId());

        PaymentRecord again = port().createPayment(command(key, "ORD-1", "1200.00"));

        assertThat(again.paymentId()).isEqualTo(first.paymentId());
        assertThat(again.status()).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    void 同一个幂等键内容不同报幂等键冲突() {
        String key = nextKey();
        port().createPayment(command(key, "ORD-1", "1200.00"));

        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT,
                () -> port().createPayment(command(key, "ORD-1", "1300.00")));
    }

    @Test
    void 订单已有待支付的支付单时换幂等键再发起报支付进行中() {
        port().createPayment(command(nextKey(), "ORD-1", "1200.00"));

        assertFailsWith(PortErrorCode.PAYMENT_IN_PROGRESS,
                () -> port().createPayment(command(nextKey(), "ORD-1", "1200.00")));
    }

    @Test
    void 付款成功后查到已支付和实付金额() {
        PaymentRecord created = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));

        InboundNotification notification = payerPays(created.paymentId());
        PaymentRecord fromCallback = port().handlePaymentNotification(notification);
        PaymentRecord queried = port().queryPayment(created.paymentId());

        assertThat(fromCallback.paymentId()).isEqualTo(created.paymentId());
        assertThat(fromCallback.status()).isEqualTo(PaymentStatus.PAID);
        assertThat(queried.status()).isEqualTo(PaymentStatus.PAID);
        assertThat(queried.isPaid()).isTrue();
        assertThat(queried.paidAmount()).isEqualByComparingTo("1200.00");
        assertThat(queried.paidAt()).isNotNull();
    }

    @Test
    void 同一条支付回调重复送达结果相同() {
        PaymentRecord created = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));
        InboundNotification notification = payerPays(created.paymentId());

        PaymentRecord first = port().handlePaymentNotification(notification);
        PaymentRecord second = port().handlePaymentNotification(notification);

        assertThat(second).isEqualTo(first);
        assertThat(port().listPaymentsOfOrder("ORD-1")).hasSize(1);
    }

    @Test
    void 来源不明的回调报回调验证失败() {
        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> port().handlePaymentNotification(forgedNotification()));
    }

    @Test
    void 订单已支付再发起支付报订单已支付() {
        paid("ORD-1", "1200.00");

        assertFailsWith(PortErrorCode.ORDER_ALREADY_PAID,
                () -> port().createPayment(command(nextKey(), "ORD-1", "1200.00")));
    }

    @Test
    void 支付失败后状态是支付失败并且可以重新发起() {
        PaymentRecord created = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));

        PaymentRecord failed = port().handlePaymentNotification(payerFailsToPay(created.paymentId()));

        assertThat(failed.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(failed.failureReason()).isNotNull();
        assertThat(failed.paidAmount()).isNull();

        PaymentRecord retry = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));
        assertThat(retry.paymentId()).isNotEqualTo(created.paymentId());
        assertThat(retry.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(port().listPaymentsOfOrder("ORD-1")).extracting(PaymentRecord::paymentId)
                .containsExactly(created.paymentId(), retry.paymentId());
    }

    @Test
    void 到截止时间没有支付的支付单变成已关闭原因是超时() {
        PaymentRecord created = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));

        letTimePass(Duration.ofMinutes(31));
        PaymentRecord queried = port().queryPayment(created.paymentId());

        assertThat(queried.status()).isEqualTo(PaymentStatus.CLOSED);
        assertThat(queried.closeReason()).isEqualTo(PaymentCloseReason.EXPIRED);
    }

    @Test
    void 超时关闭后可以重新发起支付() {
        port().createPayment(command(nextKey(), "ORD-1", "1200.00"));
        letTimePass(Duration.ofMinutes(31));

        PaymentRecord retry = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));

        assertThat(retry.status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void 主动关闭待支付的支付单并且重复关闭结果相同() {
        PaymentRecord created = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));

        PaymentRecord closed = port().closePayment(created.paymentId());
        PaymentRecord again = port().closePayment(created.paymentId());

        assertThat(closed.status()).isEqualTo(PaymentStatus.CLOSED);
        assertThat(closed.closeReason()).isEqualTo(PaymentCloseReason.CLOSED_BY_MERCHANT);
        assertThat(again).isEqualTo(closed);
    }

    @Test
    void 已支付的支付单不能关闭() {
        PaymentRecord paid = paid("ORD-1", "1200.00");

        assertFailsWith(PortErrorCode.PAYMENT_STATE_NOT_ALLOWED, () -> port().closePayment(paid.paymentId()));
        assertThat(port().queryPayment(paid.paymentId()).status()).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    void 支付失败的支付单不能关闭() {
        PaymentRecord created = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));
        payerFailsToPay(created.paymentId());

        assertFailsWith(PortErrorCode.PAYMENT_STATE_NOT_ALLOWED, () -> port().closePayment(created.paymentId()));
    }

    @Test
    void 查不存在的支付单报支付单不存在() {
        assertFailsWith(PortErrorCode.PAYMENT_NOT_FOUND, () -> port().queryPayment("no-such-payment"));
        assertFailsWith(PortErrorCode.PAYMENT_NOT_FOUND, () -> port().closePayment("no-such-payment"));
    }

    @Test
    void 没有支付单的订单查到空列表() {
        assertThat(port().listPaymentsOfOrder("ORD-NONE")).isEmpty();
    }

    @Test
    void 截止时间已过的支付请求被拒绝() {
        CreatePaymentCommand expired = CreatePaymentCommand.withoutDeduction(nextKey(), "ORD-1",
                1001L, new BigDecimal("1200.00"), "数据服务订单", now().minusSeconds(1));

        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> port().createPayment(expired));
    }

    @Test
    void 带抵扣的订单按抵扣后的应付金额支付() {
        CreatePaymentCommand withDeduction = new CreatePaymentCommand(nextKey(), "ORD-1", 1001L,
                new BigDecimal("1000.00"), new BigDecimal("1200.00"), new BigDecimal("200.00"), "数据服务订单",
                now().plus(Duration.ofMinutes(30)));

        PaymentRecord created = port().createPayment(withDeduction);
        payerPays(created.paymentId());

        assertThat(port().queryPayment(created.paymentId()).paidAmount()).isEqualByComparingTo("1000.00");
    }

    @Test
    void 应付金额与原价减抵扣不一致的请求被拒绝() {
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new CreatePaymentCommand(nextKey(), "ORD-1",
                1001L, new BigDecimal("1000.00"), new BigDecimal("1200.00"), new BigDecimal("100.00"), "数据服务订单",
                now().plus(Duration.ofMinutes(30))));
    }

    @Test
    void 金额必须大于零且最多两位小数() {
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> command(nextKey(), "ORD-1", "0.00"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> command(nextKey(), "ORD-1", "-1.00"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> command(nextKey(), "ORD-1", "1.005"));
    }

    @Test
    void 缺少必填项的请求被拒绝() {
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> command(null, "ORD-1", "1200.00"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> command(nextKey(), " ", "1200.00"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().createPayment(null));
    }

    @Test
    void 已支付的支付单可以全额退款并且幂等() {
        PaymentRecord paid = paid("ORD-1", "1200.00");
        RefundCommand refund = new RefundCommand("refund-key-1", paid.paymentId(), "RF-1", new BigDecimal("1200.00"));

        RefundRecord first = port().refund(refund);
        RefundRecord second = port().refund(refund);

        assertThat(first.refundId()).isNotBlank();
        assertThat(first.paymentId()).isEqualTo(paid.paymentId());
        assertThat(first.refundAmount()).isEqualByComparingTo("1200.00");
        assertThat(first.status()).isIn(RefundStatus.PROCESSING, RefundStatus.SUCCEEDED);
        assertThat(second.refundId()).isEqualTo(first.refundId());
        assertThat(port().queryRefund(first.refundId()).refundId()).isEqualTo(first.refundId());
        assertThat(port().queryPayment(paid.paymentId()).refundedAmount()).isEqualByComparingTo("1200.00");
        assertThat(port().queryPayment(paid.paymentId()).status()).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    void 退款的幂等键内容不同报幂等键冲突() {
        PaymentRecord paid = paid("ORD-1", "1200.00");
        port().refund(new RefundCommand("refund-key-1", paid.paymentId(), "RF-1", new BigDecimal("100.00")));

        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT, () -> port().refund(
                new RefundCommand("refund-key-1", paid.paymentId(), "RF-1", new BigDecimal("200.00"))));
    }

    @Test
    void 可以分次退款但累计不能超过实付金额() {
        PaymentRecord paid = paid("ORD-1", "1200.00");
        port().refund(new RefundCommand("refund-key-1", paid.paymentId(), "RF-1", new BigDecimal("700.00")));
        port().refund(new RefundCommand("refund-key-2", paid.paymentId(), "RF-2", new BigDecimal("500.00")));

        assertFailsWith(PortErrorCode.REFUND_EXCEEDS_PAID, () -> port().refund(
                new RefundCommand("refund-key-3", paid.paymentId(), "RF-3", new BigDecimal("0.10"))));
        assertThat(port().queryPayment(paid.paymentId()).refundedAmount()).isEqualByComparingTo("1200.00");
    }

    @Test
    void 单笔退款超过实付金额被拒绝() {
        PaymentRecord paid = paid("ORD-1", "1200.00");

        assertFailsWith(PortErrorCode.REFUND_EXCEEDS_PAID, () -> port().refund(
                new RefundCommand("refund-key-1", paid.paymentId(), "RF-1", new BigDecimal("1200.10"))));
    }

    @Test
    void 没有支付成功的支付单不能退款() {
        PaymentRecord pending = port().createPayment(command(nextKey(), "ORD-1", "1200.00"));

        assertFailsWith(PortErrorCode.REFUND_NOT_ALLOWED, () -> port().refund(
                new RefundCommand("refund-key-1", pending.paymentId(), "RF-1", new BigDecimal("100.00"))));

        port().closePayment(pending.paymentId());
        assertFailsWith(PortErrorCode.REFUND_NOT_ALLOWED, () -> port().refund(
                new RefundCommand("refund-key-2", pending.paymentId(), "RF-2", new BigDecimal("100.00"))));
    }

    @Test
    void 对不存在的支付单退款报支付单不存在() {
        assertFailsWith(PortErrorCode.PAYMENT_NOT_FOUND, () -> port().refund(
                new RefundCommand("refund-key-1", "no-such-payment", "RF-1", new BigDecimal("100.00"))));
    }

    @Test
    void 查不存在的退款单报退款单不存在() {
        assertFailsWith(PortErrorCode.REFUND_NOT_FOUND, () -> port().queryRefund("no-such-refund"));
    }

    @Test
    void 支付单和请求的文字描述里不带金额() {
        PaymentRecord created = port().createPayment(command(nextKey(), "ORD-1", "98765.43"));

        assertThat(created.toString()).doesNotContain("98765");
        assertThat(command(nextKey(), "ORD-2", "98765.43").toString()).doesNotContain("98765");
    }
}
