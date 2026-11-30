package com.sdp.params.disclosure.persistence.biz;

import com.sdp.common.datasource.SdpDataSources;
import com.sdp.params.ParamAppConditions;
import com.sdp.params.disclosure.DisclosureGranularityStore;
import com.sdp.params.disclosure.DisclosureParamBeans;
import com.sdp.params.persistence.biz.SdpParamsStoreAutoConfiguration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 披露粒度两张表的存取装在哪个应用里，跟着数据库账号的权限走：现在只有业务后台（整库读写）和聚合服务（整库只读）
 * 的账号读得到 disclosure_granularity，所以只在这两个应用里装。以后哪个应用要读，先给它的账号加表级只读授权，
 * 再把它加进这里的条件（见 backend/README.md“披露参数与分品类披露粒度”）。
 */
@AutoConfiguration(after = SdpParamsStoreAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
@Conditional(ParamAppConditions.OnRuleReadingApp.class)
public class SdpDisclosureParamsStoreAutoConfiguration {

    @Bean(DisclosureParamBeans.GRANULARITY_STORE)
    @ConditionalOnMissingBean(name = DisclosureParamBeans.GRANULARITY_STORE)
    public DisclosureGranularityStore disclosureGranularityStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcDisclosureGranularityStore(bizJdbcTemplate);
    }
}
