package com.sdp.ports.banktransfer;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.LocalStub;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * 货袋子不提供对公转账核销时的实现：只表达“没有这项能力”，业务走本板块自建的核销页。
 */
class NotProvidedBankTransferReconciliationPortTest {

    private final BankTransferReconciliationPort port = new NotProvidedBankTransferReconciliationPort();

    @Test
    void 能力是不提供() {
        assertThat(port.availability()).isEqualTo(PortAvailability.NOT_PROVIDED);
        assertThat(port.availability().isProvided()).isFalse();
    }

    @Test
    void 每个操作都报这项能力货袋子不提供() {
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.submitClaim(new SubmitTransferClaimCommand(
                "k1", "ORD-1", 1001L, "某公司", new BigDecimal("5000.00"), "voucher/1001/ORD-1.pdf")));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.queryClaim("c1"));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.findCurrentClaimOfOrder("ORD-1"));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED,
                () -> port.confirm(new ConfirmTransferCommand("k2", "c1", 9001L)));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED,
                () -> port.returnForSupplement(new ReturnTransferCommand("k3", "c1", 9001L, "凭证不清楚")));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.resubmit(
                new ResubmitTransferCommand("k4", "c1", "某公司", "voucher/1001/ORD-1.pdf")));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.cancel("c1"));
    }

    @Test
    void 它不是本地替身_可以用在生产环境() {
        assertThat(port).isNotInstanceOf(LocalStub.class);
    }
}
