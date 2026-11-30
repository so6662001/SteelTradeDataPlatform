package com.sdp.enterprise.ops;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.params.ParamReader;
import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.SdpEnterpriseAutoConfiguration;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerService;
import com.sdp.enterprise.ops.persistence.biz.JdbcIngestQuotaStore;
import com.sdp.enterprise.ops.persistence.biz.JdbcStatusChangeStore;
import com.sdp.enterprise.ops.persistence.biz.SdpEnterpriseOpsStoreAutoConfiguration;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.status.SectorStatusService;
import java.time.Clock;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * 运营侧的企业状态管理（T-M1-12）。
 *
 * <p>配置了业务库、又有参数中心的应用有 {@link IngestQuotaReader}（只读，开放接入网关也可以用）；
 * 同时有审计的应用（业务后台服务）还有运营的状态管理、限流配额调整、关联企业维护和它们的查询入口：
 * 这些都要留痕，没有审计就不提供。
 */
@AutoConfiguration(after = {SdpEnterpriseOpsStoreAutoConfiguration.class, SdpEnterpriseAutoConfiguration.class},
        afterName = "com.sdp.params.SdpParamsAutoConfiguration")
@ConditionalOnBean(JdbcIngestQuotaStore.class)
@EnableConfigurationProperties(EnterpriseOpsProperties.class)
public class SdpEnterpriseOpsAutoConfiguration {

    private static final Clock CLOCK = Clock.system(EnterpriseTime.ZONE);

    /** 平台默认值走参数中心的缓存（{@link ParamReader#snapshot()}），读不到时抛参数中心的错误，不拿一个值顶替。 */
    @Bean
    @ConditionalOnBean(ParamReader.class)
    @ConditionalOnMissingBean
    public IngestQuotaReader sdpIngestQuotaReader(JdbcIngestQuotaStore quotas, ParamReader params) {
        return new IngestQuotaReader(quotas, () -> IngestQuotaDefaults.from(params.snapshot()));
    }

    @Bean
    @ConditionalOnBean(SectorStatusService.class)
    @ConditionalOnMissingBean
    public OperatorStatusService sdpOperatorStatusService(SectorStatusService statuses,
            EnterpriseOpsProperties properties) {
        return new OperatorStatusService(statuses, properties::isOperatorPauseEnabled, CLOCK);
    }

    @Bean
    @ConditionalOnBean({AuditLogger.class, IngestQuotaReader.class, EnterpriseQueries.class})
    @ConditionalOnMissingBean
    public IngestQuotaService sdpIngestQuotaService(JdbcIngestQuotaStore quotas, IngestQuotaReader reader,
            EnterpriseQueries enterprises, AuditLogger auditLogger) {
        return new IngestQuotaService(quotas, reader, enterprises, auditLogger, CLOCK);
    }

    @Bean
    @ConditionalOnBean(BuyerService.class)
    @ConditionalOnMissingBean
    public AffiliationOpsService sdpAffiliationOpsService(BuyerService affiliations, BuyerQueries buyers,
            JdbcBuyerStore buyerStore, JdbcEnterpriseStore profiles, EnterpriseQueries enterprises) {
        return new AffiliationOpsService(affiliations, buyers, buyerStore, profiles, enterprises);
    }

    @Bean
    @ConditionalOnBean({AuditLogger.class, OperatorStatusService.class, IngestQuotaReader.class})
    @ConditionalOnMissingBean
    public EnterpriseOpsQueries sdpEnterpriseOpsQueries(EnterpriseQueries enterprises, BuyerQueries buyers,
            OperatorStatusService statuses, IngestQuotaReader quotas, JdbcStatusChangeStore changes,
            AuditLogger auditLogger) {
        return new EnterpriseOpsQueries(enterprises, buyers, statuses, quotas, changes, auditLogger);
    }
}
