package com.sdp.ports.banktransfer;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 一笔对公转账记录的当前情况。
 *
 * @param claimId           端口返回的记录标识
 * @param orderNo           订单号
 * @param payerEnterpriseId 付款企业
 * @param payerAccountName  付款户名（凭证上的）
 * @param expectedAmount    应收金额
 * @param voucherObjectKey  转账凭证在对象存储里的键
 * @param status            状态
 * @param match             到账流水的匹配结果。已核销的固定为已匹配；已取消的为 null
 * @param receipt           匹配到（或金额、户名对不上）的那笔到账流水；没有时为 null
 * @param returnReason      退回补充的原因；没有退回过为 null
 * @param submittedAt       登记时间
 * @param verifiedAt        核销时间；没有核销为 null
 * @param verifiedByUserId  核销人；没有核销为 null
 */
public record TransferClaim(String claimId, String orderNo, long payerEnterpriseId, String payerAccountName,
                            BigDecimal expectedAmount, String voucherObjectKey, TransferClaimStatus status,
                            ReceiptMatch match, BankReceipt receipt, String returnReason, Instant submittedAt,
                            Instant verifiedAt, Long verifiedByUserId) {

    public boolean isVerified() {
        return status == TransferClaimStatus.VERIFIED;
    }

    /** 户名和金额不进日志。 */
    @Override
    public String toString() {
        return "TransferClaim[claimId=" + claimId + ", orderNo=" + orderNo + ", status=" + status
                + ", match=" + match + "]";
    }
}
