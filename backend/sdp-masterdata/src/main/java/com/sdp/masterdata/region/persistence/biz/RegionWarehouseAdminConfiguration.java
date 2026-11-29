package com.sdp.masterdata.region.persistence.biz;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.region.RegionAdminService;
import com.sdp.masterdata.region.RegionSyncService;
import com.sdp.masterdata.region.RegionWarehouseEventLogger;
import com.sdp.masterdata.region.WarehouseAdminService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 地区与标准仓库的管理组件：行政区划同步、标准仓库的新增、修改、合并、变更日志。
 * 不是自动配置：只有业务后台（运营后台的接口在那里）用 {@code @Import} 引入，别的应用里没有这些组件。
 * 要有业务库、雪花标识和审计组件。
 */
@Configuration(proxyBeanMethods = false)
public class RegionWarehouseAdminConfiguration {

    @Bean
    public JdbcRegionSyncStore sdpRegionSyncStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcRegionSyncStore(bizJdbcTemplate);
    }

    @Bean
    public JdbcRegionChangeLogStore sdpRegionChangeLogStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcRegionChangeLogStore(bizJdbcTemplate);
    }

    @Bean
    public RegionAdminService sdpRegionAdminService(JdbcRegionStore regions, JdbcRegionSyncStore syncs,
            JdbcWarehouseStore warehouses, JdbcRegionChangeLogStore changeLogs) {
        return new RegionAdminService(regions, syncs, warehouses, changeLogs);
    }

    @Bean
    public RegionSyncService sdpRegionSyncService(JdbcRegionStore regions, JdbcRegionSyncStore syncs,
            JdbcWarehouseStore warehouses, JdbcRegionChangeLogStore changeLogs,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            IdGenerator idGenerator, AuditLogger auditLogger, ApplicationEventPublisher events) {
        return new RegionSyncService(regions, syncs, warehouses, changeLogs, bizTransactionTemplate, idGenerator,
                auditLogger, events);
    }

    @Bean
    public WarehouseAdminService sdpWarehouseAdminService(JdbcWarehouseStore warehouses, JdbcRegionStore regions,
            JdbcRegionChangeLogStore changeLogs,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            IdGenerator idGenerator, AuditLogger auditLogger, ApplicationEventPublisher events) {
        return new WarehouseAdminService(warehouses, regions, changeLogs, bizTransactionTemplate, idGenerator,
                auditLogger, events);
    }

    @Bean
    public RegionWarehouseEventLogger sdpRegionWarehouseEventLogger() {
        return new RegionWarehouseEventLogger();
    }
}
