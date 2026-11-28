package com.sdp.ports.invoice;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 一张发票的当前情况。
 *
 * @param invoiceId    端口返回的发票标识
 * @param requestNo    开票申请编号
 * @param orderNo      订单号
 * @param type         发票类型
 * @param amount       开票金额
 * @param status       状态
 * @param invoiceNo    发票号码；没有开具成功为 null
 * @param issuedAt     开具时间；没有开具成功为 null
 * @param rejectReason 被拒的原因；不是被拒状态为 null
 * @param voidedAt     作废时间；没有作废为 null
 */
public record Invoice(String invoiceId, String requestNo, String orderNo, InvoiceType type, BigDecimal amount,
                      InvoiceStatus status, String invoiceNo, Instant issuedAt, InvoiceRejectReason rejectReason,
                      Instant voidedAt) {

    public boolean isIssued() {
        return status == InvoiceStatus.ISSUED;
    }

    /** 金额不进日志。 */
    @Override
    public String toString() {
        return "Invoice[invoiceId=" + invoiceId + ", requestNo=" + requestNo + ", status=" + status + "]";
    }
}
