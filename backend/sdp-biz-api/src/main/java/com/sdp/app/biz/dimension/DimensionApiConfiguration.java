package com.sdp.app.biz.dimension;

import com.sdp.masterdata.dimension.persistence.biz.DimensionAdminConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * 运营后台“全品类主数据工作台”里统计维度、分段、取值表和规格归一要用的管理组件（页面查询、变更的校验和生效、变更日志）。
 * 主数据模块里它们不是自动配置，只有业务后台在这里引入；查询入口 DimensionDirectory 是主数据模块自动配置的。
 */
@Configuration(proxyBeanMethods = false)
@Import(DimensionAdminConfiguration.class)
public class DimensionApiConfiguration {
}
