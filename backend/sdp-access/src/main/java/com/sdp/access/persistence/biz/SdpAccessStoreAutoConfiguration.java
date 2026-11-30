package com.sdp.access.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 配置了业务库的应用自动有应用、密钥、调用日志三张表的存取对象。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpAccessStoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public AccessTables sdpAccessTables() {
        return AccessTables.DEFAULT;
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcAccessAppStore sdpAccessAppStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            AccessTables tables) {
        return new JdbcAccessAppStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcAccessSecretStore sdpAccessSecretStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            AccessTables tables) {
        return new JdbcAccessSecretStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcAccessCallLogStore sdpAccessCallLogStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            AccessTables tables) {
        return new JdbcAccessCallLogStore(bizJdbcTemplate, bizTransactionTemplate, tables);
    }
}
