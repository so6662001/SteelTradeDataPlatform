package com.sdp.ports.banktransfer;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * 对公核销端口的契约测试（货袋子提供这项能力时）。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口，并扮演银行：让一笔钱到账。端口不能自己凭空生成到账流水。
 */
public abstract class BankTransferReconciliationPortContract {

    protected static final String PAYER = "华东某钢厂有限公司";
    protected static final long FINANCE_USER = 9001L;

    protected abstract BankTransferReconciliationPort port();

    /** 银行收到一笔钱。 */
    protected abstract void bankReceives(String payerAccountName, BigDecimal amount);

    private int sequence;

    protected String nextKey() {
        return "trf-key-" + (++sequence);
    }

    protected SubmitTransferClaimCommand submit(String key, String orderNo, String amount) {
        return new SubmitTransferClaimCommand(key, orderNo, 1001L, PAYER, new BigDecimal(amount),
                "voucher/1001/" + orderNo + ".pdf");
    }

    protected TransferClaim submitted(String orderNo, String amount) {
        return port().submitClaim(submit(nextKey(), orderNo, amount));
    }

    protected TransferClaim verified(String orderNo, String amount) {
        TransferClaim claim = submitted(orderNo, amount);
        bankReceives(PAYER, new BigDecimal(amount));
        return port().confirm(new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER));
    }

    @Test
    void 能力是已提供() {
        assertThat(port().availability()).isEqualTo(PortAvailability.PROVIDED);
        assertThat(port().availability().isProvided()).isTrue();
    }

    @Test
    void 登记对公转账得到待核销的记录_到账前匹配结果是未到账() {
        TransferClaim claim = submitted("ORD-1", "5000.00");

        assertThat(claim.claimId()).isNotBlank();
        assertThat(claim.status()).isEqualTo(TransferClaimStatus.PENDING);
        assertThat(claim.orderNo()).isEqualTo("ORD-1");
        assertThat(claim.expectedAmount()).isEqualByComparingTo("5000.00");
        assertThat(claim.match()).isEqualTo(ReceiptMatch.RECEIPT_NOT_FOUND);
        assertThat(claim.receipt()).isNull();
        assertThat(claim.verifiedAt()).isNull();
        assertThat(claim.verifiedByUserId()).isNull();
        assertThat(claim.isVerified()).isFalse();
    }

    @Test
    void 同一个幂等键重复登记返回同一笔记录() {
        String key = nextKey();
        TransferClaim first = port().submitClaim(submit(key, "ORD-1", "5000.00"));
        TransferClaim second = port().submitClaim(submit(key, "ORD-1", "5000.00"));

        assertThat(second.claimId()).isEqualTo(first.claimId());
    }

    @Test
    void 同一个幂等键内容不同报幂等键冲突() {
        String key = nextKey();
        port().submitClaim(submit(key, "ORD-1", "5000.00"));

        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT,
                () -> port().submitClaim(submit(key, "ORD-1", "6000.00")));
    }

    @Test
    void 订单已有处理中的对公转账时换幂等键再登记被拒绝() {
        submitted("ORD-1", "5000.00");

        assertFailsWith(PortErrorCode.TRANSFER_CLAIM_EXISTS,
                () -> port().submitClaim(submit(nextKey(), "ORD-1", "5000.00")));
    }

    @Test
    void 金额和户名都一致的到账流水匹配成功() {
        TransferClaim claim = submitted("ORD-1", "5000.00");

        bankReceives(PAYER, new BigDecimal("5000.00"));
        TransferClaim queried = port().queryClaim(claim.claimId());

        assertThat(queried.match()).isEqualTo(ReceiptMatch.MATCHED);
        assertThat(queried.receipt()).isNotNull();
        assertThat(queried.receipt().receivedAmount()).isEqualByComparingTo("5000.00");
        assertThat(queried.receipt().payerAccountName()).isEqualTo(PAYER);
        assertThat(queried.receipt().bankSerialNo()).isNotBlank();
        assertThat(queried.status()).isEqualTo(TransferClaimStatus.PENDING);
    }

    @Test
    void 匹配成功后财务确认核销_记录核销人和时间() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        bankReceives(PAYER, new BigDecimal("5000.00"));

        TransferClaim verified = port().confirm(new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER));

        assertThat(verified.status()).isEqualTo(TransferClaimStatus.VERIFIED);
        assertThat(verified.isVerified()).isTrue();
        assertThat(verified.match()).isEqualTo(ReceiptMatch.MATCHED);
        assertThat(verified.receipt()).isNotNull();
        assertThat(verified.verifiedAt()).isNotNull();
        assertThat(verified.verifiedByUserId()).isEqualTo(FINANCE_USER);
        assertThat(port().queryClaim(claim.claimId()).status()).isEqualTo(TransferClaimStatus.VERIFIED);
    }

    @Test
    void 同一个幂等键重复确认核销结果相同() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        bankReceives(PAYER, new BigDecimal("5000.00"));
        ConfirmTransferCommand confirm = new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER);

        TransferClaim first = port().confirm(confirm);
        TransferClaim second = port().confirm(confirm);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 已核销的不能重复核销() {
        TransferClaim verified = verified("ORD-1", "5000.00");

        assertFailsWith(PortErrorCode.TRANSFER_ALREADY_VERIFIED,
                () -> port().confirm(new ConfirmTransferCommand(nextKey(), verified.claimId(), FINANCE_USER)));
    }

    @Test
    void 已核销的不能退回_不能重新提交_不能取消() {
        TransferClaim verified = verified("ORD-1", "5000.00");

        assertFailsWith(PortErrorCode.TRANSFER_ALREADY_VERIFIED, () -> port().returnForSupplement(
                new ReturnTransferCommand(nextKey(), verified.claimId(), FINANCE_USER, "凭证不清楚")));
        assertFailsWith(PortErrorCode.TRANSFER_ALREADY_VERIFIED, () -> port().resubmit(
                new ResubmitTransferCommand(nextKey(), verified.claimId(), PAYER, "voucher/1001/new.pdf")));
        assertFailsWith(PortErrorCode.TRANSFER_ALREADY_VERIFIED, () -> port().cancel(verified.claimId()));
        assertThat(port().queryClaim(verified.claimId()).status()).isEqualTo(TransferClaimStatus.VERIFIED);
    }

    @Test
    void 订单已核销后再登记对公转账被拒绝() {
        verified("ORD-1", "5000.00");

        assertFailsWith(PortErrorCode.TRANSFER_ALREADY_VERIFIED,
                () -> port().submitClaim(submit(nextKey(), "ORD-1", "5000.00")));
    }

    @Test
    void 没有到账流水时不能核销() {
        TransferClaim claim = submitted("ORD-1", "5000.00");

        assertFailsWith(PortErrorCode.TRANSFER_RECEIPT_NOT_FOUND,
                () -> port().confirm(new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER)));
        assertThat(port().queryClaim(claim.claimId()).status()).isEqualTo(TransferClaimStatus.PENDING);
    }

    @Test
    void 到账金额与应收不一致时不能核销() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        bankReceives(PAYER, new BigDecimal("4900.00"));

        TransferClaim queried = port().queryClaim(claim.claimId());
        assertThat(queried.match()).isEqualTo(ReceiptMatch.AMOUNT_MISMATCH);
        assertThat(queried.receipt().receivedAmount()).isEqualByComparingTo("4900.00");
        assertFailsWith(PortErrorCode.TRANSFER_AMOUNT_MISMATCH,
                () -> port().confirm(new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER)));
        assertThat(port().queryClaim(claim.claimId()).status()).isEqualTo(TransferClaimStatus.PENDING);
    }

    @Test
    void 付款户名与登记的不一致时不能核销() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        bankReceives("另一家公司", new BigDecimal("5000.00"));

        assertThat(port().queryClaim(claim.claimId()).match()).isEqualTo(ReceiptMatch.PAYER_MISMATCH);
        assertFailsWith(PortErrorCode.TRANSFER_PAYER_MISMATCH,
                () -> port().confirm(new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER)));
    }

    @Test
    void 核销失败后用同一个幂等键在到账后重试可以成功() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        ConfirmTransferCommand confirm = new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER);
        assertFailsWith(PortErrorCode.TRANSFER_RECEIPT_NOT_FOUND, () -> port().confirm(confirm));

        bankReceives(PAYER, new BigDecimal("5000.00"));

        assertThat(port().confirm(confirm).status()).isEqualTo(TransferClaimStatus.VERIFIED);
    }

    @Test
    void 一笔到账流水只能核销一笔对公转账() {
        TransferClaim first = submitted("ORD-1", "5000.00");
        TransferClaim second = submitted("ORD-2", "5000.00");
        bankReceives(PAYER, new BigDecimal("5000.00"));

        port().confirm(new ConfirmTransferCommand(nextKey(), first.claimId(), FINANCE_USER));

        assertThat(port().queryClaim(second.claimId()).match()).isEqualTo(ReceiptMatch.RECEIPT_NOT_FOUND);
        assertFailsWith(PortErrorCode.TRANSFER_RECEIPT_NOT_FOUND,
                () -> port().confirm(new ConfirmTransferCommand(nextKey(), second.claimId(), FINANCE_USER)));
    }

    @Test
    void 财务退回补充_记录退回原因_重复退回结果相同() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        ReturnTransferCommand back = new ReturnTransferCommand(nextKey(), claim.claimId(), FINANCE_USER, "差额未补足");

        TransferClaim returned = port().returnForSupplement(back);
        TransferClaim again = port().returnForSupplement(back);

        assertThat(returned.status()).isEqualTo(TransferClaimStatus.RETURNED);
        assertThat(returned.returnReason()).isEqualTo("差额未补足");
        assertThat(again.status()).isEqualTo(TransferClaimStatus.RETURNED);
        assertThat(again.claimId()).isEqualTo(returned.claimId());
    }

    @Test
    void 已退回补充的不能核销_不能再退回() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        bankReceives(PAYER, new BigDecimal("5000.00"));
        port().returnForSupplement(new ReturnTransferCommand(nextKey(), claim.claimId(), FINANCE_USER, "凭证不清楚"));

        assertFailsWith(PortErrorCode.TRANSFER_STATE_NOT_ALLOWED,
                () -> port().confirm(new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER)));
        assertFailsWith(PortErrorCode.TRANSFER_STATE_NOT_ALLOWED, () -> port().returnForSupplement(
                new ReturnTransferCommand(nextKey(), claim.claimId(), FINANCE_USER, "再退一次")));
    }

    @Test
    void 补充后重新提交回到待核销_之后可以核销() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        bankReceives("华东某钢厂有限公司上海分公司", new BigDecimal("5000.00"));
        port().returnForSupplement(new ReturnTransferCommand(nextKey(), claim.claimId(), FINANCE_USER, "户名不一致"));
        ResubmitTransferCommand resubmit = new ResubmitTransferCommand(nextKey(), claim.claimId(),
                "华东某钢厂有限公司上海分公司", "voucher/1001/ORD-1-v2.pdf");

        TransferClaim pending = port().resubmit(resubmit);
        TransferClaim again = port().resubmit(resubmit);

        assertThat(pending.status()).isEqualTo(TransferClaimStatus.PENDING);
        assertThat(pending.returnReason()).isNull();
        assertThat(pending.voucherObjectKey()).isEqualTo("voucher/1001/ORD-1-v2.pdf");
        assertThat(pending.match()).isEqualTo(ReceiptMatch.MATCHED);
        assertThat(again.claimId()).isEqualTo(pending.claimId());
        assertThat(port().confirm(new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER)).status())
                .isEqualTo(TransferClaimStatus.VERIFIED);
    }

    @Test
    void 待核销的不能重新提交() {
        TransferClaim claim = submitted("ORD-1", "5000.00");

        assertFailsWith(PortErrorCode.TRANSFER_STATE_NOT_ALLOWED, () -> port().resubmit(
                new ResubmitTransferCommand(nextKey(), claim.claimId(), PAYER, "voucher/1001/new.pdf")));
    }

    @Test
    void 取消待核销的对公转账_重复取消结果相同_之后可以重新登记() {
        TransferClaim claim = submitted("ORD-1", "5000.00");

        TransferClaim cancelled = port().cancel(claim.claimId());
        TransferClaim again = port().cancel(claim.claimId());

        assertThat(cancelled.status()).isEqualTo(TransferClaimStatus.CANCELLED);
        assertThat(again.status()).isEqualTo(TransferClaimStatus.CANCELLED);
        assertThat(port().findCurrentClaimOfOrder("ORD-1")).isEmpty();
        TransferClaim renewed = submitted("ORD-1", "5000.00");
        assertThat(renewed.claimId()).isNotEqualTo(claim.claimId());
        assertThat(renewed.status()).isEqualTo(TransferClaimStatus.PENDING);
    }

    @Test
    void 已取消的不能核销_不能退回_不能重新提交() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        bankReceives(PAYER, new BigDecimal("5000.00"));
        port().cancel(claim.claimId());

        assertFailsWith(PortErrorCode.TRANSFER_STATE_NOT_ALLOWED,
                () -> port().confirm(new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER)));
        assertFailsWith(PortErrorCode.TRANSFER_STATE_NOT_ALLOWED, () -> port().returnForSupplement(
                new ReturnTransferCommand(nextKey(), claim.claimId(), FINANCE_USER, "凭证不清楚")));
        assertFailsWith(PortErrorCode.TRANSFER_STATE_NOT_ALLOWED, () -> port().resubmit(
                new ResubmitTransferCommand(nextKey(), claim.claimId(), PAYER, "voucher/1001/new.pdf")));
    }

    @Test
    void 已退回补充的可以取消() {
        TransferClaim claim = submitted("ORD-1", "5000.00");
        port().returnForSupplement(new ReturnTransferCommand(nextKey(), claim.claimId(), FINANCE_USER, "凭证不清楚"));

        assertThat(port().cancel(claim.claimId()).status()).isEqualTo(TransferClaimStatus.CANCELLED);
    }

    @Test
    void 按订单查到当前处理中或已核销的对公转账() {
        assertThat(port().findCurrentClaimOfOrder("ORD-1")).isEmpty();

        TransferClaim claim = submitted("ORD-1", "5000.00");
        assertThat(port().findCurrentClaimOfOrder("ORD-1")).map(TransferClaim::claimId).contains(claim.claimId());

        bankReceives(PAYER, new BigDecimal("5000.00"));
        port().confirm(new ConfirmTransferCommand(nextKey(), claim.claimId(), FINANCE_USER));
        assertThat(port().findCurrentClaimOfOrder("ORD-1")).map(TransferClaim::status)
                .contains(TransferClaimStatus.VERIFIED);
    }

    @Test
    void 查不存在的对公转账报不存在() {
        assertFailsWith(PortErrorCode.TRANSFER_CLAIM_NOT_FOUND, () -> port().queryClaim("no-such-claim"));
        assertFailsWith(PortErrorCode.TRANSFER_CLAIM_NOT_FOUND, () -> port().cancel("no-such-claim"));
        assertFailsWith(PortErrorCode.TRANSFER_CLAIM_NOT_FOUND,
                () -> port().confirm(new ConfirmTransferCommand(nextKey(), "no-such-claim", FINANCE_USER)));
    }

    @Test
    void 不合格的请求被拒绝() {
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> submit(nextKey(), "ORD-1", "0.00"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> submit(nextKey(), "ORD-1", "5000.001"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> submit(null, "ORD-1", "5000.00"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new SubmitTransferClaimCommand(nextKey(),
                "ORD-1", 1001L, PAYER, new BigDecimal("5000.00"), "../etc/passwd"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING,
                () -> new ReturnTransferCommand(nextKey(), "claim", FINANCE_USER, " "));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().submitClaim(null));
    }

    @Test
    void 记录和到账流水的文字描述里不带户名和金额() {
        TransferClaim claim = submitted("ORD-1", "54321.00");
        bankReceives(PAYER, new BigDecimal("54321.00"));
        TransferClaim queried = port().queryClaim(claim.claimId());

        assertThat(queried.toString()).doesNotContain(PAYER).doesNotContain("54321");
        assertThat(queried.receipt().toString()).doesNotContain(PAYER).doesNotContain("54321");
        assertThat(submit(nextKey(), "ORD-2", "54321.00").toString()).doesNotContain(PAYER).doesNotContain("54321");
        assertThat(new ReturnTransferCommand(nextKey(), claim.claimId(), FINANCE_USER, "差额 100 元未补足").toString())
                .doesNotContain("差额");
        assertThat(new ResubmitTransferCommand(nextKey(), claim.claimId(), PAYER, "voucher/1001/v2.pdf").toString())
                .doesNotContain(PAYER);
    }
}
