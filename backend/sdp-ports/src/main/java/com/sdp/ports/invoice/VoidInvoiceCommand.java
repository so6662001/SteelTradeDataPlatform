package com.sdp.ports.invoice;

import com.sdp.ports.support.PortArgs;

/**
 * 作废一张已开具的发票。
 *
 * @param idempotencyKey 幂等键
 * @param invoiceId      发票标识
 * @param reason         作废原因
 */
public record VoidInvoiceCommand(String idempotencyKey, String invoiceId, String reason) {

    public VoidInvoiceCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        invoiceId = PortArgs.requireText(invoiceId, "invoiceId");
        reason = PortArgs.requireText(reason, "reason");
    }

    /** 作废原因是人写的文字，可能带抬头、金额，不进日志。 */
    @Override
    public String toString() {
        return "VoidInvoiceCommand[invoiceId=" + invoiceId + "]";
    }
}
