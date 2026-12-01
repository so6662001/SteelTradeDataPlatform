package com.sdp.enterprise.scope;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.SdpEnterpriseAutoConfiguration;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.qualification.QualificationCategoryLookup;
import com.sdp.enterprise.qualification.QualificationChangeApplications;
import com.sdp.enterprise.qualification.QualificationNotifier;
import com.sdp.enterprise.qualification.QualificationReviewService;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.SdpQualificationAutoConfiguration;
import com.sdp.enterprise.qualification.persistence.biz.JdbcMaterialItemStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeOutRequestStore;
import com.sdp.enterprise.scope.persistence.biz.SdpScopeStoreAutoConfiguration;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 配置了业务库、有厂家资格认证的应用自动有可见范围变更的服务。
 *
 * <ul>
 *   <li>资格审核的结论接到变更单上（{@link ScopeChangeQualificationBridge}）：有业务库就有，应用里有资格审核的服务就接上。
 *       不要求有审计：只要应用能审“资格变更”的申请，变更单就一定跟着走，不会出现申请通过了而变更单停在原地。</li>
 *   <li>变更单的各个操作、到生效日执行：还要有审计（每个改动都要留痕）和购买主体的查询。</li>
 * </ul>
 *
 * <p>受影响的内容（{@link ScopeImpactLookup}）、品类有效池（{@link CategoryPoolLookup}）现在没有模块能回答，
 * 应用里没有别的实现时用“没有来源”。应用里没有通知组件时通知只写日志。
 * 到生效日执行默认不跑，配了 sdp.enterprise.scope.execute-interval 才跑。
 */
@AutoConfiguration(after = {SdpScopeStoreAutoConfiguration.class, SdpQualificationAutoConfiguration.class,
        SdpEnterpriseAutoConfiguration.class},
        afterName = {"com.sdp.audit.SdpAuditAutoConfiguration", "com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration",
                "com.sdp.notify.persistence.biz.SdpNotifyAutoConfiguration"})
@ConditionalOnBean({JdbcScopeChangeStore.class, JdbcQualificationStore.class})
@EnableConfigurationProperties(ScopeChangeProperties.class)
public class SdpScopeAutoConfiguration {

    private static final Clock CLOCK = Clock.system(EnterpriseTime.ZONE);

    @Bean
    @ConditionalOnMissingBean(ScopeImpactLookup.class)
    public ScopeImpactLookup sdpScopeImpactLookup() {
        return ScopeImpactLookup.UNAVAILABLE;
    }

    @Bean
    @ConditionalOnMissingBean(CategoryPoolLookup.class)
    public CategoryPoolLookup sdpCategoryPoolLookup() {
        return CategoryPoolLookup.UNAVAILABLE;
    }

    @Bean
    @ConditionalOnMissingBean
    public ScopeChangeNotifier sdpScopeChangeNotifier(ObjectProvider<NotificationPublisher> publisher) {
        return new ScopeChangeNotifier(publisher.getIfAvailable());
    }

    /** 把资格审核的结论接到变更单上。应用里没有资格审核的服务（只有厂家端的申请）时只是建出来，没有人调。 */
    @Bean
    @ConditionalOnMissingBean
    public ScopeChangeQualificationBridge sdpScopeChangeQualificationBridge(JdbcScopeChangeStore changes,
            ScopeChangeNotifier notifier, IdGenerator idGenerator, ObjectProvider<QualificationReviewService> reviews) {
        ScopeChangeQualificationBridge bridge = new ScopeChangeQualificationBridge(changes, notifier, idGenerator);
        reviews.ifAvailable(service -> service.setChangeReviewHook(bridge));
        return bridge;
    }

    @Bean
    @ConditionalOnMissingBean
    public QualificationChangeApplications sdpQualificationChangeApplications(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, JdbcMaterialItemStore items,
            QualificationCategoryLookup categories, QualificationNotifier notifier, IdGenerator idGenerator) {
        return new QualificationChangeApplications(qualifications, applications, items, categories, notifier,
                idGenerator);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public ScopeChangeExecutor sdpScopeChangeExecutor(JdbcScopeChangeStore changes,
            JdbcQualificationStore qualifications, QualificationScopeQueries scope, ScopeChangeNotifier notifier,
            IdGenerator idGenerator, AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            ApplicationEventPublisher events) {
        ScopeChangeExecutor executor = new ScopeChangeExecutor(changes, qualifications, scope, notifier, idGenerator,
                auditLogger, bizTransactionTemplate, CLOCK);
        executor.setPublisher(events::publishEvent);
        return executor;
    }

    /** 到生效日执行的定时器。间隔是 0（默认）时这个应用不跑。 */
    @Bean
    @ConditionalOnBean(ScopeChangeExecutor.class)
    @ConditionalOnMissingBean
    public ScopeChangeExecuteScheduler sdpScopeChangeExecuteScheduler(ScopeChangeExecutor executor,
            ScopeChangeProperties properties) {
        return new ScopeChangeExecuteScheduler(executor, properties.getExecuteInterval());
    }

    @Bean
    @ConditionalOnBean({ScopeChangeExecutor.class, BuyerQueries.class})
    @ConditionalOnMissingBean
    public ScopeChangeService sdpScopeChangeService(JdbcScopeChangeStore changes,
            JdbcQualificationStore qualifications, QualificationChangeApplications changeApplications,
            QualificationCategoryLookup categories, BuyerQueries buyers, ScopeImpactLookup impacts,
            ScopeChangeNotifier notifier, ScopeChangeExecutor executor, IdGenerator idGenerator,
            AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new ScopeChangeService(changes, qualifications, changeApplications, categories, buyers, impacts,
                notifier, executor, idGenerator, auditLogger, bizTransactionTemplate, CLOCK);
    }

    @Bean
    @ConditionalOnBean(BuyerQueries.class)
    @ConditionalOnMissingBean
    public ScopeChangeQueries sdpScopeChangeQueries(JdbcScopeChangeStore changes,
            JdbcScopeOutRequestStore outRequests, JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, QualificationCategoryLookup categories,
            BuyerQueries buyers, CategoryPoolLookup pools, ScopeChangeProperties properties) {
        return new ScopeChangeQueries(changes, outRequests, qualifications, applications, categories, buyers, pools,
                properties, CLOCK);
    }

    @Bean
    @ConditionalOnMissingBean
    public ScopeOutOfScopeRecorder sdpScopeOutOfScopeRecorder(JdbcScopeOutRequestStore outRequests,
            ScopeChangeNotifier notifier,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new ScopeOutOfScopeRecorder(outRequests, notifier, bizTransactionTemplate, CLOCK);
    }
}
