package com.sdp.ports.invoice;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static com.sdp.ports.support.PortAssertions.forgedNotification;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * 发票端口的契约测试。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口，并扮演开票系统：给出“会立即开具”“会被拒”“会停在开具中”的开票请求，
 * 以及让停在开具中的发票开具成功或被拒。
 */
public abstract class InvoicePortContract {

    protected abstract InvoicePort port();

    /** 一条会立即开具成功的开票请求。 */
    protected abstract IssueInvoiceCommand requestToBeIssued(String idempotencyKey, String requestNo);

    /** 一条会被开票系统拒绝的开票请求。 */
    protected abstract IssueInvoiceCommand requestToBeRejected(String idempotencyKey, String requestNo);

    /** 一条受理后停在开具中的开票请求。 */
    protected abstract IssueInvoiceCommand requestLeftIssuing(String idempotencyKey, String requestNo);

    /** 开票系统把停在开具中的发票开出来了。返回货袋子推来的回调。 */
    protected abstract InboundNotification invoicingSystemIssues(String invoiceId);

    /** 开票系统拒绝了停在开具中的发票。返回货袋子推来的回调。 */
    protected abstract InboundNotification invoicingSystemRejects(String invoiceId);

    private int sequence;

    protected String nextKey() {
        return "inv-key-" + (++sequence);
    }

    protected static IssueInvoiceCommand request(String key, String requestNo, String amount) {
        return new IssueInvoiceCommand(key, requestNo, "ORD-1", 1001L, InvoiceType.VAT_SPECIAL, "华东某钢厂有限公司",
                "91310000MA1K4XXX0A", new BigDecimal(amount), "finance@example.com");
    }

    @Test
    void 开具成功得到已开具的发票和发票号码() {
        Invoice invoice = port().issue(requestToBeIssued(nextKey(), "REQ-1"));

        assertThat(invoice.invoiceId()).isNotBlank();
        assertThat(invoice.status()).isEqualTo(InvoiceStatus.ISSUED);
        assertThat(invoice.isIssued()).isTrue();
        assertThat(invoice.invoiceNo()).isNotBlank();
        assertThat(invoice.issuedAt()).isNotNull();
        assertThat(invoice.requestNo()).isEqualTo("REQ-1");
        assertThat(invoice.type()).isEqualTo(InvoiceType.VAT_SPECIAL);
        assertThat(invoice.rejectReason()).isNull();
        assertThat(invoice.voidedAt()).isNull();
        assertThat(port().query(invoice.invoiceId())).isEqualTo(invoice);
    }

    @Test
    void 同一个幂等键重复开具返回同一张发票() {
        String key = nextKey();
        Invoice first = port().issue(requestToBeIssued(key, "REQ-1"));
        Invoice second = port().issue(requestToBeIssued(key, "REQ-1"));

        assertThat(second.invoiceId()).isEqualTo(first.invoiceId());
        assertThat(second.invoiceNo()).isEqualTo(first.invoiceNo());
    }

