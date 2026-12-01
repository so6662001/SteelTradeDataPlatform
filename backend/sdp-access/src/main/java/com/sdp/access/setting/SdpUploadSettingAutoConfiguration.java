package com.sdp.access.setting;

import com.sdp.access.AccessTime;
import com.sdp.access.gateway.UploadSettingGatewayReader;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.SdpAccessStoreAutoConfiguration;
import com.sdp.access.setting.persistence.biz.JdbcSpecWritingStore;
import com.sdp.access.setting.persistence.biz.JdbcUploadGrainSwitchStore;
import com.sdp.access.setting.persistence.biz.SdpUploadSettingStoreAutoConfiguration;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 上传设置与粒度（T-M2-03）。配置了业务库的应用按自己有什么组件得到不同的一部分：
 *
 * <ul>
 *   <li>都有：按业务日期取粒度的只读入口 {@link UploadGrainReader}、给 ERP 的上传设置查询 {@link UploadSettingQueryService}
 *       （价格上传的部分在应用里没有别的 {@link UploadSettingPriceLookup} 时一律是“没有开启”）和网关用它的入口
 *       {@link UploadSettingGatewayReader}；</li>
 *   <li>都有：按平台收到数据的时间取规格写法声明的只读入口 {@link SpecWritingReader}（第二步）；</li>
 *   <li>有审计、参数中心、标识生成的：企业自己看粒度、提交和撤销切换的服务 {@link UploadGrainService}；</li>
 *   <li>有审计、标识生成的：企业自己看和改规格写法声明的服务 {@link SpecWritingService}（第二步）；</li>
 *   <li>有审计、通知的：到生效业务日期把切换标成已生效的入口 {@link UploadGrainActivator}；</li>
 *   <li>配置了 sdp.access.setting.activate-interval 的（业务后台服务）：定时跑到期生效的检查。</li>
 * </ul>
 */
@AutoConfiguration(after = {SdpUploadSettingStoreAutoConfiguration.class, SdpAccessStoreAutoConfiguration.class},
        afterName = {"com.sdp.audit.SdpAuditAutoConfiguration", "com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration",
                "com.sdp.params.SdpParamsAutoConfiguration", "com.sdp.notify.persistence.biz.SdpNotifyAutoConfiguration"})
@ConditionalOnBean({JdbcUploadGrainSwitchStore.class, JdbcAccessAppStore.class})
public class SdpUploadSettingAutoConfiguration {

    /** 定时检查到期生效的间隔。不配就不跑。 */
    public static final String ACTIVATE_INTERVAL = "sdp.access.setting.activate-interval";

    private static final Clock CLOCK = Clock.system(AccessTime.ZONE);

    @Bean
    @ConditionalOnMissingBean
    public UploadGrainReader sdpUploadGrainReader(JdbcUploadGrainSwitchStore switches) {
        return new UploadGrainReader(switches);
    }

    /** 应用里没有别的实现时，价格上传一律是“没有开启”。T-M2-05 做出价格上传以后由它提供实现。 */
    @Bean
    @ConditionalOnMissingBean(UploadSettingPriceLookup.class)
    public UploadSettingPriceLookup sdpUploadSettingPriceLookup() {
        return (enterpriseId, env, sourceSystem) -> UploadSettingPrice.OFF;
    }

    @Bean
    @ConditionalOnMissingBean
    public UploadSettingQueryService sdpUploadSettingQueryService(JdbcAccessAppStore apps,
            JdbcUploadGrainSwitchStore switches, UploadSettingPriceLookup prices) {
        return new UploadSettingQueryService(apps, switches, prices, CLOCK);
    }

    /** 给开放接入网关的只读入口。 */
    @Bean
    @ConditionalOnMissingBean
    public UploadSettingGatewayReader sdpUploadSettingGatewayReader(UploadSettingQueryService queries) {
        return new UploadSettingGatewayReader(queries);
    }

    @Bean
    @ConditionalOnBean({AuditLogger.class, ParamReader.class, IdGenerator.class})
    @ConditionalOnMissingBean
    public UploadGrainService sdpUploadGrainService(JdbcUploadGrainSwitchStore switches, JdbcAccessAppStore apps,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            AuditLogger auditLogger, IdGenerator idGenerator, ParamReader params) {
        return new UploadGrainService(switches, apps, bizTransactionTemplate, auditLogger, idGenerator,
                () -> params.snapshot().intValue(PlatformParams.INGEST_GRANULARITY_SWITCH_PER_MONTH), CLOCK);
    }

    /** 给规格归一的只读入口：按平台收到数据的时间取当时生效的规格写法声明。 */
    @Bean
    @ConditionalOnBean(JdbcSpecWritingStore.class)
    @ConditionalOnMissingBean
    public SpecWritingReader sdpSpecWritingReader(JdbcSpecWritingStore declarations) {
        return new SpecWritingReader(declarations);
    }

    @Bean
    @ConditionalOnBean({JdbcSpecWritingStore.class, AuditLogger.class, IdGenerator.class})
    @ConditionalOnMissingBean
    public SpecWritingService sdpSpecWritingService(JdbcSpecWritingStore declarations,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            AuditLogger auditLogger, IdGenerator idGenerator) {
        return new SpecWritingService(declarations, bizTransactionTemplate, auditLogger, idGenerator, CLOCK);
    }

    @Bean
    @ConditionalOnBean({AuditLogger.class, NotificationPublisher.class})
    @ConditionalOnMissingBean
    public UploadGrainActivator sdpUploadGrainActivator(JdbcUploadGrainSwitchStore switches,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            AuditLogger auditLogger, NotificationPublisher publisher) {
        return new UploadGrainActivator(switches, bizTransactionTemplate, auditLogger, publisher, CLOCK);
    }

    @Bean
    @ConditionalOnBean(UploadGrainActivator.class)
    @ConditionalOnProperty(name = ACTIVATE_INTERVAL)
    @ConditionalOnMissingBean
    public UploadGrainScheduler sdpUploadGrainScheduler(UploadGrainActivator activator, Environment environment) {
        return new UploadGrainScheduler(activator, environment.getRequiredProperty(ACTIVATE_INTERVAL, Duration.class));
    }
}
