package com.sdp.common.datasource;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * 交易库的多数据源。各应用引入 sdp-common 就生效，按 sdp.datasource.* 的配置登记数据源，见 {@link SdpDataSourceRegistrar}。
 *
 * <p>排在框架自带的数据源、事务、健康检查的自动配置之前：这样框架知道已经有数据源了，
 * 不再自己建一个；健康检查（/actuator/health）也会把每个库的连通性算进去。
 */
@AutoConfiguration(beforeName = {
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration",
        "org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration",
        "org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration",
        "org.springframework.boot.actuate.autoconfigure.jdbc.DataSourceHealthContributorAutoConfiguration"})
@EnableTransactionManagement
@Import(SdpDataSourceRegistrar.class)
public class SdpDataSourceAutoConfiguration {
}
