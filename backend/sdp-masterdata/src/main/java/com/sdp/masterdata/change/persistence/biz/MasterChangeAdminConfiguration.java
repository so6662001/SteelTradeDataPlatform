package com.sdp.masterdata.change.persistence.biz;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import com.sdp.masterdata.category.CategoryChangeService;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.MaterialGradeLookup;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryChangeLogStore;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryStore;
import com.sdp.masterdata.change.ChangeClock;
import com.sdp.masterdata.change.ChangeJson;
import com.sdp.masterdata.change.ChangeOpExecutor;
import com.sdp.masterdata.change.DictVersionService;
import com.sdp.masterdata.change.MasterChangeActivator;
import com.sdp.masterdata.change.MasterChangeAudience;
import com.sdp.masterdata.change.MasterChangeNotifier;
import com.sdp.masterdata.change.MasterChangeScheduler;
import com.sdp.masterdata.change.MasterChangeService;
import com.sdp.masterdata.change.ModuleChangeOpExecutor;
import com.sdp.masterdata.change.ModuleChangeOpExecutor.Services;
import com.sdp.masterdata.change.NormBackfillService;
import com.sdp.masterdata.dimension.DimensionChangeService;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionChangeLogStore;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionStore;
import com.sdp.masterdata.material.MaterialChangeService;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialChangeLogStore;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialStore;
import com.sdp.masterdata.mill.MillChangeService;
import com.sdp.masterdata.mill.QualifiedCategoryLookup;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 主数据变更流程的管理组件：变更单、影响评估、复核、到期生效、归一回补批次。
 * 不是自动配置：只有业务后台用 {@code @Import} 引入，而且要同时引入品类树、统计维度、材质与厂家品牌三个管理配置
 * （这里用它们的变更日志）。要有业务库、雪花标识、审计组件和参数中心。
 *
 * <p>配置项：sdp.masterdata.change.activation.enabled（要不要跑生效任务，默认 true）、
 * sdp.masterdata.change.activation.interval（生效任务的间隔，默认 30 秒）。
 */
@Configuration(proxyBeanMethods = false)
public class MasterChangeAdminConfiguration {

    @Bean
    public ChangeClock sdpMasterChangeClock(ObjectProvider<Clock> clock) {
        return new ChangeClock(clock.getIfUnique(Clock::systemUTC));
    }

    @Bean
    public ChangeJson sdpMasterChangeJson() {
        return new ChangeJson();
    }

    @Bean
    public JdbcMasterChangeStore sdpMasterChangeStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcMasterChangeStore(bizJdbcTemplate);
    }

    @Bean
    public JdbcNormBackfillStore sdpNormBackfillStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcNormBackfillStore(bizJdbcTemplate);
    }

    @Bean
    public NormBackfillService sdpNormBackfillService(JdbcNormBackfillStore store, ObjectProvider<ParamReader> params,
            IdGenerator idGenerator, ChangeClock clock) {
        return new NormBackfillService(store, params::getObject, idGenerator, clock);
    }

    @Bean
    public MasterChangeNotifier sdpMasterChangeNotifier(JdbcMasterChangeStore store, ChangeJson json,
            ObjectProvider<NotificationPublisher> publisher, MasterChangeAudience audience,
            CategoryDirectory categories, ChangeClock clock) {
        return new MasterChangeNotifier(store, json, publisher::getIfAvailable, audience, categories, clock);
    }

    /**
     * 执行器手里的四个改动入口是这里另建的两套（正式的、试做的），和应用里登记的那一套用同样的表、同样的规则，
     * 只是留痕和发事件的时机跟着整张变更单走。
     */
    @Bean
    public ChangeOpExecutor sdpMasterChangeOpExecutor(JdbcCategoryStore categoryStore,
            JdbcCategoryChangeLogStore categoryLogs, ObjectProvider<MaterialGradeLookup> materials,
            CategoryDirectory categories, JdbcDimensionStore dimensionStore,
            JdbcDimensionChangeLogStore dimensionLogs, ObjectProvider<ParamReader> params,
            JdbcMaterialStore materialStore, JdbcMaterialChangeLogStore materialLogs, JdbcMillStore millStore,
            QualifiedCategoryLookup qualifications,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            IdGenerator idGenerator, AuditLogger auditLogger, ApplicationEventPublisher events, ChangeJson json) {
        Supplier<BigDecimal> tolerance = () -> params.getObject().snapshot()
                .decimal(PlatformParams.INGEST_OUTER_DIAMETER_TOLERANCE_MM);
        ModuleChangeOpExecutor.ServiceFactory factory = (audit, publisher) -> new Services(
                new CategoryChangeService(categoryStore, categoryLogs,
                        codes -> materials.getIfAvailable(MaterialGradeLookup::acceptAll).unknown(codes),
                        bizTransactionTemplate, idGenerator, audit, publisher),
                new DimensionChangeService(categories, dimensionStore, dimensionLogs, tolerance,
                        bizTransactionTemplate, idGenerator, audit, publisher),
                new MaterialChangeService(materialStore, materialLogs, bizTransactionTemplate, idGenerator, audit,
                        publisher),
                new MillChangeService(millStore, materialLogs, categories, qualifications, bizTransactionTemplate,
                        idGenerator, audit, publisher));
        return new ModuleChangeOpExecutor(factory, auditLogger, events, categories, dimensionLogs, json);
    }

    @Bean
    public MasterChangeService sdpMasterChangeService(JdbcMasterChangeStore store, ChangeJson json,
            ChangeOpExecutor executor, CategoryDirectory categories, MasterChangeAudience audience,
            ObjectProvider<ParamReader> params, NormBackfillService backfill, MasterChangeNotifier notifier,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            IdGenerator idGenerator, AuditLogger auditLogger, ChangeClock clock) {
        return new MasterChangeService(store, json, executor, categories, audience, params::getObject, backfill,
                notifier, bizTransactionTemplate, idGenerator, auditLogger, clock);
    }

    @Bean
    public MasterChangeActivator sdpMasterChangeActivator(JdbcMasterChangeStore store, ChangeJson json,
            ChangeOpExecutor executor, NormBackfillService backfill, DictVersionService dictVersions,
            MasterChangeNotifier notifier,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            AuditLogger auditLogger, ChangeClock clock) {
        return new MasterChangeActivator(store, json, executor, backfill, dictVersions, notifier,
                bizTransactionTemplate, auditLogger, clock);
    }

    @Bean
    @ConditionalOnProperty(name = "sdp.masterdata.change.activation.enabled", havingValue = "true",
            matchIfMissing = true)
    public MasterChangeScheduler sdpMasterChangeScheduler(MasterChangeActivator activator,
            MasterChangeNotifier notifier, Environment environment) {
        return new MasterChangeScheduler(activator, notifier, environment.getProperty(
                "sdp.masterdata.change.activation.interval", Duration.class, MasterChangeScheduler.DEFAULT_INTERVAL));
    }
}
