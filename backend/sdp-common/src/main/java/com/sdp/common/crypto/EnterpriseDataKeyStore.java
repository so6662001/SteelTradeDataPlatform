package com.sdp.common.crypto;

import java.util.Optional;

/**
 * 保存各企业的数据密钥（已经用主密钥加密过）。正式的实现把它存在明细库里，在 sdp-detail 模块。
 *
 * <p>只追加：一个企业的一个版本写进去以后不改、不删。轮换密钥是追加一个新版本，旧数据仍用旧版本解密。
 */
public interface EnterpriseDataKeyStore {

    /** 这个企业版本号最大的数据密钥，也就是加密新数据用的那个。 */
    Optional<StoredDataKey> findLatest(long enterpriseId);

    /** 这个企业指定版本的数据密钥，解密旧数据用。 */
    Optional<StoredDataKey> find(long enterpriseId, int keyVersion);

    /**
     * 保存一个新版本。
     *
     * @return 保存成功返回 true；这个企业的这个版本已经存在（别的实例抢先了）返回 false，这时调用方要重新读
     */
    boolean insertIfAbsent(StoredDataKey dataKey);

    /**
     * @param enterpriseId 企业标识
     * @param keyVersion   版本，从 1 开始
     * @param wrappedKey   用主密钥加密后的数据密钥
     */
    record StoredDataKey(long enterpriseId, int keyVersion, MasterKeyPort.WrappedKey wrappedKey) {
    }
}