    @Test
    void 同一个幂等键内容不同报幂等键冲突() {
        String key = nextKey();
        port().issue(requestToBeIssued(key, "REQ-1"));

        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT,
                () -> port().issue(requestToBeIssued(key, "REQ-2")));
    }

    @Test
    void 同一笔开票申请已开具后换幂等键再开被拒绝() {
        port().issue(requestToBeIssued(nextKey(), "REQ-1"));

        assertFailsWith(PortErrorCode.INVOICE_ALREADY_ISSUED,
                () -> port().issue(requestToBeIssued(nextKey(), "REQ-1")));
    }

    @Test
    void 同一笔开票申请还在开具中时换幂等键再开被拒绝() {
        port().issue(requestLeftIssuing(nextKey(), "REQ-1"));

        assertFailsWith(PortErrorCode.INVOICE_ALREADY_ISSUED,
                () -> port().issue(requestToBeIssued(nextKey(), "REQ-1")));
    }

    @Test
    void 开票被拒时状态是开票被拒并带原因_更正后可以重开() {
        Invoice rejected = port().issue(requestToBeRejected(nextKey(), "REQ-1"));

        assertThat(rejected.status()).isEqualTo(InvoiceStatus.REJECTED);
        assertThat(rejected.rejectReason()).isNotNull();
        assertThat(rejected.invoiceNo()).isNull();
        assertThat(rejected.issuedAt()).isNull();

        Invoice reissued = port().issue(requestToBeIssued(nextKey(), "REQ-1"));
        assertThat(reissued.invoiceId()).isNotEqualTo(rejected.invoiceId());
        assertThat(reissued.status()).isEqualTo(InvoiceStatus.ISSUED);
        assertThat(port().query(rejected.invoiceId()).status()).isEqualTo(InvoiceStatus.REJECTED);
    }

    @Test
    void 停在开具中的发票随后开具成功_回调和查询都得到已开具() {
        Invoice issuing = port().issue(requestLeftIssuing(nextKey(), "REQ-1"));
        assertThat(issuing.status()).isEqualTo(InvoiceStatus.ISSUING);
        assertThat(issuing.invoiceNo()).isNull();

        InboundNotification notification = invoicingSystemIssues(issuing.invoiceId());
        Invoice fromCallback = port().handleInvoiceNotification(notification);

        assertThat(fromCallback.invoiceId()).isEqualTo(issuing.invoiceId());
        assertThat(fromCallback.status()).isEqualTo(InvoiceStatus.ISSUED);
        assertThat(fromCallback.invoiceNo()).isNotBlank();
        assertThat(port().query(issuing.invoiceId())).isEqualTo(fromCallback);
    }

    @Test
    void 停在开具中的发票随后被拒() {
        Invoice issuing = port().issue(requestLeftIssuing(nextKey(), "REQ-1"));

        Invoice rejected = port().handleInvoiceNotification(invoicingSystemRejects(issuing.invoiceId()));

        assertThat(rejected.status()).isEqualTo(InvoiceStatus.REJECTED);
        assertThat(rejected.rejectReason()).isNotNull();
    }

    @Test
    void 同一条开票回调重复送达结果相同() {
        Invoice issuing = port().issue(requestLeftIssuing(nextKey(), "REQ-1"));
        InboundNotification notification = invoicingSystemIssues(issuing.invoiceId());

        Invoice first = port().handleInvoiceNotification(notification);
        Invoice second = port().handleInvoiceNotification(notification);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 来源不明的回调报回调验证失败() {
        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> port().handleInvoiceNotification(forgedNotification()));
    }

    @Test
    void 已开具的发票可以作废_作废是幂等的() {
        Invoice issued = port().issue(requestToBeIssued(nextKey(), "REQ-1"));
        VoidInvoiceCommand command = new VoidInvoiceCommand(nextKey(), issued.invoiceId(), "抬头有误，作废重开");

        Invoice voided = port().voidInvoice(command);
        Invoice again = port().voidInvoice(command);

        assertThat(voided.status()).isEqualTo(InvoiceStatus.VOIDED);
        assertThat(voided.voidedAt()).isNotNull();
        assertThat(again).isEqualTo(voided);
    }

    @Test
    void 作废之后同一笔开票申请可以重开() {
        Invoice issued = port().issue(requestToBeIssued(nextKey(), "REQ-1"));
        port().voidInvoice(new VoidInvoiceCommand(nextKey(), issued.invoiceId(), "抬头有误，作废重开"));

        Invoice reissued = port().issue(requestToBeIssued(nextKey(), "REQ-1"));

        assertThat(reissued.invoiceId()).isNotEqualTo(issued.invoiceId());
        assertThat(reissued.status()).isEqualTo(InvoiceStatus.ISSUED);
    }

    @Test
    void 已作废的发票不能再作废() {
        Invoice issued = port().issue(requestToBeIssued(nextKey(), "REQ-1"));
        port().voidInvoice(new VoidInvoiceCommand(nextKey(), issued.invoiceId(), "抬头有误"));

        assertFailsWith(PortErrorCode.INVOICE_STATE_NOT_ALLOWED,
                () -> port().voidInvoice(new VoidInvoiceCommand(nextKey(), issued.invoiceId(), "再作废一次")));
    }

    @Test
    void 开具中和被拒的发票不能作废() {
        Invoice issuing = port().issue(requestLeftIssuing(nextKey(), "REQ-1"));
        Invoice rejected = port().issue(requestToBeRejected(nextKey(), "REQ-2"));

        assertFailsWith(PortErrorCode.INVOICE_STATE_NOT_ALLOWED,
                () -> port().voidInvoice(new VoidInvoiceCommand(nextKey(), issuing.invoiceId(), "作废")));
        assertFailsWith(PortErrorCode.INVOICE_STATE_NOT_ALLOWED,
                () -> port().voidInvoice(new VoidInvoiceCommand(nextKey(), rejected.invoiceId(), "作废")));
    }

    @Test
    void 已开具的发票可以下载两种格式() {
        Invoice issued = port().issue(requestToBeIssued(nextKey(), "REQ-1"));

        InvoiceDocument pdf = port().download(issued.invoiceId(), InvoiceFileFormat.PDF);
        InvoiceDocument ofd = port().download(issued.invoiceId(), InvoiceFileFormat.OFD);

        assertThat(pdf.fileName()).endsWith(".pdf");
        assertThat(pdf.contentType()).isNotBlank();
        assertThat(pdf.content()).isNotEmpty();
        assertThat(ofd.fileName()).endsWith(".ofd");
        assertThat(ofd.content()).isNotEmpty();
    }

    @Test
    void 不是已开具状态的发票不能下载() {
        Invoice issuing = port().issue(requestLeftIssuing(nextKey(), "REQ-1"));
        Invoice rejected = port().issue(requestToBeRejected(nextKey(), "REQ-2"));
        Invoice voided = port().issue(requestToBeIssued(nextKey(), "REQ-3"));
        port().voidInvoice(new VoidInvoiceCommand(nextKey(), voided.invoiceId(), "作废"));

        assertFailsWith(PortErrorCode.INVOICE_NOT_ISSUED,
                () -> port().download(issuing.invoiceId(), InvoiceFileFormat.PDF));
        assertFailsWith(PortErrorCode.INVOICE_NOT_ISSUED,
                () -> port().download(rejected.invoiceId(), InvoiceFileFormat.PDF));
        assertFailsWith(PortErrorCode.INVOICE_NOT_ISSUED,
                () -> port().download(voided.invoiceId(), InvoiceFileFormat.PDF));
    }

    @Test
    void 不存在的发票报发票不存在() {
        assertFailsWith(PortErrorCode.INVOICE_NOT_FOUND, () -> port().query("no-such-invoice"));
        assertFailsWith(PortErrorCode.INVOICE_NOT_FOUND,
                () -> port().download("no-such-invoice", InvoiceFileFormat.PDF));
        assertFailsWith(PortErrorCode.INVOICE_NOT_FOUND,
                () -> port().voidInvoice(new VoidInvoiceCommand(nextKey(), "no-such-invoice", "作废")));
    }

    @Test
    void 不合格的请求被拒绝() {
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> request(nextKey(), "REQ-1", "0.00"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> request(nextKey(), "REQ-1", "100.001"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> request(null, "REQ-1", "100.00"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> request(nextKey(), null, "100.00"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new IssueInvoiceCommand(nextKey(), "REQ-1",
                "ORD-1", 1001L, InvoiceType.VAT_NORMAL, "某公司", "91310000MA1K4XXX0A", new BigDecimal("100.00"),
                "not-an-email"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> new IssueInvoiceCommand(nextKey(), "REQ-1",
                "ORD-1", 1001L, null, "某公司", "91310000MA1K4XXX0A", new BigDecimal("100.00"),
                "finance@example.com"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().issue(null));
    }

    @Test
    void 发票和请求的文字描述里不带抬头_税号_金额_邮箱() {
        IssueInvoiceCommand command = requestToBeIssued(nextKey(), "REQ-1");
        Invoice invoice = port().issue(command);

        assertThat(command.toString()).doesNotContain(command.title()).doesNotContain(command.taxpayerId())
                .doesNotContain(command.recipientEmail()).doesNotContain(command.amount().toPlainString());
        assertThat(invoice.toString()).doesNotContain(command.amount().toPlainString());
        assertThat(new VoidInvoiceCommand(nextKey(), invoice.invoiceId(), "抬头写成了某公司").toString())
                .doesNotContain("某公司");
    }
}
