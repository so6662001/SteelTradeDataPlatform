package com.sdp.ports.signature;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.signature.stub.StubElectronicSignaturePort;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 本地替身通过电子签约端口的契约测试；另外测替身自己的规则（业务编号后缀、故障注入）。
 */
class StubElectronicSignaturePortTest extends ElectronicSignaturePortContract {

    private final MutableClock clock = MutableClock.atFixedStart();
    private final StubElectronicSignaturePort stub = new StubElectronicSignaturePort(clock);

    @Override
    protected ElectronicSignaturePort port() {
        return stub;
    }

    @Override
    protected Instant now() {
        return clock.instant();
    }

    @Override
    protected void letTimePass(Duration duration) {
        clock.advance(duration);
    }

    @Override
    protected InboundNotification signerSigns(String signingId) {
        return stub.simulateSigned(signingId);
    }

    @Override
    protected InboundNotification signerRejects(String signingId) {
        return stub.simulateRejected(signingId);
    }

    @Test
    void 替身的签署页地址是不可解析的地址_签署后的文件就是原文件() {
        SigningTask task = stub.createSigningTask(command(nextKey(), "AGR-1"));
        stub.simulateSigned(task.signingId());

        assertThat(task.signUrl().getHost()).isEqualTo("stub.invalid");
        assertThat(stub.downloadSignedDocument(task.signingId()).content()).isEqualTo(AGREEMENT);
    }

    @Test
    void 业务编号以REJECT结尾时模拟签署人处理的结果是拒签() {
        SigningTask task = stub.createSigningTask(command(nextKey(), "AGR-1-REJECT"));

        assertThat(stub.simulateSignerActs(task.signingId())).isPresent();

        assertThat(stub.query(task.signingId()).status()).isEqualTo(SigningStatus.REJECTED);
    }

    @Test
    void 业务编号以EXPIRE结尾时模拟签署人一直不签_到期后过期() {
        SigningTask task = stub.createSigningTask(command(nextKey(), "AGR-1-EXPIRE"));

        assertThat(stub.simulateSignerActs(task.signingId())).isEmpty();
        assertThat(stub.query(task.signingId()).status()).isEqualTo(SigningStatus.PENDING);

        clock.advance(Duration.ofDays(8));
        assertThat(stub.query(task.signingId()).status()).isEqualTo(SigningStatus.EXPIRED);
    }

    @Test
    void 其余业务编号模拟签署人处理的结果是签署() {
        SigningTask task = stub.createSigningTask(command(nextKey(), "AGR-1"));

        InboundNotification notification = stub.simulateSignerActs(task.signingId()).orElseThrow();

        assertThat(stub.handleSigningNotification(notification).status()).isEqualTo(SigningStatus.SIGNED);
    }

    @Test
    void 默认不自动签署_打开后查询时按后缀规则给出结果() {
        SigningTask manual = stub.createSigningTask(command(nextKey(), "AGR-1"));
        assertThat(stub.query(manual.signingId()).status()).isEqualTo(SigningStatus.PENDING);

        StubElectronicSignaturePort auto = new StubElectronicSignaturePort(clock, true, "https://stub.invalid/sign");
        SigningTask signed = auto.createSigningTask(command("k1", "AGR-1"));
        SigningTask rejected = auto.createSigningTask(command("k2", "AGR-2-REJECT"));
        SigningTask unsigned = auto.createSigningTask(command("k3", "AGR-3-EXPIRE"));

        assertThat(auto.query(signed.signingId()).status()).isEqualTo(SigningStatus.SIGNED);
        assertThat(auto.query(rejected.signingId()).status()).isEqualTo(SigningStatus.REJECTED);
        assertThat(auto.query(unsigned.signingId()).status()).isEqualTo(SigningStatus.PENDING);
    }

    @Test
    void 可以直接把待签署的任务设成已过期() {
        SigningTask task = stub.createSigningTask(command(nextKey(), "AGR-1"));

        stub.simulateExpired(task.signingId());

        assertThat(stub.query(task.signingId()).status()).isEqualTo(SigningStatus.EXPIRED);
    }

    @Test
    void 已签署的不能再签_拒签过期撤销的不能再变成已签署() {
        SigningTask signed = stub.createSigningTask(command(nextKey(), "AGR-1"));
        stub.simulateSigned(signed.signingId());
        SigningTask rejected = stub.createSigningTask(command(nextKey(), "AGR-2"));
        stub.simulateRejected(rejected.signingId());
        SigningTask cancelled = stub.createSigningTask(command(nextKey(), "AGR-3"));
        stub.cancel(cancelled.signingId());
        SigningTask expired = stub.createSigningTask(command(nextKey(), "AGR-4"));
        stub.simulateExpired(expired.signingId());

        assertFailsWith(PortErrorCode.SIGNING_ALREADY_SIGNED, () -> stub.simulateSigned(signed.signingId()));
        assertFailsWith(PortErrorCode.SIGNING_ALREADY_SIGNED, () -> stub.simulateRejected(signed.signingId()));
        assertFailsWith(PortErrorCode.SIGNING_STATE_NOT_ALLOWED, () -> stub.simulateSigned(rejected.signingId()));
        assertFailsWith(PortErrorCode.SIGNING_STATE_NOT_ALLOWED, () -> stub.simulateSigned(cancelled.signingId()));
        assertFailsWith(PortErrorCode.SIGNING_STATE_NOT_ALLOWED, () -> stub.simulateSigned(expired.signingId()));
    }

    @Test
    void 另一个替身实例发出的回调验证不过() {
        StubElectronicSignaturePort other = new StubElectronicSignaturePort(clock);
        SigningTask task = other.createSigningTask(command("k1", "AGR-1"));
        InboundNotification fromOther = other.simulateSigned(task.signingId());

        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED, () -> stub.handleSigningNotification(fromOther));
    }

    @Test
    void 故障注入让下一次调用报外部服务超时_状态不变_可以用同一个幂等键重试() {
        stub.faults().timeoutOnce();
        CreateSigningTaskCommand command = command("k1", "AGR-1");

        assertFailsWith(PortErrorCode.UPSTREAM_TIMEOUT, () -> stub.createSigningTask(command));
        assertThat(stub.createSigningTask(command).status()).isEqualTo(SigningStatus.PENDING);
    }

    @Test
    void 清空后替身回到初始状态() {
        SigningTask task = stub.createSigningTask(command(nextKey(), "AGR-1"));

        stub.clear();

        assertFailsWith(PortErrorCode.SIGNING_NOT_FOUND, () -> stub.query(task.signingId()));
    }
}
