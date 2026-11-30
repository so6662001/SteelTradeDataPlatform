package com.sdp.app.biz.category;

import com.sdp.masterdata.category.persistence.biz.CategoryAdminConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * 运营后台“全品类主数据工作台”里品类树要用的管理组件（页面查询、变更的校验和生效、变更日志）。
 * 主数据模块里它们不是自动配置，只有业务后台在这里引入；查询入口 CategoryDirectory 是主数据模块自动配置的。
 */
@Configuration(proxyBeanMethods = false)
@Import(CategoryAdminConfiguration.class)
public class CategoryApiConfiguration {
}
