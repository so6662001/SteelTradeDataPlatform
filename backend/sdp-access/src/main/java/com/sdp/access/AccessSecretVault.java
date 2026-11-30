package com.sdp.access;

import com.sdp.common.crypto.CryptoException;
import com.sdp.common.crypto.MasterKeyPort;
import com.sdp.common.crypto.MasterKeyPort.WrappedKey;
import com.sdp.common.error.BizException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 密钥入库前加密、验签前解密（SEC-01“应用密钥加密存储”，PRD 05 的 secret_cipher）。
 *
 * <p>为什么存的是密文而不是单向摘要：开放接口的签名是 HMAC-SHA256(密钥, 签名串)（US-S01），
 * 验签的一方必须拿得到密钥本身才能算出同一个签名，只存摘要验不了。所以库里存主密钥加密后的密文：
 * 主密钥通过 {@link MasterKeyPort} 使用（生产环境接密钥管理服务，本地和测试环境是配置里的替身），
 * 光有库里的内容解不出密钥。明文只在生成的那一次返回，之后任何页面接口都拿不到。
 *
 * <p>密文和“哪家企业、哪个应用的第几把、哪一个密钥编号”绑在一起：企业标识和序号进了端口的校验数据，
 * 密钥编号写在被加密的内容里，解出来对不上就算失败。把甲应用的密文挪到乙应用的行上解不开。
 *
 * <p>这个类不打日志；抛出的异常不带原因（原因里可能有密钥的内容）。
 */
public final class AccessSecretVault {

    private static final String MARK = "sdp-access-secret|";

    private final MasterKeyPort masterKeyPort;

    public AccessSecretVault(MasterKeyPort masterKeyPort) {
        this.masterKeyPort = masterKeyPort;
    }

    /**
     * 加密后的密钥。
     *
     * @param masterKeyId 是哪个主密钥加密的
     * @param cipher      密文
     */
    public record Sealed(String masterKeyId, byte[] cipher) {

        /** 不输出内容。 */
        @Override
        public String toString() {
            return "Sealed{masterKeyId=" + masterKeyId + "}";
        }
    }

    /** 加密一把密钥。 */
    public Sealed seal(long enterpriseId, long secretId, int seq, AccessSecretPlain secret) {
        byte[] payload = (MARK + secretId + "|" + secret.reveal()).getBytes(StandardCharsets.UTF_8);
        try {
            WrappedKey wrapped = masterKeyPort.wrap(payload, enterpriseId, seq);
            return new Sealed(wrapped.masterKeyId(), wrapped.wrapped());
        } catch (CryptoException e) {
            throw new BizException(AccessErrorCode.ACCESS_SECRET_VAULT_FAILED);
        } finally {
            Arrays.fill(payload, (byte) 0);
        }
    }

    /**
     * 解出密钥的字节，给验签用。调用方用完把数组清零。企业、序号、密钥编号有一个对不上，或者密文被改过，报 5840。
     */
    public byte[] open(long enterpriseId, long secretId, int seq, Sealed sealed) {
        byte[] payload;
        try {
            payload = masterKeyPort.unwrap(new WrappedKey(sealed.masterKeyId(), sealed.cipher()), enterpriseId, seq);
        } catch (CryptoException e) {
            throw new BizException(AccessErrorCode.ACCESS_SECRET_VAULT_FAILED);
        }
        byte[] head = (MARK + secretId + "|").getBytes(StandardCharsets.UTF_8);
        try {
            if (payload.length <= head.length
                    || !Arrays.equals(Arrays.copyOfRange(payload, 0, head.length), head)) {
                throw new BizException(AccessErrorCode.ACCESS_SECRET_VAULT_FAILED);
            }
            return Arrays.copyOfRange(payload, head.length, payload.length);
        } finally {
            Arrays.fill(payload, (byte) 0);
        }
    }
}
