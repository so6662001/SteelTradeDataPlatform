package com.sdp.access.gateway;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * 开放接口的签名（US-S01；写法照原型 downstream/api-docs.html“鉴权签名”）：
 *
 * <pre>
 * 请求体摘要 = SHA-256(请求体原始字节)，十六进制小写；GET 请求按空串计算
 * 签名串     = 请求方法 + 换行 + 路径（含 /openapi/v1 前缀与查询串）+ 换行 + 时间戳 + 换行 + 随机串 + 换行 + 请求体摘要
 * X-Signature = HMAC-SHA256(密钥, 签名串)，十六进制小写
 * </pre>
 *
 * 都是 JDK 自带的算法。比对签名用固定时间的比较，不让人从耗时猜出对了几位。
 */
public final class AccessSignature {

    private static final String HMAC = "HmacSHA256";
    private static final int SIGNATURE_HEX_LENGTH = 64;

    private AccessSignature() {
    }

    /** 把密钥的字节做成验签用的密钥对象。 */
    public static SecretKey keyOf(byte[] secret) {
        return new SecretKeySpec(secret, HMAC);
    }

    /** 请求体摘要。没有请求体给长度为 0 的数组。 */
    public static String bodyDigest(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("运行环境没有 SHA-256", e);
        }
    }

    /** 签名串。 */
    public static String signingString(String method, String pathWithQuery, String timestamp, String nonce,
            byte[] body) {
        return String.join("\n", method, pathWithQuery, timestamp, nonce, bodyDigest(body));
    }

    /** 算签名，十六进制小写。 */
    public static String sign(SecretKey key, String signingString) {
        return HexFormat.of().formatHex(mac(key, signingString));
    }

    /**
     * 对方给的签名对不对。大小写都认（约定是小写，有的 ERP 输出大写）；不是 64 位十六进制的一律不对。
     */
    public static boolean matches(SecretKey key, String signingString, String signature) {
        if (signature == null || signature.length() != SIGNATURE_HEX_LENGTH) {
            return false;
        }
        byte[] given;
        try {
            given = HexFormat.of().parseHex(signature.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(mac(key, signingString), given);
    }

    private static byte[] mac(SecretKey key, String signingString) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(key);
            return mac.doFinal(signingString.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("运行环境没有 HmacSHA256", e);
        }
    }
}
