package com.sdp.ports.banktransfer;

import com.sdp.ports.support.PortArgs;

/**
 * 财务把一笔对公转账退回购买主体补充。
 *
 * @param idempotencyKey 幂等键
 * @param claimId        对公转账记录
 * @param operatorUserId 操作人（平台财务），从登录态取
 * @param reason         退回原因
 */
public record ReturnTransferCommand(String idempotencyKey, String claimId, long operatorUserId, String reason) {

    public ReturnTransferCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        claimId = PortArgs.requireText(claimId, "claimId");
        PortArgs.requirePositiveId(operatorUserId, "operatorUserId");
        reason = PortArgs.requireText(reason, "reason");
    }

    /** 退回原因是人写的文字，可能带金额、户名，不进日志。 */
    @Override
    public String toString() {
        return "ReturnTransferCommand[claimId=" + claimId + ", operatorUserId=" + operatorUserId + "]";
    }
}
