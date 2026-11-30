package com.sdp.masterdata.category.persistence.biz;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.CategoryAdminService;
import com.sdp.masterdata.category.CategoryChangeService;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryEventLogger;
import com.sdp.masterdata.category.MaterialGradeLookup;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 品类树的管理组件：页面查询、变更的校验和生效、变更日志。
 * 不是自动配置：只有业务后台（运营后台的接口和主数据变更流程在那里）用 {@code @Import} 引入，别的应用里没有这些组件。
 * 要有业务库、雪花标识和审计组件。
 */
@Configuration(proxyBeanMethods = false)
public class CategoryAdminConfiguration {

    @Bean
    public JdbcCategoryChangeLogStore sdpCategoryChangeLogStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcCategoryChangeLogStore(bizJdbcTemplate);
    }

    @Bean
    public CategoryAdminService sdpCategoryAdminService(CategoryDirectory directory, JdbcCategoryStore store,
            JdbcCategoryChangeLogStore changeLogs) {
        return new CategoryAdminService(directory, store, changeLogs);
    }

    /**
     * 材质字典（T-M1-03）登记了 {@link MaterialGradeLookup} 的组件就用它核对牌号；还没有的时候不核对。
     */
    @Bean
    public CategoryChangeService sdpCategoryChangeService(JdbcCategoryStore store,
            JdbcCategoryChangeLogStore changeLogs, ObjectProvider<MaterialGradeLookup> materials,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            IdGenerator idGenerator, AuditLogger auditLogger, ApplicationEventPublisher events) {
        return new CategoryChangeService(store, changeLogs,
                codes -> materials.getIfAvailable(MaterialGradeLookup::acceptAll).unknown(codes),
                bizTransactionTemplate, idGenerator,
                auditLogger, events);
    }

    @Bean
    public CategoryEventLogger sdpCategoryEventLogger() {
        return new CategoryEventLogger();
    }
}
