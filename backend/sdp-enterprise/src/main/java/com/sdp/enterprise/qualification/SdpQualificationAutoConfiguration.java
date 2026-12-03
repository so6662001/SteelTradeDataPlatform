package com.sdp.enterprise.qualification;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.SdpEnterpriseAutoConfiguration;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.qualification.persistence.biz.JdbcMaterialItemStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.enterprise.qualification.persistence.biz.SdpQualificationStoreAutoConfiguration;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import com.sdp.ports.storage.ObjectStoragePort;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
 * 配置了业务库的应用自动有厂家资格认证的服务。
 *
 * <ul>
 *   <li>只读入口 {@link QualificationScopeQueries}（有效的资格大类、有没有有效的资格）：有业务库就有。</li>
 *   <li>厂家自己的申请、材料清单的配置、到期检查：还要有审计（每个改动都要留痕）。</li>
 *   <li>运营的审核：还要有企业档案的服务（复核通过时给企业建上游档案和购买主体）。</li>
 * </ul>
 *
 * <p>品类树没有接进来（应用里没有别的 {@link QualificationCategoryLookup}）时，大类和品名用
 * {@link InMemoryQualificationCategoryLookup#prototypeCatalog()} 的固定清单。应用里没有别的
 * {@link QualificationGroupLookup} 时：有购买主体的查询就按购买主体和集团归并算成员，没有就只算企业自己。
 * 应用里没有通知组件时通知只写日志。到期检查默认不跑，配了 sdp.enterprise.qualification.expiry-check-interval 才跑。
 */
@AutoConfiguration(after = {SdpQualificationStoreAutoConfiguration.class, SdpEnterpriseAutoConfiguration.class},
        afterName = {"com.sdp.audit.SdpAuditAutoConfiguration", "com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration",
                "com.sdp.ports.config.SdpPortsAutoConfiguration", "com.sdp.notify.persistence.biz.SdpNotifyAutoConfiguration"})
@ConditionalOnBean(JdbcQualificationStore.class)
@EnableConfigurationProperties(QualificationProperties.class)
public class SdpQualificationAutoConfiguration {

    private static final Clock CLOCK = Clock.system(EnterpriseTime.ZONE);

    /** 品类树接进来以前的大类和品名清单；应用里有了别的 QualificationCategoryLookup 就不再有这一个。 */
    @Bean
    @ConditionalOnMissingBean(QualificationCategoryLookup.class)
    public QualificationCategoryLookup sdpQualificationCategoryLookup() {
        return InMemoryQualificationCategoryLookup.prototypeCatalog();
    }

    @Bean
    @ConditionalOnMissingBean(QualificationGroupLookup.class)
    public QualificationGroupLookup sdpQualificationGroupLookup(ObjectProvider<BuyerQueries> buyers) {
        BuyerQueries queries = buyers.getIfAvailable();
        return queries == null ? new OwnEnterpriseGroupLookup() : new BuyerGroupLookup(queries);
    }

    @Bean
    @ConditionalOnMissingBean
    public QualificationScopeQueries sdpQualificationScopeQueries(JdbcQualificationStore qualifications,
            QualificationGroupLookup groups) {
        return new QualificationScopeQueries(qualifications, groups, CLOCK);
    }

    @Bean
    @ConditionalOnMissingBean
    public QualificationNotifier sdpQualificationNotifier(ObjectProvider<NotificationPublisher> publisher) {
        return new QualificationNotifier(publisher.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public QualificationReader sdpQualificationReader(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, QualificationCategoryLookup categories,
            QualificationProperties properties) {
        return new QualificationReader(qualifications, applications, categories, properties);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public QualificationApplicationService sdpQualificationApplicationService(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, JdbcMaterialItemStore items,
            QualificationCategoryLookup categories, QualificationReader reader, QualificationNotifier notifier,
            ObjectProvider<EnterpriseCertificationPort> certification, ObjectProvider<ObjectStoragePort> storage,
            QualificationProperties properties, IdGenerator idGenerator, AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new QualificationApplicationService(qualifications, applications, items, categories, reader, notifier,
                () -> Optional.ofNullable(certification.getIfAvailable()),
                () -> Optional.ofNullable(storage.getIfAvailable()), properties, idGenerator, auditLogger,
                bizTransactionTemplate, CLOCK);
    }

    @Bean
    @ConditionalOnBean({AuditLogger.class, EnterpriseProfileService.class})
    @ConditionalOnMissingBean
    public QualificationReviewService sdpQualificationReviewService(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, JdbcMaterialItemStore items,
            QualificationCategoryLookup categories, QualificationReader reader, QualificationNotifier notifier,
            EnterpriseProfileService profiles, ObjectProvider<EnterpriseCertificationPort> certification,
            ObjectProvider<ObjectStoragePort> storage, QualificationProperties properties, IdGenerator idGenerator,
            AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            ApplicationEventPublisher events) {
        QualificationReviewService reviews = new QualificationReviewService(qualifications, applications, items,
                categories, reader, notifier, profiles, () -> Optional.ofNullable(certification.getIfAvailable()),
                () -> Optional.ofNullable(storage.getIfAvailable()), properties, idGenerator, auditLogger,
                bizTransactionTemplate, CLOCK);
        reviews.setApprovedPublisher(events::publishEvent);
        return reviews;
    }

    @Bean
    @ConditionalOnMissingBean
    public QualificationStatistics sdpQualificationStatistics(JdbcQualificationStore qualifications,
            JdbcQualificationApplicationStore applications, QualificationCategoryLookup categories,
            QualificationGroupLookup groups, QualificationProperties properties) {
        return new QualificationStatistics(qualifications, applications, categories, groups, properties, CLOCK);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public QualificationChecklistService sdpQualificationChecklistService(JdbcMaterialItemStore items,
            IdGenerator idGenerator, AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new QualificationChecklistService(items, idGenerator, auditLogger, bizTransactionTemplate, CLOCK);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public QualificationExpiryJob sdpQualificationExpiryJob(JdbcQualificationStore qualifications,
            QualificationNotifier notifier, QualificationProperties properties, IdGenerator idGenerator,
            AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new QualificationExpiryJob(qualifications, notifier, properties, idGenerator, auditLogger,
                bizTransactionTemplate, CLOCK);
    }

    /** 到期检查的定时器。间隔是 0（默认）时这个应用不跑。 */
    @Bean
    @ConditionalOnBean(QualificationExpiryJob.class)
    @ConditionalOnMissingBean
    public QualificationExpiryScheduler sdpQualificationExpiryScheduler(QualificationExpiryJob job,
            QualificationProperties properties) {
        return new QualificationExpiryScheduler(job, properties.getExpiryCheckInterval());
    }

    /** 只把企业自己算进去：读不到购买主体的应用用它，范围只会少、不会多。 */
    public static final class OwnEnterpriseGroupLookup implements QualificationGroupLookup {

        @Override
        public List<Long> membersWith(long enterpriseId) {
            return List.of(enterpriseId);
        }

        /** 不知道购买主体有哪些成员，回答“没有”。 */
        @Override
        public List<Long> membersOf(long buyerId) {
            return List.of();
        }

        /** 不知道谁归并在谁名下，回答“答不了”：按购买主体归并的数这时不给，不拿企业数冒充。 */
        @Override
        public Optional<Map<Long, Long>> principalsOf(Collection<Long> enterpriseIds) {
            return Optional.empty();
        }
    }
}
