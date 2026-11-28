package com.sdp.ports.signature;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static com.sdp.ports.support.PortAssertions.forgedNotification;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.LocalStub;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 货袋子不提供电子签约时的实现：只表达“没有这项能力”，业务走“在线勾选确认 + 记录协议版本、确认人、时间”的兜底。
 */
class NotProvidedElectronicSignaturePortTest {

    private final ElectronicSignaturePort port = new NotProvidedElectronicSignaturePort();

    @Test
    void 能力是不提供() {
        assertThat(port.availability()).isEqualTo(PortAvailability.NOT_PROVIDED);
    }

    @Test
    void 每个操作都报这项能力货袋子不提供() {
        CreateSigningTaskCommand command = new CreateSigningTaskCommand("k1", "AGR-1",
                "DATA_AUTHORIZATION_AGREEMENT", "V1.0",
                new SigningDocument("a.pdf", "正文".getBytes(StandardCharsets.UTF_8)), 2001L, 3001L,
                Instant.parse("2026-04-01T00:00:00Z"));

        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.createSigningTask(command));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.query("s1"));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.cancel("s1"));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED, () -> port.downloadSignedDocument("s1"));
        assertFailsWith(PortErrorCode.CAPABILITY_NOT_PROVIDED,
                () -> port.handleSigningNotification(forgedNotification()));
    }

    @Test
    void 它不是本地替身_可以用在生产环境() {
        assertThat(port).isNotInstanceOf(LocalStub.class);
    }
}
