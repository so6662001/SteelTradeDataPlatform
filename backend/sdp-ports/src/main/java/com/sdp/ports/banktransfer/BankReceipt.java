package com.sdp.ports.banktransfer;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 一笔银行到账流水（核销弹窗里“匹配到的到账流水”）。
 *
 * @param bankSerialNo     银行流水号
 * @param receivedAt       到账时间
 * @param payerAccountName 付款户名
 * @param receivedAmount   到账金额
 */
public record BankReceipt(String bankSerialNo, Instant receivedAt, String payerAccountName,
                          BigDecimal receivedAmount) {

    /** 户名和金额不进日志。 */
    @Override
    public String toString() {
        return "BankReceipt[bankSerialNo=" + bankSerialNo + ", receivedAt=" + receivedAt + "]";
    }
}
