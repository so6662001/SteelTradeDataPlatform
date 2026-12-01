package com.sdp.app.gateway.persistence.biz;

import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 网关自己读业务库的对象的装配。放在这个包里，是因为访问数据库的类型只许出现在 persistence.库名 的包里。
 */
@Configuration(proxyBeanMethods = false)
public class GatewayBizStoreConfiguration {

    @Bean
    JdbcEnterpriseGateStore gatewayEnterpriseGateStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcEnterpriseGateStore(bizJdbcTemplate);
    }
}
