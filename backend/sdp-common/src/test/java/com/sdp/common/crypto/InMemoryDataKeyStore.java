package com.sdp.common.crypto;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/** 测试用：把数据密钥放在内存里。 */
class InMemoryDataKeyStore implements EnterpriseDataKeyStore {

    final Map<String, StoredDataKey> keys = new ConcurrentSkipListMap<>();
    int findLatestCalls;

    private static String id(long enterpriseId, int version) {
        return String.format("%020d-%010d", enterpriseId, version);
    }

    @Override
    public synchronized Optional<StoredDataKey> findLatest(long enterpriseId) {
        findLatestCalls++;
        return keys.values().stream().filter(k -> k.enterpriseId() == enterpriseId)
                .reduce((first, second) -> second);
    }

    @Override
    public Optional<StoredDataKey> find(long enterpriseId, int keyVersion) {
        return Optional.ofNullable(keys.get(id(enterpriseId, keyVersion)));
    }

    @Override
    public boolean insertIfAbsent(StoredDataKey dataKey) {
        return keys.putIfAbsent(id(dataKey.enterpriseId(), dataKey.keyVersion()), dataKey) == null;
    }
}
