package com.sdp.common.crypto;

/**
 * 密钥端口：用主密钥给企业的数据密钥加密、解密。主密钥本身不出这个端口。
 *
 * <p>生产环境的实现接密钥管理服务；本地和测试环境用替身 {@link LocalMasterKeyPort}。
 * 依据 docs/dev/architecture.md 第 3.5 节。
 *
 * <p>企业标识和密钥版本要参与校验：把甲企业的加密后的数据密钥换给乙企业，解密必须失败。
 */
public interface MasterKeyPort {

    /**
     * 用当前的主密钥加密一个数据密钥。
     *
     * @param dataKey      数据密钥的明文。实现不许把它写进日志或异常
     * @param enterpriseId 这个数据密钥属于哪个企业
     * @param keyVersion   数据密钥的版本
     */
    WrappedKey wrap(byte[] dataKey, long enterpriseId, int keyVersion);

    /**
     * 解密一个数据密钥。企业标识或版本对不上、内容被改过时抛 {@link CryptoException}。
     */
    byte[] unwrap(WrappedKey wrappedKey, long enterpriseId, int keyVersion);

    /**
     * 加密后的数据密钥。
     *
     * @param masterKeyId 是哪个主密钥加密的（主密钥轮换以后靠它找到对应的那一个）
     * @param wrapped     密文
     */
    record WrappedKey(String masterKeyId, byte[] wrapped) {

        /** 不输出内容。 */
        @Override
        public String toString() {
            return "WrappedKey{masterKeyId=" + masterKeyId + "}";
        }
    }
}
