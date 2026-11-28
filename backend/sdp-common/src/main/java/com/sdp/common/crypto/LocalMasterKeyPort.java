package com.sdp.common.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 密钥端口的本地替身：主密钥从配置里来（sdp.crypto.local-master-key，Base64 编码的 32 个字节），
 * 只用于本地和测试环境。生产环境接密钥管理服务，不用这个类。
 *
 * <p>代码里没有默认的主密钥：没配置就不创建，需要加解密的应用启动失败。
 */
public final class LocalMasterKeyPort implements MasterKeyPort {

    public static final String KEY_ID = "local";

    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKey masterKey;
    private final SecureRandom random = new SecureRandom();

    /**
     * @param base64Key Base64 编码的 32 个字节
     */
    public LocalMasterKeyPort(String base64Key) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(base64Key == null ? "" : base64Key.trim());
        } catch (IllegalArgumentException e) {
            // 不带原因：原因里可能有配置的内容
            throw new CryptoException("sdp.crypto.local-master-key 不是合法的 Base64");
        }
        if (key.length != KEY_BYTES) {
            Arrays.fill(key, (byte) 0);
            throw new CryptoException("sdp.crypto.local-master-key 解码后必须正好是 32 个字节");
        }
        this.masterKey = new SecretKeySpec(key, "AES");
        Arrays.fill(key, (byte) 0);
    }

    @Override
    public WrappedKey wrap(byte[] dataKey, long enterpriseId, int keyVersion) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(enterpriseId, keyVersion));
            byte[] encrypted = cipher.doFinal(dataKey);
            byte[] wrapped = new byte[IV_BYTES + encrypted.length];
            System.arraycopy(iv, 0, wrapped, 0, IV_BYTES);
            System.arraycopy(encrypted, 0, wrapped, IV_BYTES, encrypted.length);
            return new WrappedKey(KEY_ID, wrapped);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("数据密钥加密失败");
        }
    }

    @Override
    public byte[] unwrap(WrappedKey wrappedKey, long enterpriseId, int keyVersion) {
        if (!KEY_ID.equals(wrappedKey.masterKeyId())) {
            throw new CryptoException("数据密钥不是用本地主密钥加密的，解不开");
        }
        byte[] wrapped = wrappedKey.wrapped();
        if (wrapped == null || wrapped.length <= IV_BYTES) {
            throw new CryptoException("数据密钥解密失败");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, masterKey, new GCMParameterSpec(TAG_BITS, wrapped, 0, IV_BYTES));
            cipher.updateAAD(aad(enterpriseId, keyVersion));
            return cipher.doFinal(wrapped, IV_BYTES, wrapped.length - IV_BYTES);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("数据密钥解密失败");
        }
    }

    private static byte[] aad(long enterpriseId, int keyVersion) {
        return ("sdp-data-key|" + enterpriseId + "|" + keyVersion).getBytes(StandardCharsets.UTF_8);
    }
}
