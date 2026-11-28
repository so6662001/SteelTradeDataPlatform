package com.sdp.ports.invoice.stub;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.invoice.Invoice;
import com.sdp.ports.invoice.InvoiceDocument;
import com.sdp.ports.invoice.InvoiceFileFormat;
import com.sdp.ports.invoice.InvoicePort;
import com.sdp.ports.invoice.InvoiceRejectReason;
import com.sdp.ports.invoice.InvoiceStatus;
import com.sdp.ports.invoice.IssueInvoiceCommand;
import com.sdp.ports.invoice.VoidInvoiceCommand;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.PortArgs;
import com.sdp.ports.support.StubCallbackCodec;
import com.sdp.ports.support.StubFaults;
import com.sdp.ports.support.StubIdempotency;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 发票端口的本地替身。状态放在内存里，不连税控和开票系统，不会真的开票，也不会往收票邮箱发任何东西。
 *
 * <p>开具的结果按开票金额的尾数定：分位 06 的开票被拒（纳税人识别号有误），07 的停在开具中
 * （用 {@link #simulateIssued}、{@link #simulateRejected} 给结果，它们返回一条回调通知），其余的立即开具成功。
 * 下载到的发票文件是一小段写明“替身发票”的文本，不是真的 PDF 或 OFD。
 */
public class StubInvoicePort implements InvoicePort, LocalStub {

    private static final Logger log = LoggerFactory.getLogger(StubInvoicePort.class);

    private static final class Entry {
        String invoiceId;
        IssueInvoiceCommand command;
        InvoiceStatus status;
        String invoiceNo;
        Instant issuedAt;
        InvoiceRejectReason rejectReason;
        Instant voidedAt;
    }

    private final Clock clock;
    private final StubFaults faults = new StubFaults();
    private final StubCallbackCodec codec = new StubCallbackCodec("invoice");
    private final StubIdempotency issueKeys = new StubIdempotency();
    private final StubIdempotency voidKeys = new StubIdempotency();
    private final Map<String, Entry> invoices = new LinkedHashMap<>();
    private long sequence;

    public StubInvoicePort(Clock clock) {
        this.clock = clock;
    }

    @Override
    public synchronized Invoice issue(IssueInvoiceCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String invoiceId = issueKeys.execute(command.idempotencyKey(), command, () -> {
            for (Entry existing : invoices.values()) {
                if (existing.command.requestNo().equals(command.requestNo())
                        && (existing.status == InvoiceStatus.ISSUING || existing.status == InvoiceStatus.ISSUED)) {
                    throw new BizException(PortErrorCode.INVOICE_ALREADY_ISSUED);
                }
            }
            Entry entry = new Entry();
            entry.invoiceId = "STUBINV-" + (++sequence);
            entry.command = command;
            int cents = command.amount().remainder(BigDecimal.ONE).movePointRight(PortArgs.AMOUNT_SCALE)
                    .intValueExact();
            if (cents == 6) {
                entry.status = InvoiceStatus.REJECTED;
                entry.rejectReason = InvoiceRejectReason.TAXPAYER_ID_INVALID;
            } else if (cents == 7) {
                entry.status = InvoiceStatus.ISSUING;
            } else {
                markIssued(entry);
            }
            invoices.put(entry.invoiceId, entry);
            log.info("替身发票：开票申请 {} 的发票 {}，结果 {}", command.requestNo(), entry.invoiceId, entry.status);
            return entry.invoiceId;
        });
        return snapshot(invoices.get(invoiceId));
    }

    @Override
    public synchronized Invoice query(String invoiceId) {
        faults.check();
        return snapshot(requireInvoice(invoiceId));
    }

    @Override
    public synchronized Invoice voidInvoice(VoidInvoiceCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String invoiceId = voidKeys.execute(command.idempotencyKey(), command, () -> {
            Entry entry = requireInvoice(command.invoiceId());
            if (entry.status != InvoiceStatus.ISSUED) {
                throw new BizException(PortErrorCode.INVOICE_STATE_NOT_ALLOWED);
            }
            entry.status = InvoiceStatus.VOIDED;
            entry.voidedAt = clock.instant();
            log.info("替身发票：发票 {} 已作废", entry.invoiceId);
            return entry.invoiceId;
        });
        return snapshot(invoices.get(invoiceId));
    }

    @Override
    public synchronized InvoiceDocument download(String invoiceId, InvoiceFileFormat format) {
        faults.check();
        PortArgs.requireNonNull(format, "format");
        Entry entry = requireInvoice(invoiceId);
        if (entry.status != InvoiceStatus.ISSUED) {
            throw new BizException(PortErrorCode.INVOICE_NOT_ISSUED);
        }
        String text = "替身发票，不是真的发票文件。发票号码 " + entry.invoiceNo;
        String extension = format == InvoiceFileFormat.PDF ? "pdf" : "ofd";
        String contentType = format == InvoiceFileFormat.PDF ? "application/pdf" : "application/ofd";
        return new InvoiceDocument(entry.invoiceNo + "." + extension, contentType,
                text.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public synchronized Invoice handleInvoiceNotification(InboundNotification notification) {
        faults.check();
        Map<String, String> fields = codec.decode(notification);
        return snapshot(requireInvoice(fields.get("invoiceId")));
    }

    @Override
    public StubFaults faults() {
        return faults;
    }

    // ---------- 以下是替身专有的方法：扮演开票系统 ----------

    /** 让停在开具中的发票开具成功。返回货袋子会推来的回调通知。 */
    public synchronized InboundNotification simulateIssued(String invoiceId) {
        Entry entry = requireIssuing(invoiceId);
        markIssued(entry);
        return notificationOf(entry);
    }

    /** 让停在开具中的发票被拒。返回货袋子会推来的回调通知。 */
    public synchronized InboundNotification simulateRejected(String invoiceId, InvoiceRejectReason reason) {
        Entry entry = requireIssuing(invoiceId);
        entry.status = InvoiceStatus.REJECTED;
        entry.rejectReason = reason == null ? InvoiceRejectReason.OTHER : reason;
        return notificationOf(entry);
    }

    public synchronized void clear() {
        invoices.clear();
        issueKeys.clear();
        voidKeys.clear();
        faults.clear();
    }

    private void markIssued(Entry entry) {
        entry.status = InvoiceStatus.ISSUED;
        entry.invoiceNo = String.format("STUB%016d", ++sequence);
        entry.issuedAt = clock.instant();
    }

    private Entry requireIssuing(String invoiceId) {
        Entry entry = requireInvoice(invoiceId);
        if (entry.status != InvoiceStatus.ISSUING) {
            throw new BizException(PortErrorCode.INVOICE_STATE_NOT_ALLOWED);
        }
        return entry;
    }

    private InboundNotification notificationOf(Entry entry) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("invoiceId", entry.invoiceId);
        fields.put("status", entry.status.name());
        return codec.encode(fields);
    }

    private Entry requireInvoice(String invoiceId) {
        Entry entry = invoices.get(PortArgs.requireText(invoiceId, "invoiceId"));
        if (entry == null) {
            throw new BizException(PortErrorCode.INVOICE_NOT_FOUND);
        }
        return entry;
    }

    private Invoice snapshot(Entry entry) {
        IssueInvoiceCommand command = entry.command;
        return new Invoice(entry.invoiceId, command.requestNo(), command.orderNo(), command.type(), command.amount(),
                entry.status, entry.invoiceNo, entry.issuedAt, entry.rejectReason, entry.voidedAt);
    }
}
