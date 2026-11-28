package com.sdp.common.web;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.web.servlet.error.ErrorMvcAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

/**
 * 各应用引入 sdp-common 就自动生效：请求追踪号、统一异常处理、统一的错误响应。
 */
@AutoConfiguration(before = ErrorMvcAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SdpWebAutoConfiguration {

    @Bean
    public FilterRegistrationBean<RequestIdFilter> sdpRequestIdFilter() {
        FilterRegistrationBean<RequestIdFilter> registration = new FilterRegistrationBean<>(new RequestIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    public GlobalExceptionHandler sdpGlobalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    @Bean
    public SdpErrorController sdpErrorController() {
        return new SdpErrorController();
    }
}
