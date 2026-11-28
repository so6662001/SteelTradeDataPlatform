package com.sdp.ports.invoice;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.invoice.stub.StubInvoicePort;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.MutableClock;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * 本地替身通过发票端口的契约测试；另外测替身自己的规则（金额尾数、故障注入）。
 */
class StubInvoicePortTest extends InvoicePortContract {

    private final MutableClock clock = MutableClock.atFixedStart();
    private final StubInvoicePort stub = new StubInvoicePort(clock);

    @Override
    protected InvoicePort port() {
        return stub;
    }

    @Override
    protected IssueInvoiceCommand requestToBeIssued(String idempotencyKey, String requestNo) {
        return request(idempotencyKey, requestNo, "3000.00");
    }

    @Override
    protected IssueInvoiceCommand requestToBeRejected(String idempotencyKey, String requestNo) {
        return request(idempotencyKey, requestNo, "3000.06");
    }

    @Override
    protected IssueInvoiceCommand requestLeftIssuing(String idempotencyKey, String requestNo) {
        return request(idempotencyKey, requestNo, "3000.07");
    }

    @Override
    protected InboundNotification invoicingSystemIssues(String invoiceId) {
        return stub.simulateIssued(invoiceId);
    }

    @Override
    protected InboundNotification invoicingSystemRejects(String invoiceId) {
        return stub.simulateRejected(invoiceId, InvoiceRejectReason.TITLE_MISMATCH);
    }

    @Test
    void 金额分位是06时开票被拒_原因是税号无效() {
        Invoice rejected = stub.issue(request("k1", "REQ-1", "3000.06"));

        assertThat(rejected.status()).isEqualTo(InvoiceStatus.REJECTED);
        assertThat(rejected.rejectReason()).isEqualTo(InvoiceRejectReason.TAXPAYER_ID_INVALID);
    }

    @Test
    void 金额分位是07时停在开具中_可以指定拒绝原因() {
        Invoice issuing = stub.issue(request("k1", "REQ-1", "3000.07"));
        assertThat(issuing.status()).isEqualTo(InvoiceStatus.ISSUING);

        stub.simulateRejected(issuing.invoiceId(), InvoiceRejectReason.BUYER_INFO_INCOMPLETE);

        assertThat(stub.query(issuing.invoiceId()).rejectReason())
                .isEqualTo(InvoiceRejectReason.BUYER_INFO_INCOMPLETE);
    }

    @Test
    void 只有开具中的发票能被模拟成开具成功或被拒() {
        Invoice issued = stub.issue(request("k1", "REQ-1", "3000.00"));
        Invoice rejected = stub.issue(request("k2", "REQ-2", "3000.06"));

        assertFailsWith(PortErrorCode.INVOICE_STATE_NOT_ALLOWED, () -> stub.simulateIssued(issued.invoiceId()));
        assertFailsWith(PortErrorCode.INVOICE_STATE_NOT_ALLOWED, () -> stub.simulateIssued(rejected.invoiceId()));
        assertFailsWith(PortErrorCode.INVOICE_STATE_NOT_ALLOWED,
                () -> stub.simulateRejected(issued.invoiceId(), InvoiceRejectReason.OTHER));
    }

    @Test
    void 替身的发票文件写明不是真的发票() {
        Invoice issued = stub.issue(request("k1", "REQ-1", "3000.00"));

        String text = new String(stub.download(issued.invoiceId(), InvoiceFileFormat.PDF).content(),
                StandardCharsets.UTF_8);

        assertThat(text).contains("替身发票").contains(issued.invoiceNo());
    }

    @Test
    void 被改过内容的回调验证不过() {
        Invoice issuing = stub.issue(request("k1", "REQ-1", "3000.07"));
        InboundNotification genuine = stub.simulateIssued(issuing.invoiceId());
        InboundNotification tampered = new InboundNotification(genuine.headers(),
                (genuine.bodyAsUtf8() + "&extra=1").getBytes(StandardCharsets.UTF_8));

        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED, () -> stub.handleInvoiceNotification(tampered));
    }

    @Test
    void 故障注入让下一次调用报外部服务不可用_状态不变_可以用同一个幂等键重试() {
        stub.faults().unavailableOnce();
        IssueInvoiceCommand command = request("k1", "REQ-1", "3000.00");

        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, () -> stub.issue(command));
        assertThat(stub.issue(command).status()).isEqualTo(InvoiceStatus.ISSUED);
    }

    @Test
    void 清空后替身回到初始状态() {
        Invoice issued = stub.issue(request("k1", "REQ-1", "3000.00"));

        stub.clear();

        assertFailsWith(PortErrorCode.INVOICE_NOT_FOUND, () -> stub.query(issued.invoiceId()));
    }
}
