package com.sdp.common.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * 接口文档的标题用应用名。接口文档默认关闭（见 sdp-defaults.properties）。
 */
@AutoConfiguration
@ConditionalOnClass(OpenAPI.class)
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
public class SdpOpenApiAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public OpenAPI sdpOpenApi(@Value("${spring.application.name:sdp}") String applicationName,
                              @Value("${sdp.api.version:0.1.0}") String version) {
        return new OpenAPI().info(new Info()
                .title(applicationName)
                .version(version)
                .description("响应统一为 code、message、requestId、data 四个字段；code 为 0 表示成功。"));
    }
}
