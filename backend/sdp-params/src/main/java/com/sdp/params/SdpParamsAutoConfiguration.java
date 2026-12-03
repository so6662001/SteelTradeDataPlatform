package com.sdp.params;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.params.EffectiveContentReader;
import com.sdp.common.params.ParamHistory;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.event.ParamNoticeHandler;
import com.sdp.params.persistence.biz.SdpParamsStoreAutoConfiguration;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 参数中心的装配，分两半：
 * <ul>
 *   <li>读的一半：配置了业务库的应用都有 {@link ParamReader}（读 param_effective，各应用的数据库账号都有读的权限）；</li>
 *   <li>管的一半：变更的提交、复核、生效，历史版本，规则型变更的内容，只在业务后台（sdp-biz-api）里有。
 *       变更单和规则内容这两张表没有授权给别的应用的账号，别的应用里装上了也用不了。
 *       聚合服务的账号对业务库整库只读，所以它另外有 {@link EffectiveContentReader}。</li>
 * </ul>
 *
 * <p>配置项：sdp.params.cache-ttl（参数缓存的有效期，默认 5 秒，最长 60 秒），
 * sdp.params.activation.enabled（要不要跑生效任务，默认 true），sdp.params.activation.interval（生效任务的间隔，默认 30 秒）。
 */
@AutoConfiguration(after = SdpParamsStoreAutoConfiguration.class)
@ConditionalOnBean(name = ParamBeans.PLATFORM_EFFECTIVE_STORE)
public class SdpParamsAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ParamClock paramClock(ObjectProvider<Clock> clock) {
        return new ParamClock(clock.getIfUnique(Clock::systemUTC));
    }

    @Bean
    @ConditionalOnMissingBean(ParamReader.class)
    public CachedParamReader paramReader(
            @Qualifier(ParamBeans.PLATFORM_EFFECTIVE_STORE) ParamEffectiveStore platformStore, ParamClock clock,
            Environment environment) {
        Duration ttl = environment.getProperty("sdp.params.cache-ttl", Duration.class, CachedParamReader.DEFAULT_TTL);
        return new CachedParamReader(platformStore, clock, ttl);
    }

    /** 规则型变更的内容：业务后台和聚合服务。 */
    @Configuration(proxyBeanMethods = false)
    @Conditional(ParamAppConditions.OnRuleReadingApp.class)
    @ConditionalOnBean(name = ParamBeans.RULE_EFFECTIVE_STORE)
    static class RuleReading {

        @Bean
        @ConditionalOnMissingBean
        EffectiveStores paramEffectiveStores(
                @Qualifier(ParamBeans.PLATFORM_EFFECTIVE_STORE) ParamEffectiveStore platformStore,
                @Qualifier(ParamBeans.RULE_EFFECTIVE_STORE) ParamEffectiveStore ruleStore) {
            return new EffectiveStores(platformStore, ruleStore);
        }

        @Bean
        @ConditionalOnMissingBean(EffectiveContentReader.class)
        StoredEffectiveContentReader effectiveContentReader(EffectiveStores stores) {
            return new StoredEffectiveContentReader(stores);
        }
    }

    /** 变更的提交、复核、生效：只在业务后台。 */
    @Configuration(proxyBeanMethods = false)
    @Conditional(ParamAppConditions.OnBizApi.class)
    @ConditionalOnBean(ParamChangeStore.class)
    static class Management {

        @Bean
        @ConditionalOnMissingBean
        PlatformParamChangeType platformParamChangeType() {
            return new PlatformParamChangeType();
        }

        @Bean
        @ConditionalOnMissingBean
        ChangeTypeRegistry paramChangeTypeRegistry(ObjectProvider<ReviewableChangeType> types,
                ObjectProvider<ParamChangeFollowUp> followUps) {
            return new ChangeTypeRegistry(types.orderedStream().toList(), followUps.orderedStream().toList());
        }

        @Bean
        @ConditionalOnMissingBean
        ParamEventPublisher paramEventPublisher(ApplicationEventPublisher publisher) {
            return new ParamEventPublisher(publisher::publishEvent);
        }

        @Bean
        @ConditionalOnMissingBean
        ParamActivator paramActivator(ChangeTypeRegistry types, ParamChangeStore changes, EffectiveStores stores,
                AuditLogger audit, @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransaction,
                ParamEventPublisher events, ParamClock clock) {
            return new ParamActivator(types, changes, stores, audit, bizTransaction, events, clock);
        }

        /** 没有别的接收方时只写日志；业务后台里接通知组件的那个实现在，这个就不装。 */
        @Bean
        @ConditionalOnMissingBean(ParamNoticeHandler.class)
        ParamNoticeDispatcher.Logging paramNoticeLoggingHandler() {
            return new ParamNoticeDispatcher.Logging();
        }

        @Bean
        @ConditionalOnMissingBean
        ParamNoticeDispatcher paramNoticeDispatcher(ParamChangeStore changes, ParamNoticeHandler handler,
                ParamClock clock) {
            return new ParamNoticeDispatcher(changes, handler, clock);
        }

        @Bean
        @ConditionalOnMissingBean
        ParamChangeService paramChangeService(ChangeTypeRegistry types, ParamChangeStore changes,
                EffectiveStores stores, IdGenerator ids, AuditLogger audit, ParamEventPublisher events,
                ParamActivator activator, ParamNoticeDispatcher notices, ParamClock clock) {
            return new ParamChangeService(types, changes, stores, ids, audit, events, activator, notices, clock);
        }

        @Bean
        @ConditionalOnMissingBean(ParamHistory.class)
        StoredParamHistory paramHistory(ParamChangeStore changes) {
            return new StoredParamHistory(changes);
        }

        @Bean
        @ConditionalOnMissingBean
        @ConditionalOnProperty(name = "sdp.params.activation.enabled", havingValue = "true", matchIfMissing = true)
        ParamActivationScheduler paramActivationScheduler(ParamActivator activator, ParamNoticeDispatcher notices,
                Environment environment) {
            return new ParamActivationScheduler(activator, notices, environment.getProperty("sdp.params.activation.interval",
                    Duration.class, ParamActivationScheduler.DEFAULT_INTERVAL));
        }
    }
}
