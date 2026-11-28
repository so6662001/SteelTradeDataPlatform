package com.sdp.ports.banktransfer;

import com.sdp.ports.support.PortArgs;
import java.math.BigDecimal;

/**
 * 登记一笔待核销的对公转账。
 *
 * @param idempotencyKey    幂等键
 * @param orderNo           订单号
 * @param payerEnterpriseId 付款企业，从登录态取
 * @param payerAccountName  付款户名（凭证上的）
 * @param expectedAmount    应收金额，等于订单应付金额
 * @param voucherObjectKey  转账凭证在对象存储里的键（凭证先用对象存储端口保存）
 */
public record SubmitTransferClaimCommand(String idempotencyKey, String orderNo, long payerEnterpriseId,
                                         String payerAccountName, BigDecimal expectedAmount,
                                         String voucherObjectKey) {

    public SubmitTransferClaimCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        orderNo = PortArgs.requireText(orderNo, "orderNo");
        PortArgs.requirePositiveId(payerEnterpriseId, "payerEnterpriseId");
        payerAccountName = PortArgs.requireText(payerAccountName, "payerAccountName");
        expectedAmount = PortArgs.requirePositiveAmount(expectedAmount, "expectedAmount");
        voucherObjectKey = PortArgs.requireObjectKey(voucherObjectKey, "voucherObjectKey");
    }

    /** 户名和金额不进日志。 */
    @Override
    public String toString() {
        return "SubmitTransferClaimCommand[orderNo=" + orderNo + "]";
    }
}
