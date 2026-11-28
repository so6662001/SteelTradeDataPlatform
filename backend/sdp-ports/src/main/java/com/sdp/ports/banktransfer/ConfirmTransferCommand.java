package com.sdp.ports.banktransfer;

import com.sdp.ports.support.PortArgs;

/**
 * 财务确认核销。
 *
 * @param idempotencyKey 幂等键
 * @param claimId        对公转账记录
 * @param operatorUserId 核销人（平台财务），从登录态取
 */
public record ConfirmTransferCommand(String idempotencyKey, String claimId, long operatorUserId) {

    public ConfirmTransferCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        claimId = PortArgs.requireText(claimId, "claimId");
        PortArgs.requirePositiveId(operatorUserId, "operatorUserId");
    }
}
