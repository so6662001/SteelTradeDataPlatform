package com.sdp.access.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessEnv;
import com.sdp.access.IpWhitelist;
import com.sdp.access.gateway.AccessCredential.SigningKey;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 网关缓存着的那份凭据自己能回答的三件事：签名对不对、来源地址过不过、此刻还有没有能用的密钥。
 */
class AccessCredentialTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 10, 0);
    private static final String SIGNING = "GET\n/openapi/v1/ping\n1795406727000\nn1\n"
            + "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private static SigningKey key(long secretId, String secret, LocalDateTime validUntil) {
        return new SigningKey(secretId, AccessSignature.keyOf(secret.getBytes(StandardCharsets.UTF_8)), validUntil);
    }

    private static String signWith(String secret) {
        return AccessSignature.sign(AccessSignature.keyOf(secret.getBytes(StandardCharsets.UTF_8)), SIGNING);
    }

    private static AccessCredential credential(AccessAppStatus status, boolean whitelistEnabled, List<String> ips,
            SigningKey... keys) {
        return new AccessCredential(501L, "hy3a8f26c1d07e45", 9615001L, AccessEnv.PROD, "ERP-NC", status, 3,
                whitelistEnabled, IpWhitelist.parse(ips), List.of(keys));
    }

    @Test
    void 启用的应用_现行密钥的签名认_别的不认() {
        AccessCredential credential = credential(AccessAppStatus.ENABLED, false, List.of(),
                key(1, "sk_live_new", NOW.plusYears(1)));
        assertThat(credential.signatureValid(SIGNING, signWith("sk_live_new"), NOW)).isTrue();
        assertThat(credential.signatureValid(SIGNING, signWith("sk_live_other"), NOW)).isFalse();
        assertThat(credential.signatureValid(SIGNING + "x", signWith("sk_live_new"), NOW)).isFalse();
    }

    @Test
    void 轮换中_并行期里新旧两把都认_并行期一到旧的不认_不用等缓存刷新() {
        LocalDateTime retireAt = LocalDateTime.of(2026, 12, 8, 0, 0);
        AccessCredential credential = credential(AccessAppStatus.ROTATING, false, List.of(),
                key(2, "sk_live_new", NOW.plusYears(1)), key(1, "sk_live_old", retireAt));
        assertThat(credential.signatureValid(SIGNING, signWith("sk_live_new"), NOW)).isTrue();
        assertThat(credential.signatureValid(SIGNING, signWith("sk_live_old"), NOW)).isTrue();
        assertThat(credential.signatureValid(SIGNING, signWith("sk_live_old"), retireAt.minusNanos(1_000_000)))
                .isTrue();
        assertThat(credential.signatureValid(SIGNING, signWith("sk_live_old"), retireAt)).isFalse();
        assertThat(credential.signatureValid(SIGNING, signWith("sk_live_new"), retireAt)).isTrue();
    }

    @Test
    void 密钥过了有效期就不认() {
        LocalDateTime expiresAt = LocalDateTime.of(2027, 1, 1, 0, 0);
        AccessCredential credential = credential(AccessAppStatus.ENABLED, false, List.of(),
                key(1, "sk_live_new", expiresAt));
        assertThat(credential.hasUsableKey(NOW)).isTrue();
        assertThat(credential.signatureValid(SIGNING, signWith("sk_live_new"), expiresAt)).isFalse();
        assertThat(credential.hasUsableKey(expiresAt)).isFalse();
    }

    @Test
    void 已停用的应用_签名对也不认() {
        AccessCredential credential = credential(AccessAppStatus.DISABLED, false, List.of(),
                key(1, "sk_live_new", NOW.plusYears(1)));
        assertThat(credential.enabled()).isFalse();
        assertThat(credential.signatureValid(SIGNING, signWith("sk_live_new"), NOW)).isFalse();
    }

    @Test
    void 白名单没开都过_开了只认名单里的() {
        AccessCredential off = credential(AccessAppStatus.ENABLED, false, List.of("203.0.113.24"));
        assertThat(off.ipAllowed("198.51.100.9")).isTrue();

        AccessCredential on = credential(AccessAppStatus.ENABLED, true, List.of("203.0.113.24", "198.51.100.0/24"));
        assertThat(on.ipAllowed("203.0.113.24")).isTrue();
        assertThat(on.ipAllowed("198.51.100.9")).isTrue();
        assertThat(on.ipAllowed("203.0.113.25")).isFalse();
        assertThat(on.ipAllowed(null)).isFalse();
    }

    @Test
    void 打印出来不带密钥() {
        AccessCredential credential = credential(AccessAppStatus.ENABLED, false, List.of(),
                key(1, "sk_live_new", NOW.plusYears(1)));
        assertThat(credential.toString()).doesNotContain("sk_live").contains("secretId=1");
    }
}
