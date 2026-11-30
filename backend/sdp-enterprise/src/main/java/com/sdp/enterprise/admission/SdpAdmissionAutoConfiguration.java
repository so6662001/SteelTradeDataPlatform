package com.sdp.enterprise.admission;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.SdpEnterpriseAutoConfiguration;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.enterprise.admission.persistence.biz.JdbcAgreementStore;
import com.sdp.enterprise.admission.persistence.biz.JdbcOnboardingStore;
import com.sdp.enterprise.admission.persistence.biz.SdpAdmissionStoreAutoConfiguration;
import com.sdp.enterprise.status.SectorStatusService;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import java.time.Clock;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 配置了业务库和审计的应用自动有下游准入与入驻的服务：企业自己的申请、协议确认、入驻进度，以及运营的审核。
 *
 * <p>准入的每个动作都要留痕，没有审计的应用不提供。品类主数据没有接进来（应用里没有别的
 * {@link AcceptedCategoryLookup}）时，受理范围用 {@link InMemoryAcceptedCategoryLookup#prototypeCatalog()} 的固定清单。
 * 应用里没有通知组件时通知只写日志。
 */
@AutoConfiguration(after = {SdpAdmissionStoreAutoConfiguration.class, SdpEnterpriseAutoConfiguration.class},
        afterName = {"com.sdp.audit.SdpAuditAutoConfiguration", "com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration",
                "com.sdp.ports.config.SdpPortsAutoConfiguration", "com.sdp.notify.persistence.biz.SdpNotifyAutoConfiguration"})
@ConditionalOnBean(JdbcAdmissionStore.class)
@EnableConfigurationProperties(AdmissionProperties.class)
public class SdpAdmissionAutoConfiguration {

    private static final Clock CLOCK = Clock.system(EnterpriseTime.ZONE);

    /** 品类主数据接进来以前的受理范围清单；应用里有了别的 AcceptedCategoryLookup 就不再有这一个。 */
    @Bean
    @ConditionalOnMissingBean(AcceptedCategoryLookup.class)
    public AcceptedCategoryLookup sdpAcceptedCategoryLookup() {
        return InMemoryAcceptedCategoryLookup.prototypeCatalog();
    }

    /** 邀请流程接进来以前，企业的入驻来源都当自主注册。 */
    @Bean
    @ConditionalOnMissingBean(AdmissionSourceLookup.class)
    public AdmissionSourceLookup sdpAdmissionSourceLookup() {
        return enterpriseId -> Optional.empty();
    }

    @Bean
    @ConditionalOnMissingBean
    public AdmissionPolicy sdpAdmissionPolicy(AdmissionProperties properties) {
        return new AdmissionPolicy(properties.getAdmittedForms());
    }

    @Bean
    @ConditionalOnMissingBean
    public AdmissionNotifier sdpAdmissionNotifier(ObjectProvider<NotificationPublisher> publisher) {
        return new AdmissionNotifier(publisher.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public OnboardingProgressService sdpOnboardingProgressService(JdbcOnboardingStore steps,
            JdbcAdmissionStore admissions,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new OnboardingProgressService(steps, admissions, bizTransactionTemplate, CLOCK);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public AgreementService sdpAgreementService(JdbcAgreementStore agreements, OnboardingProgressService onboarding,
            IdGenerator idGenerator, AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new AgreementService(agreements, onboarding, idGenerator, auditLogger, bizTransactionTemplate, CLOCK);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public AdmissionApplicationService sdpAdmissionApplicationService(JdbcAdmissionStore admissions,
            AcceptedCategoryLookup categories, OnboardingProgressService onboarding, AdmissionNotifier notifier,
            AdmissionSourceLookup sources, ObjectProvider<EnterpriseCertificationPort> certification,
            IdGenerator idGenerator, AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new AdmissionApplicationService(admissions, categories, onboarding, notifier, sources,
                () -> Optional.ofNullable(certification.getIfAvailable()), idGenerator, auditLogger,
                bizTransactionTemplate, CLOCK);
    }

    /** 审核要调板块状态的准入入口，所以应用里还要有板块状态的服务。 */
    @Bean
    @ConditionalOnBean({AuditLogger.class, SectorStatusService.class})
    @ConditionalOnMissingBean
    public AdmissionReviewService sdpAdmissionReviewService(JdbcAdmissionStore admissions,
            AcceptedCategoryLookup categories, AgreementService agreements, OnboardingProgressService onboarding,
            AdmissionNotifier notifier, SectorStatusService sectorStatus,
            ObjectProvider<EnterpriseCertificationPort> certification, AdmissionPolicy policy,
            AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new AdmissionReviewService(admissions, categories, agreements, onboarding, notifier, sectorStatus,
                () -> Optional.ofNullable(certification.getIfAvailable()), policy, auditLogger,
                bizTransactionTemplate, CLOCK);
    }
}
