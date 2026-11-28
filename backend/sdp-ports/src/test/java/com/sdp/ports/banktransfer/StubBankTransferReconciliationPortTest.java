package com.sdp.ports.banktransfer;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.banktransfer.stub.StubBankTransferReconciliationPort;
import com.sdp.ports.support.MutableClock;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * 本地替身通过对公核销端口的契约测试（契约测试里到账由测试代码触发，所以关掉自动到账）；
 * 另外测替身自己的规则（自动到账的金额尾数、故障注入）。
 */
class StubBankTransferReconciliationPortTest extends BankTransferReconciliationPortContract {

    private final MutableClock clock = MutableClock.atFixedStart();
    private final StubBankTransferReconciliationPort stub = new StubBankTransferReconciliationPort(clock, false);
    private final StubBankTransferReconciliationPort auto = new StubBankTransferReconciliationPort(clock);

    @Override
    protected BankTransferReconciliationPort port() {
        return stub;
    }

    @Override
    protected void bankReceives(String payerAccountName, BigDecimal amount) {
        stub.arrive(payerAccountName, amount);
    }

    @Test
    void 自动到账默认打开_普通金额登记后就匹配成功可以直接核销() {
        TransferClaim claim = auto.submitClaim(submit("k1", "ORD-1", "5000.00"));

        assertThat(claim.match()).isEqualTo(ReceiptMatch.MATCHED);
        assertThat(auto.confirm(new ConfirmTransferCommand("k2", claim.claimId(), FINANCE_USER)).status())
                .isEqualTo(TransferClaimStatus.VERIFIED);
    }

    @Test
    void 应收金额分位是03时到账少一元_金额不符() {
        TransferClaim claim = auto.submitClaim(submit("k1", "ORD-1", "5000.03"));

        assertThat(claim.match()).isEqualTo(ReceiptMatch.AMOUNT_MISMATCH);
        assertThat(claim.receipt().receivedAmount()).isEqualByComparingTo("4999.03");
        assertFailsWith(PortErrorCode.TRANSFER_AMOUNT_MISMATCH,
                () -> auto.confirm(new ConfirmTransferCommand("k2", claim.claimId(), FINANCE_USER)));
    }

    @Test
    void 应收金额分位是04时一直不到账() {
        TransferClaim claim = auto.submitClaim(submit("k1", "ORD-1", "5000.04"));

        assertThat(claim.match()).isEqualTo(ReceiptMatch.RECEIPT_NOT_FOUND);
        assertFailsWith(PortErrorCode.TRANSFER_RECEIPT_NOT_FOUND,
                () -> auto.confirm(new ConfirmTransferCommand("k2", claim.claimId(), FINANCE_USER)));
    }

    @Test
    void 应收金额分位是05时到账的付款户名不同() {
        TransferClaim claim = auto.submitClaim(submit("k1", "ORD-1", "5000.05"));

        assertThat(claim.match()).isEqualTo(ReceiptMatch.PAYER_MISMATCH);
        assertThat(claim.receipt().payerAccountName()).isNotEqualTo(PAYER);
        assertFailsWith(PortErrorCode.TRANSFER_PAYER_MISMATCH,
                () -> auto.confirm(new ConfirmTransferCommand("k2", claim.claimId(), FINANCE_USER)));
    }

    @Test
    void 金额不符的补足差额后仍需退回再重新提交才能核销() {
        TransferClaim claim = auto.submitClaim(submit("k1", "ORD-1", "5000.03"));
        auto.returnForSupplement(new ReturnTransferCommand("k2", claim.claimId(), FINANCE_USER, "差额未补足"));

        auto.arrive(PAYER, new BigDecimal("5000.03"));
        TransferClaim pending = auto.resubmit(
                new ResubmitTransferCommand("k3", claim.claimId(), PAYER, "voucher/1001/ORD-1-v2.pdf"));

        assertThat(pending.match()).isEqualTo(ReceiptMatch.MATCHED);
        assertThat(auto.confirm(new ConfirmTransferCommand("k4", claim.claimId(), FINANCE_USER)).status())
                .isEqualTo(TransferClaimStatus.VERIFIED);
    }

    @Test
    void 故障注入让下一次调用报外部服务不可用_状态不变_可以用同一个幂等键重试() {
        stub.faults().unavailableOnce();
        SubmitTransferClaimCommand command = submit("k1", "ORD-1", "5000.00");

        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, () -> stub.submitClaim(command));
        assertThat(stub.findCurrentClaimOfOrder("ORD-1")).isEmpty();
        assertThat(stub.submitClaim(command).status()).isEqualTo(TransferClaimStatus.PENDING);
    }

    @Test
    void 故障注入可以让接下来的几次调用都报指定的错误() {
        TransferClaim claim = stub.submitClaim(submit("k1", "ORD-1", "5000.00"));
        stub.faults().failNext(2, PortErrorCode.UPSTREAM_TIMEOUT);

        assertFailsWith(PortErrorCode.UPSTREAM_TIMEOUT, () -> stub.queryClaim(claim.claimId()));
        assertFailsWith(PortErrorCode.UPSTREAM_TIMEOUT, () -> stub.queryClaim(claim.claimId()));
        assertThat(stub.queryClaim(claim.claimId()).status()).isEqualTo(TransferClaimStatus.PENDING);
    }

    @Test
    void 清空后替身回到初始状态() {
        TransferClaim claim = stub.submitClaim(submit("k1", "ORD-1", "5000.00"));
        stub.arrive(PAYER, new BigDecimal("5000.00"));

        stub.clear();

        assertFailsWith(PortErrorCode.TRANSFER_CLAIM_NOT_FOUND, () -> stub.queryClaim(claim.claimId()));
        assertThat(stub.submitClaim(submit("k1", "ORD-1", "5000.00")).match())
                .isEqualTo(ReceiptMatch.RECEIPT_NOT_FOUND);
    }
}
