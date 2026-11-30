package com.sdp.enterprise;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.admin.EnterpriseAdminQueries;
import com.sdp.enterprise.buyer.BuyerActivationListener;
import com.sdp.enterprise.buyer.BuyerActivations;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerService;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.enterprise.persistence.biz.SdpEnterpriseStoreAutoConfiguration;
import com.sdp.enterprise.status.SectorNoticeListener;
import com.sdp.enterprise.status.SectorStatusEventDispatcher;
import com.sdp.enterprise.status.SectorStatusEventStore;
import com.sdp.enterprise.status.SectorStatusListener;
import com.sdp.enterprise.status.SectorStatusNotifier;
import com.sdp.enterprise.status.SectorStatusRedispatcher;
import com.sdp.enterprise.status.SectorStatusService;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import java.time.Clock;
import java.time.Duration;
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
 * 配置了业务库的应用自动有企业与购买主体的查询入口；同时有审计（配置了审计库）的应用还有改档案、改板块状态、改归并关系的服务。
 *
 * <p>只读业务库、没有审计的应用（开放接入网关）只有查询入口和只读的板块状态：改动都要留痕，没有审计就不提供。
 * 企业认证端口没有接的应用，查询和状态变更照常，只有要核对认证的建档、准入会报 5660。
 */
@AutoConfiguration(after = SdpEnterpriseStoreAutoConfiguration.class, afterName = {
        "com.sdp.audit.SdpAuditAutoConfiguration", "com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration",
        "com.sdp.ports.config.SdpPortsAutoConfiguration"})
@ConditionalOnBean(JdbcSectorStatusStore.class)
@EnableConfigurationProperties(EnterpriseProperties.class)
public class SdpEnterpriseAutoConfiguration {

    private static final Clock CLOCK = Clock.system(EnterpriseTime.ZONE);

    @Bean
    @ConditionalOnMissingBean
    public BuyerQueries sdpBuyerQueries(JdbcBuyerStore buyers) {
        return new BuyerQueries(buyers);
    }

    @Bean
    @ConditionalOnMissingBean
    public EnterpriseQueries sdpEnterpriseQueries(JdbcEnterpriseStore enterprises, JdbcSectorStatusStore statuses) {
        return new EnterpriseQueries(enterprises, statuses);
    }

    /** 运营后台的查询入口：看详情要留痕，所以也要有审计。 */
    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public EnterpriseAdminQueries sdpEnterpriseAdminQueries(EnterpriseQueries enterprises, BuyerQueries buyers,
            JdbcEnterpriseStore profiles, AuditLogger auditLogger) {
        return new EnterpriseAdminQueries(enterprises, buyers, profiles, auditLogger);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public EnterpriseProfileService sdpEnterpriseProfileService(JdbcEnterpriseStore enterprises,
            JdbcBuyerStore buyers, IdGenerator idGenerator, AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            ObjectProvider<EnterpriseCertificationPort> certification) {
        return new EnterpriseProfileService(enterprises, buyers, idGenerator, auditLogger, bizTransactionTemplate,
                () -> Optional.ofNullable(certification.getIfAvailable()), CLOCK);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public SectorStatusEventDispatcher sdpSectorStatusEventDispatcher(SectorStatusEventStore events,
            ObjectProvider<SectorStatusListener> listeners,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            EnterpriseProperties properties) {
        return new SectorStatusEventDispatcher(events, () -> listeners.orderedStream().toList(),
                bizTransactionTemplate, properties.getStatusEvent().getClaimTimeout());
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public SectorStatusService sdpSectorStatusService(JdbcSectorStatusStore statuses, SectorStatusEventStore events,
            SectorStatusEventDispatcher dispatcher, EnterpriseProfileService profiles, IdGenerator idGenerator,
            AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            EnterpriseProperties properties) {
        return new SectorStatusService(statuses, events, dispatcher, profiles, idGenerator, auditLogger,
                bizTransactionTemplate, CLOCK, Duration.ofDays(properties.getExitCoolingOffDays()));
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public BuyerService sdpBuyerService(JdbcBuyerStore buyers, JdbcEnterpriseStore enterprises,
            IdGenerator idGenerator, AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new BuyerService(buyers, enterprises, idGenerator, auditLogger, bizTransactionTemplate, CLOCK);
    }

    /** 状态变化对应的通知统一从这里发出（PRD 08 第 8 节）。 */
    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public SectorStatusNotifier sdpSectorStatusNotifier(ObjectProvider<SectorNoticeListener> listeners) {
        return new SectorStatusNotifier(() -> listeners.orderedStream().toList());
    }

    /** 通知组件接进来以前只写日志；有了别的 SectorNoticeListener 就不再有这一个。 */
    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean(SectorNoticeListener.class)
    public SectorNoticeListener sdpLoggingSectorNoticeListener() {
        return new SectorStatusNotifier.Logging();
    }

    /** 补发没发成的状态变更事件。间隔配成 0 时这个应用不补发。 */
    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public SectorStatusRedispatcher sdpSectorStatusRedispatcher(SectorStatusEventDispatcher dispatcher,
            EnterpriseProperties properties) {
        return new SectorStatusRedispatcher(dispatcher, properties.getStatusEvent().getRedispatchInterval());
    }

    /**
     * “购买主体成为有效”的回调点：把订阅方（别的包登记的 {@link BuyerActivationListener}）装到会让购买主体成为有效的两个服务上。
     * 这个应用里没有那两个服务（没有审计的应用）就只是一个空的回调点。
     */
    @Bean
    @ConditionalOnMissingBean
    public BuyerActivations sdpBuyerActivations(ObjectProvider<BuyerActivationListener> listeners,
            ObjectProvider<EnterpriseProfileService> profiles, ObjectProvider<BuyerService> buyerService) {
        BuyerActivations activations = new BuyerActivations(() -> listeners.orderedStream().toList());
        profiles.ifAvailable(service -> service.setBuyerActivations(activations));
        buyerService.ifAvailable(service -> service.setBuyerActivations(activations));
        return activations;
    }
}
