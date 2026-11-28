package com.sdp.ports.banktransfer;

/**
 * 对公转账记录的状态。允许的转换见 {@link BankTransferReconciliationPort}。
 */
public enum TransferClaimStatus {

    /** 待核销 */
    PENDING,
    /** 已退回补充 */
    RETURNED,
    /** 已核销 */
    VERIFIED,
    /** 已取消 */
    CANCELLED
}
