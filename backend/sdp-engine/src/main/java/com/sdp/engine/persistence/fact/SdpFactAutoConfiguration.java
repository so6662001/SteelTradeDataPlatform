package com.sdp.engine.persistence.fact;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * 配置了 sdp.datasource.fact.url 的应用才有事实库的访问组件。
 *
 * <p>哪个应用能配事实库、用哪个账号，启动时由 com.sdp.common.datasource 的检查把关：
 * 只有 sdp-aggregator（账号 sdp_fact_writer）和 sdp-upstream-api（账号 sdp_fact_reader）。
 * 配了 stream-load-url 才有导入组件；只查询的应用不要配。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnExpression("'${sdp.datasource.fact.url:}' != ''")
public class SdpFactAutoConfiguration {

    @Bean
    public FactSettings factSettings(Environment environment) {
        return Binder.get(environment).bind("sdp.datasource.fact", FactSettings.class).get();
    }

    @Bean(destroyMethod = "close")
    public FactDatabase factDatabase(FactSettings settings) {
        return new FactDatabase(settings);
    }

    @Bean
    @ConditionalOnExpression("'${sdp.datasource.fact.stream-load-url:}' != ''")
    public StreamLoadClient streamLoadClient(FactSettings settings) {
        return new StreamLoadClient(settings.getStreamLoadUrl(), SdpDatabase.FACT.schema(), settings.getUsername(),
                settings.getPassword(), settings.getMinLoadInterval(), settings.getLoadTimeout());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.boot.actuate.health.HealthIndicator")
    static class FactHealthConfiguration {

        @Bean
        FactHealthIndicator factHealthIndicator(FactDatabase factDatabase) {
            return new FactHealthIndicator(factDatabase);
        }
    }
}
