package com.sdp.masterdata.region.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.masterdata.region.DefaultWarehouseDirectory;
import com.sdp.masterdata.region.RegionDirectory;
import com.sdp.masterdata.region.WarehouseDirectory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 引用了主数据模块、配置了业务库的应用自动有行政区划和标准仓库的查询入口：
 * {@link RegionDirectory}、{@link WarehouseDirectory}。只是登记组件，启动时不查库。
 *
 * <p>业务后台以外的应用要真的去读，还要先给它的数据库账号表级只读授权（见 backend/README.md“地区与标准仓库”）。
 * 管理用的组件（同步、新增、修改、合并）不在这里，由业务后台自己引入 {@link RegionWarehouseAdminConfiguration}。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpRegionAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(RegionDirectory.class)
    public JdbcRegionStore sdpRegionStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcRegionStore(bizJdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcWarehouseStore sdpWarehouseStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcWarehouseStore(bizJdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean(WarehouseDirectory.class)
    public DefaultWarehouseDirectory sdpWarehouseDirectory(JdbcWarehouseStore warehouseStore) {
        return new DefaultWarehouseDirectory(warehouseStore);
    }
}
