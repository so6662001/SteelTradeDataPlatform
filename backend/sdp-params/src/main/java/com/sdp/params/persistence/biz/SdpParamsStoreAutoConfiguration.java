package com.sdp.params.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.params.ParamAppConditions;
import com.sdp.params.ParamBeans;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamEffectiveStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了业务库的应用自动有参数表的存取组件。哪个应用有哪一个，跟着数据库账号的权限走：
 * param_effective 六个应用都读得到；param_rule_effective 只有业务后台和聚合服务读得到；
 * param_change 只有业务后台读写。读不到的表不装对应的组件，免得装上了一用就报没有权限。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpParamsStoreAutoConfiguration {

    @Bean(ParamBeans.PLATFORM_EFFECTIVE_STORE)
    @ConditionalOnMissingBean(name = ParamBeans.PLATFORM_EFFECTIVE_STORE)
    public ParamEffectiveStore paramEffectiveStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcParamEffectiveStore(bizJdbcTemplate);
    }

    @Bean(ParamBeans.RULE_EFFECTIVE_STORE)
    @Conditional(ParamAppConditions.OnRuleReadingApp.class)
    @ConditionalOnMissingBean(name = ParamBeans.RULE_EFFECTIVE_STORE)
    public ParamEffectiveStore paramRuleEffectiveStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return JdbcParamEffectiveStore.forRules(bizJdbcTemplate);
    }

    @Bean
    @Conditional(ParamAppConditions.OnBizApi.class)
    @ConditionalOnMissingBean(ParamChangeStore.class)
    public ParamChangeStore paramChangeStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcParamChangeStore(bizJdbcTemplate);
    }
}
