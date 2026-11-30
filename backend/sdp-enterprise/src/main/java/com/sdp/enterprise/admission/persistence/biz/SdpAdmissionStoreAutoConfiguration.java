package com.sdp.enterprise.admission.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了业务库的应用自动有准入申请、协议、入驻步骤这三个存取对象。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpAdmissionStoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public AdmissionTables sdpAdmissionTables() {
        return AdmissionTables.DEFAULT;
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcAdmissionStore sdpAdmissionStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            AdmissionTables tables) {
        return new JdbcAdmissionStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcAgreementStore sdpAgreementStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            AdmissionTables tables) {
        return new JdbcAgreementStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcOnboardingStore sdpOnboardingStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            AdmissionTables tables) {
        return new JdbcOnboardingStore(bizJdbcTemplate, tables);
    }
}
