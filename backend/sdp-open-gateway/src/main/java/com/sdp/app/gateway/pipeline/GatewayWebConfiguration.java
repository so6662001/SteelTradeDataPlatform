package com.sdp.app.gateway.pipeline;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.app.gateway.open.OpenClock;
import com.sdp.app.gateway.redis.GatewayStore;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.params.ParamReader;
import java.util.List;
import org.apache.coyote.http11.AbstractHttp11Protocol;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.Ordered;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 网关处理请求的那一部分的装配：接口登记表、过滤器、处理方法的参数。
 * 只在应用带着网页服务启动时才有（各应用共用的边界测试不带网页服务启动应用，那时没有处理方法的登记表）。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class GatewayWebConfiguration {

    /** 排在请求追踪号的过滤器（最靠前）后面：网关写的错误响应里也要有追踪号。 */
    static final int FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 100;

    private static final Logger log = LoggerFactory.getLogger(GatewayWebConfiguration.class);

    /** 接口登记表要等所有处理方法都登记完才能建，所以是懒加载的；{@link #gatewayEndpointCheck} 保证启动时一定建一次。 */
    @Bean
    @Lazy
    OpenEndpointRegistry gatewayEndpointRegistry(
            @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping) {
        return new OpenEndpointRegistry(handlerMapping.getHandlerMethods());
    }

    @Bean
    SmartInitializingSingleton gatewayEndpointCheck(ObjectProvider<OpenEndpointRegistry> registry,
            GatewayProperties properties) {
        return () -> {
            OpenEndpointRegistry built = registry.getObject();
            log.info("开放接口 {} 个：{}", built.endpoints().size(),
                    built.endpoints().stream().map(OpenEndpoint::api).sorted().toList());
            if (properties.getSandboxHosts().isEmpty()) {
                log.warn("没有配置沙箱域名（sdp.gateway.sandbox-hosts）：这个网关不核对应用的环境和调用地址是否一致，"
                        + "正式和沙箱的应用都收（数据仍然按应用的环境分开）");
            }
        };
    }

    @Bean
    FilterRegistrationBean<OpenApiFilter> gatewayOpenApiFilter(ObjectProvider<OpenEndpointRegistry> registry,
            CredentialCache credentials, EnterpriseGate enterprises, GatewayStore store, ParamReader params,
            GatewayProperties properties, ObjectMapper objectMapper, OpenClock clock, CallLogSink callLog,
            IdGenerator idGenerator, GatewayMeter meter) {
        OpenApiFilter filter = new OpenApiFilter(registry::getObject, credentials, enterprises, store, params,
                new ClientAddress(properties.getTrustedProxies()), properties, objectMapper, clock, callLog,
                idGenerator, meter);
        FilterRegistrationBean<OpenApiFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(FILTER_ORDER);
        registration.addUrlPatterns("/openapi/*", "/openapi");
        return registration;
    }

    /**
     * 请求体超限时网关不读请求体就应答了。默认的设置下对方没发完的部分超过 2 MB，连接会被直接断开，
     * 对方多半读不到 2001 的应答，只看到连接被重置。这里把“应答以后还肯收多少”调大。
     */
    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> gatewaySwallowSize(GatewayProperties properties) {
        return factory -> factory.addConnectorCustomizers(connector -> {
            if (connector.getProtocolHandler() instanceof AbstractHttp11Protocol<?> http) {
                http.setMaxSwallowSize(Math.toIntExact(properties.getMaxSwallowBytes()));
            }
        });
    }

    @Bean
    WebMvcConfigurer gatewayArgumentResolvers() {
        return new WebMvcConfigurer() {
            @Override
            public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
                resolvers.add(new OpenCallArgumentResolver());
            }
        };
    }
}
