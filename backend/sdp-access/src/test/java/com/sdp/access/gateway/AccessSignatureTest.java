package com.sdp.access.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

/**
 * 签名的算法和签名串的拼法（US-S01；原型 downstream/api-docs.html“鉴权签名”）。
 */
class AccessSignatureTest {

    private static final SecretKey KEY = AccessSignature.keyOf(
            "sk_test_0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Test
    void 算法就是HMAC_SHA256_用公开的标准用例核对() {
        // RFC 4231 第 4.3 节的用例
        SecretKey jefe = AccessSignature.keyOf("Jefe".getBytes(StandardCharsets.UTF_8));
        assertThat(AccessSignature.sign(jefe, "what do ya want for nothing?"))
                .isEqualTo("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843");
    }

    @Test
    void 请求体摘要是SHA256的十六进制小写_没有请求体按空串算() {
        assertThat(AccessSignature.bodyDigest(new byte[0]))
                .isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
        assertThat(AccessSignature.bodyDigest("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void 签名串是五行_方法_路径_时间戳_随机串_请求体摘要_用换行连起来() {
        String signing = AccessSignature.signingString("POST", "/openapi/v1/sales/batch", "1795406727000",
                "9f2c41d7a6b84e03", "abc".getBytes(StandardCharsets.UTF_8));
        assertThat(signing).isEqualTo("POST\n/openapi/v1/sales/batch\n1795406727000\n9f2c41d7a6b84e03\n"
                + "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(signing.split("\n")).hasSize(5);
    }

    @Test
    void 自己算的签名自己认_六十四位十六进制小写() {
        String signing = AccessSignature.signingString("GET", "/openapi/v1/ping", "1795406727000", "n1", new byte[0]);
        String signature = AccessSignature.sign(KEY, signing);
        assertThat(signature).matches("[0-9a-f]{64}");
        assertThat(AccessSignature.matches(KEY, signing, signature)).isTrue();
        assertThat(AccessSignature.matches(KEY, signing, signature.toUpperCase(Locale.ROOT))).as("大写也认").isTrue();
    }

    @Test
    void 签名串动了一个字_密钥不是这一把_都不认() {
        String signing = AccessSignature.signingString("GET", "/openapi/v1/ping", "1795406727000", "n1", new byte[0]);
        String signature = AccessSignature.sign(KEY, signing);
        assertThat(AccessSignature.matches(KEY, signing.replace("n1", "n2"), signature)).isFalse();
        SecretKey other = AccessSignature.keyOf(
                "sk_test_0123456789abcdef0123456789abcdee".getBytes(StandardCharsets.UTF_8));
        assertThat(AccessSignature.matches(other, signing, signature)).isFalse();
    }

    @Test
    void 对方给的签名不是六十四位十六进制的_一律不认_不报错() {
        String signing = "x";
        String signature = AccessSignature.sign(KEY, signing);
        assertThat(AccessSignature.matches(KEY, signing, null)).isFalse();
        assertThat(AccessSignature.matches(KEY, signing, "")).isFalse();
        assertThat(AccessSignature.matches(KEY, signing, signature.substring(1))).isFalse();
        assertThat(AccessSignature.matches(KEY, signing, signature + "0")).isFalse();
        assertThat(AccessSignature.matches(KEY, signing, "z" + signature.substring(1))).isFalse();
        assertThat(AccessSignature.matches(KEY, signing, " " + signature.substring(1))).isFalse();
    }
}
