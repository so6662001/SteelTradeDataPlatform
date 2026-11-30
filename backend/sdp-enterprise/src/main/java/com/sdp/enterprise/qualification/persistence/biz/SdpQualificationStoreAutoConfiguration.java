package com.sdp.enterprise.qualification.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了业务库的应用自动有厂家资格、资格申请、材料清单这三个存取对象。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpQualificationStoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public QualificationTables sdpQualificationTables() {
        return QualificationTables.DEFAULT;
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcQualificationStore sdpQualificationStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate, QualificationTables tables) {
        return new JdbcQualificationStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcQualificationApplicationStore sdpQualificationApplicationStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate, QualificationTables tables) {
        return new JdbcQualificationApplicationStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcMaterialItemStore sdpQualificationMaterialItemStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate, QualificationTables tables) {
        return new JdbcMaterialItemStore(bizJdbcTemplate, tables);
    }
}
