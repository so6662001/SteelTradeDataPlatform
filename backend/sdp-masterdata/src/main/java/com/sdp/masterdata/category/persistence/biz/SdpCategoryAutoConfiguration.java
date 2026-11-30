package com.sdp.masterdata.category.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.DefaultCategoryDirectory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 引用了主数据模块、配置了业务库的应用自动有品类树的查询入口 {@link CategoryDirectory}。只是登记组件，启动时不查库。
 *
 * <p>业务后台以外的应用要真的去读，还要先给它的数据库账号表级只读授权（见 backend/README.md“品类树、品名与计量”）。
 * 管理用的组件（页面查询、变更的校验和生效）不在这里，由业务后台自己引入 {@link CategoryAdminConfiguration}。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpCategoryAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public JdbcCategoryStore sdpCategoryStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcCategoryStore(bizJdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean(CategoryDirectory.class)
    public DefaultCategoryDirectory sdpCategoryDirectory(JdbcCategoryStore categoryStore) {
        return new DefaultCategoryDirectory(categoryStore);
    }
}
