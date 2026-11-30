package com.sdp.enterprise.ops.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了业务库的应用自动有限流配额、状态变更记录这两个存取对象。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpEnterpriseOpsStoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public EnterpriseOpsTables sdpEnterpriseOpsTables() {
        return EnterpriseOpsTables.DEFAULT;
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcIngestQuotaStore sdpIngestQuotaStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            EnterpriseOpsTables tables) {
        return new JdbcIngestQuotaStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcStatusChangeStore sdpStatusChangeStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            EnterpriseOpsTables tables) {
        return new JdbcStatusChangeStore(bizJdbcTemplate, tables);
    }
}
