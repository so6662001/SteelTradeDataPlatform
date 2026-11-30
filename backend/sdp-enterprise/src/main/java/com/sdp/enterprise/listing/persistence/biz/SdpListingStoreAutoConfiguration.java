package com.sdp.enterprise.listing.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了业务库的应用自动有上架的五个存取对象。建存取对象不读库；哪个应用真的去读哪张表，跟着数据库账号的授权走
 * （匿名编号、申报核对两张表只有业务后台的账号能读写）。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpListingStoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ListingTables sdpListingTables() {
        return ListingTables.DEFAULT;
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcListingStore sdpListingStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate,
            ListingTables tables) {
        return new JdbcListingStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcDeclarationStore sdpListingDeclarationStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate, ListingTables tables) {
        return new JdbcDeclarationStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcScaleBandStore sdpListingScaleBandStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate, ListingTables tables) {
        return new JdbcScaleBandStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcAnonymousCodeStore sdpListingAnonymousCodeStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate, ListingTables tables) {
        return new JdbcAnonymousCodeStore(bizJdbcTemplate, tables);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcDeclarationCheckStore sdpListingDeclarationCheckStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate, ListingTables tables) {
        return new JdbcDeclarationCheckStore(bizJdbcTemplate, tables);
    }
}
