package com.sdp.common.auth.persistence.biz;

import com.sdp.common.auth.ActivePortalStore;
import com.sdp.common.app.ConditionalOnPageApp;
import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 有页面接口、配置了业务库的应用自动有一个 {@link ActivePortalStore}。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnPageApp
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpAuthPersistenceAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(ActivePortalStore.class)
    public JdbcActivePortalStore sdpActivePortalStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcActivePortalStore(bizJdbcTemplate);
    }
}
