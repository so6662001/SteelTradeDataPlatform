package com.sdp.masterdata.dict.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.masterdata.dict.DictAssembler;
import com.sdp.masterdata.dict.DictCache;
import com.sdp.masterdata.dict.DictCacheInvalidator;
import com.sdp.masterdata.dict.DictProperties;
import com.sdp.masterdata.dict.DictQueryService;
import com.sdp.masterdata.dict.DictSharedCache;
import com.sdp.masterdata.dict.DictSource;
import com.sdp.masterdata.dict.redis.RedisDictSharedCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 引用了主数据模块、配置了业务库的应用自动有字典查询的入口 {@link DictQueryService}（开放接入网关接
 * {@code GET /openapi/v1/dicts/{type}} 用）。只是登记组件，启动时不查库、不连 Redis。
 *
 * <p>业务后台以外的应用要真的去查，还要先给它的数据库账号表级只读授权（清单见 backend/README.md“字典接口与缓存”）。
 * 配了 {@code sdp.masterdata.dict.redis.address} 才有 Redis 这一级；没配时每个实例各自读库。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
@EnableConfigurationProperties(DictProperties.class)
public class SdpDictAutoConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(SdpDictAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(DictSource.class)
    public JdbcDictSourceStore sdpDictSourceStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcDictSourceStore(bizJdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean
    public DictAssembler sdpDictAssembler(DictSource source,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransaction) {
        return new DictAssembler(source, bizTransaction);
    }

    @Bean
    @ConditionalOnMissingBean(DictSharedCache.class)
    public DictSharedCache sdpDictSharedCache(DictProperties properties) {
        DictProperties.Redis redis = properties.getRedis();
        if (redis.getAddress() == null || redis.getAddress().isBlank()) {
            LOG.info("字典缓存没有配置 Redis（sdp.masterdata.dict.redis.address），只用进程内的一级");
            return DictSharedCache.NONE;
        }
        RedisDictSharedCache.Settings settings = RedisDictSharedCache.Settings.of(redis.getAddress(),
                redis.getUsername(), redis.getPassword(), redis.getDatabase(), redis.getTimeout());
        LOG.info("字典缓存的共用一级用 {}", settings);
        return new RedisDictSharedCache(settings);
    }

    @Bean
    @ConditionalOnMissingBean
    public DictCache sdpDictCache(DictAssembler assembler, DictSharedCache shared, DictProperties properties) {
        DictProperties.Cache cache = properties.getCache();
        return new DictCache(assembler, shared, new DictCache.Settings(cache.getLocalTrust(), cache.getMaxStale(),
                cache.getSharedTtl(), cache.getSharedMaxChars(), cache.getSharedRetryAfter(),
                properties.getRedis().getKeyPrefix()));
    }

    @Bean
    @ConditionalOnMissingBean
    public DictQueryService sdpDictQueryService(DictCache cache) {
        return new DictQueryService(cache);
    }

    @Bean
    @ConditionalOnMissingBean
    public DictCacheInvalidator sdpDictCacheInvalidator(DictCache cache) {
        return new DictCacheInvalidator(cache);
    }
}
