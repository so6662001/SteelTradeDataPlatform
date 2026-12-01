package com.sdp.masterdata.dict;

import java.time.Duration;
import java.util.Optional;

/**
 * 几个实例、几个应用共用的那一级缓存（Redis）。只放装配好的字典内容，键里带着版本号，值是文字。
 *
 * <p>实现出错（连不上、超时）就抛运行时异常，{@link DictCache} 接住以后当作没有这一级，不让查字典的人失败。
 */
public interface DictSharedCache {

    Optional<String> get(String key);

    void put(String key, String value, Duration ttl);

    /** 没有配置 Redis 时用：什么也不存，每个实例各自读库。 */
    DictSharedCache NONE = new DictSharedCache() {
        @Override
        public Optional<String> get(String key) {
            return Optional.empty();
        }

        @Override
        public void put(String key, String value, Duration ttl) {
            // 不存
        }
    };
}
