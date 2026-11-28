package com.sdp.ports.signature;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static com.sdp.ports.support.PortAssertions.forgedNotification;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.Digests;
import com.sdp.ports.support.InboundNotification;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 电子签约端口的契约测试（货袋子提供这项能力时）。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口，并扮演签署人和时间。
 */
public abstract class ElectronicSignaturePortContract {

    protected static final byte[] AGREEMENT = "《数据授权协议》V1.0 正文".getBytes(StandardCharsets.UTF_8);

    protected abstract ElectronicSignaturePort port();

    protected abstract Instant now();

    protected abstract void letTimePass(Duration duration);

    /** 签署人签署了。返回货袋子推来的回调。 */
    protected abstract InboundNotification signerSigns(String signingId);

    /** 签署人拒签了。返回货袋子推来的回调。 */
    protected abstract InboundNotification signerRejects(String signingId);

    private int sequence;

    protected String nextKey() {
        return "sign-key-" + (++sequence);
    }

    protected CreateSigningTaskCommand command(String key, String businessRef) {
        return new CreateSigningTaskCommand(key, businessRef, "DATA_AUTHORIZATION_AGREEMENT", "V1.0",
                new SigningDocument("data-authorization-agreement.pdf", AGREEMENT), 2001L, 3001L,
                now().plus(Duration.ofDays(7)));
    }

    @Test
    void 能力是已提供() {
        assertThat(port().availability()).isEqualTo(PortAvailability.PROVIDED);
    }

    @Test
    void 发起签署得到待签署的任务_带协议版本_签署人_文件摘要和签署页地址() {
        SigningTask task = port().createSigningTask(command(nextKey(), "AGR-1"));

        assertThat(task.signingId()).isNotBlank();
        assertThat(task.status()).isEqualTo(SigningStatus.PENDING);
        assertThat(task.isSigned()).isFalse();
        assertThat(task.businessRef()).isEqualTo("AGR-1");
        assertThat(task.documentType()).isEqualTo("DATA_AUTHORIZATION_AGREEMENT");
        assertThat(task.documentVersion()).isEqualTo("V1.0");
        assertThat(task.documentDigest()).isEqualTo(Digests.sha256Hex(AGREEMENT));
        assertThat(task.signerEnterpriseId()).isEqualTo(2001L);
        assertThat(task.signerUserId()).isEqualTo(3001L);
        assertThat(task.signUrl()).isNotNull();
        assertThat(task.signedAt()).isNull();
        assertThat(port().query(task.signingId()).status()).isEqualTo(SigningStatus.PENDING);
    }

    @Test
    void 同一个幂等键重复发起返回同一个签署任务() {
        String key = nextKey();
        SigningTask first = port().createSigningTask(command(key, "AGR-1"));
        SigningTask second = port().createSigningTask(command(key, "AGR-1"));

        assertThat(second.signingId()).isEqualTo(first.signingId());
    }

