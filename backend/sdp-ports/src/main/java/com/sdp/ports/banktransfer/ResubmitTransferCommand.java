package com.sdp.ports.banktransfer;

import com.sdp.ports.support.PortArgs;

/**
 * 把已退回补充的对公转账重新提交。
 *
 * @param idempotencyKey   幂等键
 * @param claimId          对公转账记录
 * @param payerAccountName 付款户名；没有更正就传原来的
 * @param voucherObjectKey 转账凭证的键；没有换凭证就传原来的
 */
public record ResubmitTransferCommand(String idempotencyKey, String claimId, String payerAccountName,
                                      String voucherObjectKey) {

    public ResubmitTransferCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        claimId = PortArgs.requireText(claimId, "claimId");
        payerAccountName = PortArgs.requireText(payerAccountName, "payerAccountName");
        voucherObjectKey = PortArgs.requireObjectKey(voucherObjectKey, "voucherObjectKey");
    }

    /** 户名不进日志。 */
    @Override
    public String toString() {
        return "ResubmitTransferCommand[claimId=" + claimId + "]";
    }
}
