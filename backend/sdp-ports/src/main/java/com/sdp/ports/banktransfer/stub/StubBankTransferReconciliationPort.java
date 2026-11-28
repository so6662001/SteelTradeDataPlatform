package com.sdp.ports.banktransfer.stub;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.banktransfer.BankReceipt;
import com.sdp.ports.banktransfer.BankTransferReconciliationPort;
import com.sdp.ports.banktransfer.ConfirmTransferCommand;
import com.sdp.ports.banktransfer.ReceiptMatch;
import com.sdp.ports.banktransfer.ResubmitTransferCommand;
import com.sdp.ports.banktransfer.ReturnTransferCommand;
import com.sdp.ports.banktransfer.SubmitTransferClaimCommand;
import com.sdp.ports.banktransfer.TransferClaim;
import com.sdp.ports.banktransfer.TransferClaimStatus;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.PortArgs;
import com.sdp.ports.support.StubFaults;
import com.sdp.ports.support.StubIdempotency;
import java.math.BigDecimal;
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
 * 对公核销端口的本地替身。状态放在内存里，不连银行，没有真的到账流水。
 *
 * <p>替身里有一份模拟的银行到账流水。匹配规则与原型一致：按“金额 + 付款户名”找还没被核销占用的流水，
 * 都一致是已匹配；户名一致、金额不同是金额不一致；金额一致、户名不同是付款户名不一致；都找不到是未匹配到到账流水。
 *
 * <p>到账流水的来源：
 * <ul>
 *   <li>测试代码调 {@link #arrive} 放进一笔到账流水。</li>
 *   <li>开了自动到账（{@code sdp.ports.bank-transfer.stub.auto-receipt}，默认开）时，登记对公转账的同时按应收金额的
 *       尾数自动生成：分位 03 到账少 1 元（金额不一致），04 不到账（未匹配到到账流水），05 付款户名不同，
 *       其余的到账金额和户名都一致。</li>
 * </ul>
 */
public class StubBankTransferReconciliationPort implements BankTransferReconciliationPort, LocalStub {

    private static final Logger log = LoggerFactory.getLogger(StubBankTransferReconciliationPort.class);

    private static final class Claim {
        String claimId;
        String orderNo;
        long payerEnterpriseId;
        String payerAccountName;
        BigDecimal expectedAmount;
        String voucherObjectKey;
        TransferClaimStatus status = TransferClaimStatus.PENDING;
        String returnReason;
        Instant submittedAt;
        Instant verifiedAt;
        Long verifiedByUserId;
        BankReceipt verifiedReceipt;
    }

    private static final class Receipt {
        BankReceipt receipt;
        String usedByClaimId;
    }

    private record Matching(ReceiptMatch match, Receipt receipt) {
    }

    private final Clock clock;
    private final boolean autoReceipt;
    private final StubFaults faults = new StubFaults();
    private final StubIdempotency submitKeys = new StubIdempotency();
    private final StubIdempotency confirmKeys = new StubIdempotency();
    private final StubIdempotency returnKeys = new StubIdempotency();
    private final StubIdempotency resubmitKeys = new StubIdempotency();
    private final Map<String, Claim> claims = new LinkedHashMap<>();
    private final List<Receipt> receipts = new ArrayList<>();
    private long sequence;

    public StubBankTransferReconciliationPort(Clock clock) {
        this(clock, true);
    }

    /** @param autoReceipt 登记对公转账时是否按金额尾数规则自动生成到账流水 */
    public StubBankTransferReconciliationPort(Clock clock, boolean autoReceipt) {
        this.clock = clock;
        this.autoReceipt = autoReceipt;
    }

    @Override
    public PortAvailability availability() {
        return PortAvailability.PROVIDED;
    }

    @Override
    public synchronized TransferClaim submitClaim(SubmitTransferClaimCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String claimId = submitKeys.execute(command.idempotencyKey(), command, () -> {
            for (Claim existing : claims.values()) {
                if (!existing.orderNo.equals(command.orderNo())) {
                    continue;
                }
                if (existing.status == TransferClaimStatus.VERIFIED) {
                    throw new BizException(PortErrorCode.TRANSFER_ALREADY_VERIFIED);
                }
                if (existing.status != TransferClaimStatus.CANCELLED) {
                    throw new BizException(PortErrorCode.TRANSFER_CLAIM_EXISTS);
                }
            }
            Claim claim = new Claim();
            claim.claimId = "STUBTRF-" + (++sequence);
            claim.orderNo = command.orderNo();
            claim.payerEnterpriseId = command.payerEnterpriseId();
            claim.payerAccountName = command.payerAccountName();
            claim.expectedAmount = command.expectedAmount();
            claim.voucherObjectKey = command.voucherObjectKey();
            claim.submittedAt = clock.instant();
            claims.put(claim.claimId, claim);
            if (autoReceipt) {
                generateReceiptByAmountRule(claim);
            }
            log.info("替身对公核销：登记对公转账 {}，订单 {}", claim.claimId, claim.orderNo);
            return claim.claimId;
        });
        return snapshot(claims.get(claimId));
    }

    @Override
    public synchronized TransferClaim queryClaim(String claimId) {
        faults.check();
        return snapshot(requireClaim(claimId));
    }

    @Override
    public synchronized Optional<TransferClaim> findCurrentClaimOfOrder(String orderNo) {
        faults.check();
        String no = PortArgs.requireText(orderNo, "orderNo");
        return claims.values().stream()
                .filter(claim -> claim.orderNo.equals(no) && claim.status != TransferClaimStatus.CANCELLED)
                .findFirst()
                .map(this::snapshot);
    }

    @Override
    public synchronized TransferClaim confirm(ConfirmTransferCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String claimId = confirmKeys.execute(command.idempotencyKey(), command, () -> {
            Claim claim = requireClaim(command.claimId());
            requireStatus(claim, TransferClaimStatus.PENDING);
            Matching matching = match(claim);
            switch (matching.match()) {
                case RECEIPT_NOT_FOUND -> throw new BizException(PortErrorCode.TRANSFER_RECEIPT_NOT_FOUND);
                case AMOUNT_MISMATCH -> throw new BizException(PortErrorCode.TRANSFER_AMOUNT_MISMATCH);
                case PAYER_MISMATCH -> throw new BizException(PortErrorCode.TRANSFER_PAYER_MISMATCH);
                default -> {
                }
            }
            matching.receipt().usedByClaimId = claim.claimId;
            claim.verifiedReceipt = matching.receipt().receipt;
            claim.status = TransferClaimStatus.VERIFIED;
            claim.verifiedAt = clock.instant();
            claim.verifiedByUserId = command.operatorUserId();
            log.info("替身对公核销：对公转账 {} 已核销", claim.claimId);
            return claim.claimId;
        });
        return snapshot(claims.get(claimId));
    }

    @Override
    public synchronized TransferClaim returnForSupplement(ReturnTransferCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String claimId = returnKeys.execute(command.idempotencyKey(), command, () -> {
            Claim claim = requireClaim(command.claimId());
            requireStatus(claim, TransferClaimStatus.PENDING);
            claim.status = TransferClaimStatus.RETURNED;
            claim.returnReason = command.reason();
            return claim.claimId;
        });
        return snapshot(claims.get(claimId));
    }

    @Override
    public synchronized TransferClaim resubmit(ResubmitTransferCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String claimId = resubmitKeys.execute(command.idempotencyKey(), command, () -> {
            Claim claim = requireClaim(command.claimId());
            requireStatus(claim, TransferClaimStatus.RETURNED);
            claim.status = TransferClaimStatus.PENDING;
            claim.payerAccountName = command.payerAccountName();
            claim.voucherObjectKey = command.voucherObjectKey();
            claim.returnReason = null;
            return claim.claimId;
        });
        return snapshot(claims.get(claimId));
    }

    @Override
    public synchronized TransferClaim cancel(String claimId) {
        faults.check();
        Claim claim = requireClaim(claimId);
        if (claim.status == TransferClaimStatus.VERIFIED) {
            throw new BizException(PortErrorCode.TRANSFER_ALREADY_VERIFIED);
        }
        claim.status = TransferClaimStatus.CANCELLED;
        return snapshot(claim);
    }

    @Override
    public StubFaults faults() {
        return faults;
    }

    // ---------- 以下是替身专有的方法：扮演银行 ----------

    /** 模拟银行到账一笔。之后查询对公转账时会按“金额 + 付款户名”重新匹配。 */
    public synchronized BankReceipt arrive(String payerAccountName, BigDecimal receivedAmount) {
        Receipt receipt = new Receipt();
        receipt.receipt = new BankReceipt("STUBBK-" + (++sequence), clock.instant(),
                PortArgs.requireText(payerAccountName, "payerAccountName"),
                PortArgs.requirePositiveAmount(receivedAmount, "receivedAmount"));
        receipts.add(receipt);
        return receipt.receipt;
    }

    public synchronized void clear() {
        claims.clear();
        receipts.clear();
        submitKeys.clear();
        confirmKeys.clear();
        returnKeys.clear();
        resubmitKeys.clear();
        faults.clear();
    }

    private void generateReceiptByAmountRule(Claim claim) {
        int cents = claim.expectedAmount.remainder(BigDecimal.ONE).movePointRight(PortArgs.AMOUNT_SCALE)
                .intValueExact();
        if (cents == 4) {
            return;
        }
        if (cents == 3) {
            BigDecimal less = claim.expectedAmount.compareTo(BigDecimal.ONE) > 0
                    ? claim.expectedAmount.subtract(BigDecimal.ONE)
                    : claim.expectedAmount.add(BigDecimal.ONE);
            arrive(claim.payerAccountName, less);
        } else if (cents == 5) {
            arrive(claim.payerAccountName + "（代付方）", claim.expectedAmount);
        } else {
            arrive(claim.payerAccountName, claim.expectedAmount);
        }
    }

    private Matching match(Claim claim) {
        Receipt amountDiffers = null;
        Receipt payerDiffers = null;
        for (Receipt receipt : receipts) {
            if (receipt.usedByClaimId != null) {
                continue;
            }
            boolean samePayer = receipt.receipt.payerAccountName().equals(claim.payerAccountName);
            boolean sameAmount = receipt.receipt.receivedAmount().compareTo(claim.expectedAmount) == 0;
            if (samePayer && sameAmount) {
                return new Matching(ReceiptMatch.MATCHED, receipt);
            }
            if (samePayer && amountDiffers == null) {
                amountDiffers = receipt;
            }
            if (sameAmount && payerDiffers == null) {
                payerDiffers = receipt;
            }
        }
        if (amountDiffers != null) {
            return new Matching(ReceiptMatch.AMOUNT_MISMATCH, amountDiffers);
        }
        if (payerDiffers != null) {
            return new Matching(ReceiptMatch.PAYER_MISMATCH, payerDiffers);
        }
        return new Matching(ReceiptMatch.RECEIPT_NOT_FOUND, null);
    }

    /** 已核销的不能再做任何写操作；其他状态不对的报“当前状态不允许”。 */
    private void requireStatus(Claim claim, TransferClaimStatus required) {
        if (claim.status == TransferClaimStatus.VERIFIED) {
            throw new BizException(PortErrorCode.TRANSFER_ALREADY_VERIFIED);
        }
        if (claim.status != required) {
            throw new BizException(PortErrorCode.TRANSFER_STATE_NOT_ALLOWED);
        }
    }

    private Claim requireClaim(String claimId) {
        Claim claim = claims.get(PortArgs.requireText(claimId, "claimId"));
        if (claim == null) {
            throw new BizException(PortErrorCode.TRANSFER_CLAIM_NOT_FOUND);
        }
        return claim;
    }

    private TransferClaim snapshot(Claim claim) {
        ReceiptMatch match;
        BankReceipt receipt;
        if (claim.status == TransferClaimStatus.VERIFIED) {
            match = ReceiptMatch.MATCHED;
            receipt = claim.verifiedReceipt;
        } else if (claim.status == TransferClaimStatus.CANCELLED) {
            match = null;
            receipt = null;
        } else {
            Matching matching = match(claim);
            match = matching.match();
            receipt = matching.receipt() == null ? null : matching.receipt().receipt;
        }
        return new TransferClaim(claim.claimId, claim.orderNo, claim.payerEnterpriseId, claim.payerAccountName,
                claim.expectedAmount, claim.voucherObjectKey, claim.status, match, receipt, claim.returnReason,
                claim.submittedAt, claim.verifiedAt, claim.verifiedByUserId);
    }
}
