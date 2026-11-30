package com.sdp.masterdata.dimension.persistence.biz;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.params.ParamReader;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.dimension.DimensionAdminService;
import com.sdp.masterdata.dimension.DimensionChangeService;
import com.sdp.masterdata.dimension.DimensionDirectory;
import com.sdp.masterdata.dimension.DimensionEventLogger;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 统计维度、分段与取值表的管理组件：页面查询、变更的校验和生效、变更日志。
 * 不是自动配置：只有业务后台（运营后台的接口和主数据变更流程在那里）用 {@code @Import} 引入，别的应用里没有这些组件。
 * 要有业务库、雪花标识、审计组件和参数中心。
 */
@Configuration(proxyBeanMethods = false)
public class DimensionAdminConfiguration {

    @Bean
    public JdbcDimensionChangeLogStore sdpDimensionChangeLogStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcDimensionChangeLogStore(bizJdbcTemplate);
    }

    @Bean
    public DimensionAdminService sdpDimensionAdminService(CategoryDirectory categories, DimensionDirectory directory,
            JdbcDimensionStore store, JdbcDimensionChangeLogStore changeLogs, ObjectProvider<ParamReader> params) {
        return new DimensionAdminService(categories, directory, store, changeLogs,
                SdpDimensionAutoConfiguration.toleranceFrom(params));
    }

    @Bean
    public DimensionChangeService sdpDimensionChangeService(CategoryDirectory categories, JdbcDimensionStore store,
            JdbcDimensionChangeLogStore changeLogs, ObjectProvider<ParamReader> params,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            IdGenerator idGenerator, AuditLogger auditLogger, ApplicationEventPublisher events) {
        return new DimensionChangeService(categories, store, changeLogs,
                SdpDimensionAutoConfiguration.toleranceFrom(params), bizTransactionTemplate, idGenerator,
                auditLogger, events);
    }

    @Bean
    public DimensionEventLogger sdpDimensionEventLogger() {
        return new DimensionEventLogger();
    }
}
