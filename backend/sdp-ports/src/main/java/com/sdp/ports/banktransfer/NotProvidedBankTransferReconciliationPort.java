package com.sdp.ports.banktransfer;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import java.util.Optional;

/**
 * 货袋子没有对公转账核销能力时用的实现（配置 {@code sdp.ports.bank-transfer.provider=none}）。
 *
 * <p>这不是替身，可以用在生产环境：它只表达“这项能力没有”，让业务代码走本板块自建核销页的兜底流程
 * （PRD 09 第 3 节）。除 {@link #availability()} 以外的方法都报 {@link PortErrorCode#CAPABILITY_NOT_PROVIDED}。
 */
public class NotProvidedBankTransferReconciliationPort implements BankTransferReconciliationPort {

    @Override
    public PortAvailability availability() {
        return PortAvailability.NOT_PROVIDED;
    }

    @Override
    public TransferClaim submitClaim(SubmitTransferClaimCommand command) {
        throw notProvided();
    }

    @Override
    public TransferClaim queryClaim(String claimId) {
        throw notProvided();
    }

    @Override
    public Optional<TransferClaim> findCurrentClaimOfOrder(String orderNo) {
        throw notProvided();
    }

    @Override
    public TransferClaim confirm(ConfirmTransferCommand command) {
        throw notProvided();
    }

    @Override
    public TransferClaim returnForSupplement(ReturnTransferCommand command) {
        throw notProvided();
    }

    @Override
    public TransferClaim resubmit(ResubmitTransferCommand command) {
        throw notProvided();
    }

    @Override
    public TransferClaim cancel(String claimId) {
        throw notProvided();
    }

    private static BizException notProvided() {
        return new BizException(PortErrorCode.CAPABILITY_NOT_PROVIDED);
    }
}
