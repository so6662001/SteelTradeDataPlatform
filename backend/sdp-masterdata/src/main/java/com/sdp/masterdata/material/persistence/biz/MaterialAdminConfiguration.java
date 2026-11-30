package com.sdp.masterdata.material.persistence.biz;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryStore;
import com.sdp.masterdata.material.DefaultMaterialDictionary;
import com.sdp.masterdata.material.MaterialAdminService;
import com.sdp.masterdata.material.MaterialChangeService;
import com.sdp.masterdata.material.MaterialEventLogger;
import com.sdp.masterdata.mill.BrandDictionary;
import com.sdp.masterdata.mill.MillAdminService;
import com.sdp.masterdata.mill.MillChangeService;
import com.sdp.masterdata.mill.QualifiedCategoryLookup;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 材质牌号、生产厂家与品牌的管理组件：页面查询、变更的校验和生效、变更日志。
 * 不是自动配置：只有业务后台（运营后台的接口和主数据变更流程在那里）用 {@code @Import} 引入，别的应用里没有这些组件。
 * 要有业务库、雪花标识和审计组件。
 */
@Configuration(proxyBeanMethods = false)
public class MaterialAdminConfiguration {

    @Bean
    public JdbcMaterialChangeLogStore sdpMaterialChangeLogStore(
            @Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcMaterialChangeLogStore(bizJdbcTemplate);
    }

    @Bean
    public MaterialAdminService sdpMaterialAdminService(DefaultMaterialDictionary dictionary, JdbcMaterialStore store,
            JdbcCategoryStore categoryStore, JdbcMaterialChangeLogStore changeLogs) {
        return new MaterialAdminService(dictionary, store, categoryStore, changeLogs);
    }

    @Bean
    public MaterialChangeService sdpMaterialChangeService(JdbcMaterialStore store,
            JdbcMaterialChangeLogStore changeLogs,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            IdGenerator idGenerator, AuditLogger auditLogger, ApplicationEventPublisher events) {
        return new MaterialChangeService(store, changeLogs, bizTransactionTemplate, idGenerator, auditLogger, events);
    }

    @Bean
    public MillAdminService sdpMillAdminService(BrandDictionary dictionary) {
        return new MillAdminService(dictionary);
    }

    @Bean
    public MillChangeService sdpMillChangeService(JdbcMillStore store, JdbcMaterialChangeLogStore changeLogs,
            CategoryDirectory categories, QualifiedCategoryLookup qualifications,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            IdGenerator idGenerator, AuditLogger auditLogger, ApplicationEventPublisher events) {
        return new MillChangeService(store, changeLogs, categories, qualifications, bizTransactionTemplate,
                idGenerator, auditLogger, events);
    }

    @Bean
    public MaterialEventLogger sdpMaterialEventLogger() {
        return new MaterialEventLogger();
    }
}
