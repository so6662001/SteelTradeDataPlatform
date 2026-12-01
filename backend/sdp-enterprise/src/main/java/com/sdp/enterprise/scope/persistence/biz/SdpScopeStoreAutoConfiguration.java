package com.sdp.enterprise.scope.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了业务库的应用自动有可见范围变更的两个存取对象。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpScopeStoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ScopeTables sdpScopeTables() {
        return ScopeTables.DEFAULT;
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcScopeChangeStore sdpScopeChangeStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            ScopeTables tables) {
        return new JdbcScopeChangeStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcScopeOutRequestStore sdpScopeOutRequestStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate, ScopeTables tables) {
        return new JdbcScopeOutRequestStore(bizJdbcTemplate, tables);
    }
}
