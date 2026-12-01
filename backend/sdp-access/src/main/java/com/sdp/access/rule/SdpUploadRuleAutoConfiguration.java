package com.sdp.access.rule;

import com.sdp.access.AccessTime;
import com.sdp.access.gateway.UploadRuleGatewayReader;
import com.sdp.access.rule.persistence.biz.JdbcUploadRuleStore;
import com.sdp.access.rule.persistence.biz.SdpUploadRuleStoreAutoConfiguration;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 上传条件规则（T-M2-04）。配置了业务库的应用按自己有什么组件得到不同的一部分：
 *
 * <ul>
 *   <li>都有：只读入口 {@link UploadRuleQueryService}——某一刻执行的是哪个版本、拿它过滤一批上传来的数据；</li>
 *   <li>有审计的：到生效时间把待生效的版本标成生效中的入口 {@link UploadRuleActivator}；</li>
 *   <li>有审计、参数中心、标识生成的：企业自己看规则、改草稿、试算、保存、取消、回滚的服务 {@link UploadRuleService}；</li>
 *   <li>配置了 sdp.access.rule.activate-interval 的（业务后台服务）：定时跑到期生效的检查。</li>
 * </ul>
 * 应用可以提供的东西（不提供就用默认的）：{@link UploadRuleValueLookup}（默认哪个维度都核对不了）、
 * {@link UploadRuleTrialSource}（默认现在没有来源）、{@link UploadRuleEnterpriseTraits}（默认都不是）、
 * 任意个 {@link UploadRuleListener}。
 */
@AutoConfiguration(after = SdpUploadRuleStoreAutoConfiguration.class,
        afterName = {"com.sdp.audit.SdpAuditAutoConfiguration", "com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration",
                "com.sdp.params.SdpParamsAutoConfiguration"})
@ConditionalOnBean(JdbcUploadRuleStore.class)
public class SdpUploadRuleAutoConfiguration {

    /** 定时检查到期生效的间隔。不配就不跑。 */
    public static final String ACTIVATE_INTERVAL = "sdp.access.rule.activate-interval";

    private static final Clock CLOCK = Clock.system(AccessTime.ZONE);

    @Bean
    @ConditionalOnMissingBean
    public UploadRuleQueryService sdpUploadRuleQueryService(JdbcUploadRuleStore versions) {
        return new UploadRuleQueryService(versions, CLOCK);
    }

    /** 给开放接入网关的只读入口：拉生效规则、上传时按规则过滤。 */
    @Bean
    @ConditionalOnMissingBean
    public UploadRuleGatewayReader sdpUploadRuleGatewayReader(UploadRuleQueryService queries) {
        return new UploadRuleGatewayReader(queries);
    }

    /** 应用里没有别的实现时，哪个维度的取值都核对不了：取值照存。 */
    @Bean
    @ConditionalOnMissingBean(UploadRuleValueLookup.class)
    public UploadRuleValueLookup sdpUploadRuleValueLookup() {
        return (dim, values) -> Optional.empty();
    }

    /** 应用里没有别的实现时，试算要的已上传数据“现在没有来源”。做出上传和每日汇总的任务提供实现。 */
    @Bean
    @ConditionalOnMissingBean(UploadRuleTrialSource.class)
    public UploadRuleTrialSource sdpUploadRuleTrialSource() {
        return UploadRuleTrialSource.NONE;
    }

    @Bean
    @ConditionalOnMissingBean(UploadRuleEnterpriseTraits.class)
    public UploadRuleEnterpriseTraits sdpUploadRuleEnterpriseTraits() {
        return UploadRuleEnterpriseTraits.NONE;
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public UploadRuleActivator sdpUploadRuleActivator(JdbcUploadRuleStore versions,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            AuditLogger auditLogger) {
        return new UploadRuleActivator(versions, bizTransactionTemplate, auditLogger, CLOCK);
    }

    @Bean
    @ConditionalOnBean({UploadRuleActivator.class, ParamReader.class, IdGenerator.class})
    @ConditionalOnMissingBean
    public UploadRuleService sdpUploadRuleService(JdbcUploadRuleStore versions, UploadRuleActivator activator,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            AuditLogger auditLogger, IdGenerator idGenerator, ParamReader params, UploadRuleValueLookup valueLookup,
            UploadRuleTrialSource trialSource, UploadRuleEnterpriseTraits traits,
            ObjectProvider<UploadRuleListener> listeners) {
        return new UploadRuleService(versions, activator, bizTransactionTemplate, auditLogger, idGenerator,
                () -> params.snapshot().intValue(PlatformParams.INGEST_RULE_TRIAL_LOOKBACK_DAYS), valueLookup,
                trialSource, traits, listeners.orderedStream().toList(), CLOCK);
    }

    @Bean
    @ConditionalOnBean(UploadRuleActivator.class)
    @ConditionalOnProperty(name = ACTIVATE_INTERVAL)
    @ConditionalOnMissingBean
    public UploadRuleScheduler sdpUploadRuleScheduler(UploadRuleActivator activator, Environment environment) {
        return new UploadRuleScheduler(activator, environment.getRequiredProperty(ACTIVATE_INTERVAL, Duration.class));
    }
}
