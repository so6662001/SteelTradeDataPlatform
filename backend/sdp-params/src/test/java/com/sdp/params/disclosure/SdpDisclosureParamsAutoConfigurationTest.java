package com.sdp.params.disclosure;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.params.EffectiveStores;
import com.sdp.params.InMemoryParamEffectiveStore;
import com.sdp.params.ParamBeans;
import com.sdp.params.ParamClock;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.params.ParamTestKit;
import com.sdp.params.disclosure.persistence.biz.JdbcDisclosureGranularityStore;
import com.sdp.params.disclosure.persistence.biz.SdpDisclosureParamsStoreAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 分品类披露粒度的组件装在哪个应用里：跟着数据库账号的权限走。业务后台装全套；聚合服务只装读的一半；
 * 别的应用（账号读不到这两张表）什么都不装。不连库，只看装配的条件。
 */
class SdpDisclosureParamsAutoConfigurationTest {

    /** 参数中心自己的装配给出的那几样，这里用内存里的替身顶上。 */
    @Configuration(proxyBeanMethods = false)
    static class ParamsCenter {

        @Bean(SdpDataSources.BIZ_JDBC)
        JdbcTemplate bizJdbcTemplate() {
            // 不连库：这个数据源到真的要连接时才去连，装配的时候用不到
            return new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:1/not_used"));
        }

        @Bean(ParamBeans.PLATFORM_EFFECTIVE_STORE)
        ParamEffectiveStore platformStore() {
            return new InMemoryParamEffectiveStore();
        }

        @Bean(ParamBeans.RULE_EFFECTIVE_STORE)
        ParamEffectiveStore ruleStore() {
            return new InMemoryParamEffectiveStore();
        }

        @Bean
        ParamReader paramReader() {
            return new DisclosureTestKit().paramReader;
        }

        @Bean
        ParamClock paramClock() {
            return new ParamTestKit().paramClock;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Categories {

        @Bean
        DisclosureCategoryLookup disclosureCategoryLookup() {
            return new DisclosureTestKit.InMemoryCategories();
        }
    }

    private static ApplicationContextRunner runner(SdpApp app) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SdpDisclosureParamsStoreAutoConfiguration.class,
                        SdpDisclosureParamsAutoConfiguration.class))
                .withUserConfiguration(ParamsCenter.class)
                .withPropertyValues("spring.application.name=" + app.artifactId());
    }

    @Test
    void 业务后台_装全套_规则内容的存取外面包了披露粒度的写入() {
        runner(SdpApp.BIZ_API).withUserConfiguration(Categories.class).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(DisclosureParamBeans.GRANULARITY_STORE))
                    .isInstanceOf(JdbcDisclosureGranularityStore.class);
            assertThat(context.getBean(DisclosureGranularityReader.class))
                    .isInstanceOf(CachedDisclosureGranularityReader.class);
            assertThat(context).hasSingleBean(DisclosureGranularityChangeType.class);
            assertThat(context).hasSingleBean(DisclosureGranularityHistory.class);
            // 整周期默认值改粗时带着大类一起变粗的组件（T-M4-25）
            assertThat(context).hasSingleBean(DisclosureWholePeriodFollowUp.class);
            EffectiveStores stores = context.getBean(EffectiveStores.class);
            assertThat(stores.rules()).isInstanceOf(GranularityRecordingStore.class);
            assertThat(stores.platform()).isSameAs(context.getBean(ParamBeans.PLATFORM_EFFECTIVE_STORE));
        });
    }

    @Test
    void 业务后台里没有接大类查询的适配器时_不登记变更类型_别的照装() {
        runner(SdpApp.BIZ_API).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(DisclosureGranularityChangeType.class);
            assertThat(context).hasSingleBean(DisclosureGranularityReader.class);
            assertThat(context).hasSingleBean(EffectiveStores.class);
            // 默认值是平台参数，没有大类适配器也改得了，所以带着大类变粗的组件照装（大类名称查不到就写编码）
            assertThat(context).hasSingleBean(DisclosureWholePeriodFollowUp.class);
        });
    }

    @Test
    void 聚合服务_只装读的一半() {
        runner(SdpApp.AGGREGATOR).withUserConfiguration(Categories.class).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(DisclosureGranularityReader.class);
            assertThat(context).hasBean(DisclosureParamBeans.GRANULARITY_STORE);
            assertThat(context).doesNotHaveBean(DisclosureGranularityChangeType.class);
            assertThat(context).doesNotHaveBean(DisclosureGranularityHistory.class);
            assertThat(context).doesNotHaveBean(DisclosureWholePeriodFollowUp.class);
            assertThat(context).doesNotHaveBean(EffectiveStores.class);
        });
    }

    @Test
    void 账号读不到这两张表的应用_什么都不装() {
        for (SdpApp app : SdpApp.values()) {
            if (app == SdpApp.BIZ_API || app == SdpApp.AGGREGATOR) {
                continue;
            }
            runner(app).withUserConfiguration(Categories.class).run(context -> {
                assertThat(context).as(app.name()).hasNotFailed();
                assertThat(context).as(app.name()).doesNotHaveBean(DisclosureGranularityReader.class);
                assertThat(context).as(app.name()).doesNotHaveBean(DisclosureParamBeans.GRANULARITY_STORE);
                assertThat(context).as(app.name()).doesNotHaveBean(DisclosureGranularityChangeType.class);
                assertThat(context).as(app.name()).doesNotHaveBean(EffectiveStores.class);
            });
        }
    }

    @Test
    void 应用已经自己登记了存取的_用应用登记的() {
        runner(SdpApp.BIZ_API).withBean(DisclosureParamBeans.GRANULARITY_STORE, DisclosureGranularityStore.class,
                DisclosureTestKit.InMemoryGranularityStore::new).run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(DisclosureParamBeans.GRANULARITY_STORE))
                            .isInstanceOf(DisclosureTestKit.InMemoryGranularityStore.class);
                });
    }
}
