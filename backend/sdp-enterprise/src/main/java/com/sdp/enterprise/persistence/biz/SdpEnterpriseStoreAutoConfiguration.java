package com.sdp.enterprise.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.enterprise.status.SectorStatusEventStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了业务库的应用自动有企业档案、板块状态、状态变更事件、购买主体这几个存取对象。
 * 其中 {@link JdbcSectorStatusStore} 同时是只读的 SectorStatusReader。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpEnterpriseStoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public EnterpriseTables sdpEnterpriseTables() {
        return EnterpriseTables.DEFAULT;
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcEnterpriseStore sdpEnterpriseStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            EnterpriseTables tables) {
        return new JdbcEnterpriseStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcSectorStatusStore sdpSectorStatusStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            EnterpriseTables tables) {
        return new JdbcSectorStatusStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean(SectorStatusEventStore.class)
    public JdbcSectorStatusEventStore sdpSectorStatusEventStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate, EnterpriseTables tables) {
        return new JdbcSectorStatusEventStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcBuyerStore sdpBuyerStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            EnterpriseTables tables) {
        return new JdbcBuyerStore(bizJdbcTemplate, tables);
    }
}
