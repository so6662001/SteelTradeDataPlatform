package com.sdp.params.disclosure;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.params.CachedParamReader;
import com.sdp.params.EffectiveStores;
import com.sdp.params.ParamAppConditions;
import com.sdp.params.ParamBeans;
import com.sdp.params.ParamClock;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.params.SdpParamsAutoConfiguration;
import com.sdp.params.disclosure.persistence.biz.SdpDisclosureParamsStoreAutoConfiguration;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * 分品类披露粒度的装配，分两半：
 * <ul>
 *   <li>读的一半：{@link DisclosureGranularityReader}，装了两张表的存取的应用里都有（存取装在哪见
 *       {@link SdpDisclosureParamsStoreAutoConfiguration}）。</li>
 *   <li>管的一半：变更类型、历史版本、生效时的写入，只在业务后台。</li>
 * </ul>
 *
 * <p>排在参数中心的装配前面：业务后台里这里登记的 {@link EffectiveStores} 顶替参数中心默认的那一个
 * （默认的那一个标了“没有别人登记才装”），区别只是规则型变更的存取外面多包了一层 {@link GranularityRecordingStore}。
 * 平台参数的读取（ParamReader）、时钟（ParamClock）在参数中心的装配里登记，这里只是到创建组件时才去取，先后不碍事。
 */
@AutoConfiguration(after = SdpDisclosureParamsStoreAutoConfiguration.class, before = SdpParamsAutoConfiguration.class)
@ConditionalOnBean(name = {DisclosureParamBeans.GRANULARITY_STORE, ParamBeans.PLATFORM_EFFECTIVE_STORE})
public class SdpDisclosureParamsAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(DisclosureGranularityReader.class)
    public CachedDisclosureGranularityReader disclosureGranularityReader(
            @Qualifier(DisclosureParamBeans.GRANULARITY_STORE) DisclosureGranularityStore store, ParamReader params,
            ParamClock clock, Environment environment) {
        Duration ttl = environment.getProperty("sdp.params.cache-ttl", Duration.class, CachedParamReader.DEFAULT_TTL);
        return new CachedDisclosureGranularityReader(store, params, clock, ttl);
    }

    /** 变更的登记、历史版本、生效时的写入：只在业务后台。 */
    @Configuration(proxyBeanMethods = false)
    @Conditional(ParamAppConditions.OnBizApi.class)
    static class Management {

        /**
         * 顶替参数中心默认的 {@link EffectiveStores}：规则型变更的存取外面包一层，分品类披露粒度的变更生效时
         * 在同一个事务里写现行表和版本表。平台参数的那一半原样。
         */
        @Bean
        @ConditionalOnMissingBean(EffectiveStores.class)
        @ConditionalOnBean(name = ParamBeans.RULE_EFFECTIVE_STORE)
        EffectiveStores paramEffectiveStores(
                @Qualifier(ParamBeans.PLATFORM_EFFECTIVE_STORE) ParamEffectiveStore platformStore,
                @Qualifier(ParamBeans.RULE_EFFECTIVE_STORE) ParamEffectiveStore ruleStore,
                @Qualifier(DisclosureParamBeans.GRANULARITY_STORE) DisclosureGranularityStore granularityStore) {
            return new EffectiveStores(platformStore, new GranularityRecordingStore(ruleStore, granularityStore));
        }

        /**
         * 整周期的全平台默认值改粗时，单独设得更细的大类随它一起变粗（T-M4-25）。写的是上面那个包了一层的存取，
         * 所以现行表、版本表和参数中心记的内容一起变。大类名称只用在影响说明和审计的文字里，查不到就写编码。
         */
        @Bean
        @ConditionalOnMissingBean
        DisclosureWholePeriodFollowUp disclosureWholePeriodFollowUp(EffectiveStores stores,
                @Qualifier(DisclosureParamBeans.GRANULARITY_STORE) DisclosureGranularityStore granularityStore,
                ObjectProvider<AuditLogger> audit, ObjectProvider<DisclosureCategoryLookup> categories) {
            return new DisclosureWholePeriodFollowUp(granularityStore, stores.platform(), stores.rules(),
                    audit::getObject,
                    code -> {
                        DisclosureCategoryLookup lookup = categories.getIfAvailable();
                        return lookup == null ? code
                                : lookup.find(code).map(DisclosureCategory::name).orElse(code);
                    });
        }

        /** 应用里没有接大类查询的适配器时不登记这个变更类型：不知道有哪些大类，就不让人提交。 */
        @Bean
        @ConditionalOnMissingBean
        @ConditionalOnBean(DisclosureCategoryLookup.class)
        DisclosureGranularityChangeType disclosureGranularityChangeType(DisclosureCategoryLookup categories,
                @Qualifier(DisclosureParamBeans.GRANULARITY_STORE) DisclosureGranularityStore store,
                ParamReader params) {
            return new DisclosureGranularityChangeType(categories, store, params);
        }

        @Bean
        @ConditionalOnMissingBean
        DisclosureGranularityHistory disclosureGranularityHistory(
                @Qualifier(DisclosureParamBeans.GRANULARITY_STORE) DisclosureGranularityStore store,
                ParamClock clock) {
            return new DisclosureGranularityHistory(store, clock);
        }
    }
}
