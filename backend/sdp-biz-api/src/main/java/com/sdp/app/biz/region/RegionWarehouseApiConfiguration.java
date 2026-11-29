package com.sdp.app.biz.region;

import com.sdp.masterdata.region.persistence.biz.RegionWarehouseAdminConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * 运营后台“地区与仓库”要用的管理组件（同步、新增、修改、合并）。主数据模块里它们不是自动配置，
 * 只有业务后台在这里引入；查询入口（RegionDirectory、WarehouseDirectory）是主数据模块自动配置的。
 */
@Configuration(proxyBeanMethods = false)
@Import(RegionWarehouseAdminConfiguration.class)
public class RegionWarehouseApiConfiguration {
}
