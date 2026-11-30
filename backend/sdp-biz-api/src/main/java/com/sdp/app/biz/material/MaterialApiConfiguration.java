package com.sdp.app.biz.material;

import com.sdp.masterdata.material.persistence.biz.MaterialAdminConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * 运营后台“全品类主数据工作台”里材质牌号、生产厂家与品牌要用的管理组件（页面查询、变更的校验和生效、变更日志）。
 * 主数据模块里它们不是自动配置，只有业务后台在这里引入；查询入口 MaterialDictionary、BrandDictionary 是主数据模块自动配置的。
 */
@Configuration(proxyBeanMethods = false)
@Import(MaterialAdminConfiguration.class)
public class MaterialApiConfiguration {
}
