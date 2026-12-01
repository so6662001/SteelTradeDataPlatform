package com.sdp.access.setting.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了业务库的应用自动有上传粒度切换表、规格写法声明表的存取对象。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpUploadSettingStoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public JdbcUploadGrainSwitchStore sdpUploadGrainSwitchStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcUploadGrainSwitchStore(bizJdbcTemplate);
    }

    /** 规格写法声明表的存取对象（T-M2-03 第二步）。 */
    @Bean
    @ConditionalOnMissingBean
    public JdbcSpecWritingStore sdpSpecWritingStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcSpecWritingStore(bizJdbcTemplate);
    }
}