    @Test
    void 同一个幂等键内容不同报幂等键冲突_换了文件内容也算不同() {
        String key = nextKey();
        port().createSigningTask(command(key, "AGR-1"));

        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT,
                () -> port().createSigningTask(command(key, "AGR-2")));
        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT, () -> port().createSigningTask(
                new CreateSigningTaskCommand(key, "AGR-1", "DATA_AUTHORIZATION_AGREEMENT", "V1.0",
                        new SigningDocument("data-authorization-agreement.pdf",
                                "另一份正文".getBytes(StandardCharsets.UTF_8)),
                        2001L, 3001L, now().plus(Duration.ofDays(7)))));
    }

    @Test
    void 签署人签署后状态是已签署_记录签署时间_协议版本和签署人不变() {
        SigningTask task = port().createSigningTask(command(nextKey(), "AGR-1"));

        SigningTask fromCallback = port().handleSigningNotification(signerSigns(task.signingId()));
        SigningTask queried = port().query(task.signingId());

        assertThat(fromCallback.signingId()).isEqualTo(task.signingId());
        assertThat(fromCallback.status()).isEqualTo(SigningStatus.SIGNED);
        assertThat(queried.isSigned()).isTrue();
        assertThat(queried.signedAt()).isNotNull();
        assertThat(queried.documentVersion()).isEqualTo("V1.0");
        assertThat(queried.signerUserId()).isEqualTo(3001L);
        assertThat(queried.signerEnterpriseId()).isEqualTo(2001L);
        assertThat(queried.documentDigest()).isEqualTo(Digests.sha256Hex(AGREEMENT));
    }

    @Test
    void 同一条签署回调重复送达结果相同() {
        SigningTask task = port().createSigningTask(command(nextKey(), "AGR-1"));
        InboundNotification notification = signerSigns(task.signingId());

        SigningTask first = port().handleSigningNotification(notification);
        SigningTask second = port().handleSigningNotification(notification);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 来源不明的回调报回调验证失败() {
        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> port().handleSigningNotification(forgedNotification()));
    }

    @Test
    void 已签署后用同一个幂等键重试仍返回原任务() {
        String key = nextKey();
        SigningTask task = port().createSigningTask(command(key, "AGR-1"));
        signerSigns(task.signingId());

        SigningTask again = port().createSigningTask(command(key, "AGR-1"));

        assertThat(again.signingId()).isEqualTo(task.signingId());
        assertThat(again.status()).isEqualTo(SigningStatus.SIGNED);
    }

    @Test
    void 已签署的可以下载签署后的文件() {
        SigningTask task = port().createSigningTask(command(nextKey(), "AGR-1"));
        signerSigns(task.signingId());

        SignedDocument document = port().downloadSignedDocument(task.signingId());

        assertThat(document.fileName()).isNotBlank();
        assertThat(document.content()).isNotEmpty();
    }

    @Test
    void 没有签署的任务不能下载签署后的文件() {
        SigningTask pending = port().createSigningTask(command(nextKey(), "AGR-1"));
        SigningTask rejected = port().createSigningTask(command(nextKey(), "AGR-2"));
        signerRejects(rejected.signingId());

        assertFailsWith(PortErrorCode.SIGNING_NOT_SIGNED, () -> port().downloadSignedDocument(pending.signingId()));
        assertFailsWith(PortErrorCode.SIGNING_NOT_SIGNED, () -> port().downloadSignedDocument(rejected.signingId()));
    }

    @Test
    void 签署人拒签后状态是已拒签() {
        SigningTask task = port().createSigningTask(command(nextKey(), "AGR-1"));

        SigningTask rejected = port().handleSigningNotification(signerRejects(task.signingId()));

        assertThat(rejected.status()).isEqualTo(SigningStatus.REJECTED);
        assertThat(rejected.signedAt()).isNull();
        assertThat(port().query(task.signingId()).status()).isEqualTo(SigningStatus.REJECTED);
    }

    @Test
    void 到截止时间没有签署的任务变成已过期() {
        SigningTask task = port().createSigningTask(command(nextKey(), "AGR-1"));

        letTimePass(Duration.ofDays(7).plusSeconds(1));

        assertThat(port().query(task.signingId()).status()).isEqualTo(SigningStatus.EXPIRED);
    }

    @Test
    void 撤销待签署的任务_重复撤销结果相同() {
        SigningTask task = port().createSigningTask(command(nextKey(), "AGR-1"));

        SigningTask cancelled = port().cancel(task.signingId());
        SigningTask again = port().cancel(task.signingId());

        assertThat(cancelled.status()).isEqualTo(SigningStatus.CANCELLED);
        assertThat(again).isEqualTo(cancelled);
    }

    @Test
    void 已签署的不能撤销() {
        SigningTask task = port().createSigningTask(command(nextKey(), "AGR-1"));
        signerSigns(task.signingId());

        assertFailsWith(PortErrorCode.SIGNING_ALREADY_SIGNED, () -> port().cancel(task.signingId()));
        assertThat(port().query(task.signingId()).status()).isEqualTo(SigningStatus.SIGNED);
    }

    @Test
    void 已拒签和已过期的不能撤销() {
        SigningTask rejected = port().createSigningTask(command(nextKey(), "AGR-1"));
        signerRejects(rejected.signingId());
        SigningTask expired = port().createSigningTask(command(nextKey(), "AGR-2"));
        letTimePass(Duration.ofDays(8));

        assertFailsWith(PortErrorCode.SIGNING_STATE_NOT_ALLOWED, () -> port().cancel(rejected.signingId()));
        assertFailsWith(PortErrorCode.SIGNING_STATE_NOT_ALLOWED, () -> port().cancel(expired.signingId()));
    }

    @Test
    void 拒签之后可以为同一个业务重新发起签署() {
        SigningTask rejected = port().createSigningTask(command(nextKey(), "AGR-1"));
        signerRejects(rejected.signingId());

        SigningTask renewed = port().createSigningTask(command(nextKey(), "AGR-1"));

        assertThat(renewed.signingId()).isNotEqualTo(rejected.signingId());
        assertThat(renewed.status()).isEqualTo(SigningStatus.PENDING);
    }

    @Test
    void 不存在的签署任务报不存在() {
        assertFailsWith(PortErrorCode.SIGNING_NOT_FOUND, () -> port().query("no-such-signing"));
        assertFailsWith(PortErrorCode.SIGNING_NOT_FOUND, () -> port().cancel("no-such-signing"));
        assertFailsWith(PortErrorCode.SIGNING_NOT_FOUND, () -> port().downloadSignedDocument("no-such-signing"));
    }

    @Test
    void 不合格的请求被拒绝() {
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> command(null, "AGR-1"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> command(nextKey(), " "));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING,
                () -> new SigningDocument("agreement.pdf", new byte[0]));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> new CreateSigningTaskCommand(nextKey(),
                "AGR-1", "DATA_AUTHORIZATION_AGREEMENT", null, new SigningDocument("a.pdf", AGREEMENT), 2001L, 3001L,
                now().plus(Duration.ofDays(7))));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new CreateSigningTaskCommand(nextKey(),
                "AGR-1", "DATA_AUTHORIZATION_AGREEMENT", "V1.0", new SigningDocument("a.pdf", AGREEMENT), 2001L, 0L,
                now().plus(Duration.ofDays(7))));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> port().createSigningTask(
                new CreateSigningTaskCommand(nextKey(), "AGR-1", "DATA_AUTHORIZATION_AGREEMENT", "V1.0",
                        new SigningDocument("a.pdf", AGREEMENT), 2001L, 3001L, now().minusSeconds(1))));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().createSigningTask(null));
    }
}
