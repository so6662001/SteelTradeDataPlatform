package com.sdp.ports.identity.stub;

import com.sdp.ports.identity.AuthenticationResult.RejectReason;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 替身登录 Cookie 的格式：{@code v1.内容.签名}。
 *
 * <p>内容是“账号|签发时刻|过期时刻|随机串”，签名是用配置的密钥对“v1.内容”算的 HMAC-SHA256。
 * 三个有页面接口的应用是三个进程，配同一个密钥就能认同一个 Cookie，替身不用另外存登录状态。
 * Cookie 里只有账号，没有企业、角色：这些每次都从替身的种子数据里查，改 Cookie 换不了企业、加不了角色。
 */
public final class StubLoginCookie {

    /** Cookie 的名字。 */
    public static final String NAME = "SDP_STUB_LOGIN";

    /** 密钥至少多少字节。 */
    public static final int MIN_KEY_BYTES = 32;

    private static final String VERSION = "v1";
    private static final String ALGORITHM = "HmacSHA256";
    private static final int MAX_LENGTH = 512;
    /** 几个进程的时钟允许差多少。 */
    private static final long CLOCK_SKEW_SECONDS = 60;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final byte[] key;
    private final Duration ttl;
    private final Clock clock;

    /** 验证通过的 Cookie 里的内容。 */
    public record Verified(String account, long expiresAtEpochSecond) {
    }

    /** 验证的结果：通过时 verified 有值，否则 rejectReason 有值。 */
    public record Verification(Verified verified, RejectReason rejectReason) {

        public boolean ok() {
            return verified != null;
        }
    }

    public StubLoginCookie(byte[] key, Duration ttl, Clock clock) {
        if (key == null || key.length < MIN_KEY_BYTES) {
            throw new IllegalArgumentException("签名密钥至少要 " + MIN_KEY_BYTES + " 字节");
        }
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("有效期必须是正的");
        }
        this.key = key.clone();
        this.ttl = ttl;
        this.clock = clock;
    }

    public Duration ttl() {
        return ttl;
    }

    /** 给一个账号签发 Cookie 的值。 */
    public String issue(String account) {
        if (account == null || !account.matches("[a-z0-9_]{1,64}")) {
            throw new IllegalArgumentException("账号不合法");
        }
        long now = clock.instant().getEpochSecond();
        byte[] nonce = new byte[8];
        RANDOM.nextBytes(nonce);
        String payload = account + "|" + now + "|" + (now + ttl.toSeconds()) + "|" + HexFormat.of().formatHex(nonce);
        String signed = VERSION + "." + ENCODER.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return signed + "." + ENCODER.encodeToString(sign(signed));
    }

    /** 验证 Cookie 的值。先验签名，签名不对的内容一个字都不解读。 */
    public Verification verify(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_LENGTH) {
            return rejected(RejectReason.MALFORMED);
        }
        String[] parts = value.split("\\.", -1);
        if (parts.length != 3 || !VERSION.equals(parts[0]) || parts[1].isEmpty() || parts[2].isEmpty()) {
            return rejected(RejectReason.MALFORMED);
        }
        byte[] given;
        byte[] payloadBytes;
        try {
            given = DECODER.decode(parts[2]);
            payloadBytes = DECODER.decode(parts[1]);
        } catch (IllegalArgumentException e) {
            return rejected(RejectReason.MALFORMED);
        }
        if (!MessageDigest.isEqual(sign(parts[0] + "." + parts[1]), given)) {
            return rejected(RejectReason.INVALID_SIGNATURE);
        }
        String[] fields = new String(payloadBytes, StandardCharsets.UTF_8).split("\\|", -1);
        if (fields.length != 4) {
            return rejected(RejectReason.MALFORMED);
        }
        long issuedAt;
        long expiresAt;
        try {
            issuedAt = Long.parseLong(fields[1]);
            expiresAt = Long.parseLong(fields[2]);
        } catch (NumberFormatException e) {
            return rejected(RejectReason.MALFORMED);
        }
        long now = clock.instant().getEpochSecond();
        if (now >= expiresAt || issuedAt > now + CLOCK_SKEW_SECONDS) {
            return rejected(RejectReason.EXPIRED);
        }
        return new Verification(new Verified(fields[0], expiresAt), null);
    }

    private static Verification rejected(RejectReason reason) {
        return new Verification(null, reason);
    }

    private byte[] sign(String text) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("算不出签名", e);
        }
    }
}
