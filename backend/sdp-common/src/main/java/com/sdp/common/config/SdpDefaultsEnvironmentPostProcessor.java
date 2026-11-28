package com.sdp.common.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.support.ResourcePropertySource;

/**
 * 把各应用共用的默认配置（sdp-defaults.properties）放在最低优先级。
 * 应用自己的配置文件、环境变量、启动参数都能覆盖它。
 */
public class SdpDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String SOURCE_NAME = "sdpDefaults";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.getPropertySources().contains(SOURCE_NAME)) {
            return;
        }
        try {
            environment.getPropertySources()
                    .addLast(new ResourcePropertySource(SOURCE_NAME, "classpath:sdp-defaults.properties"));
        } catch (IOException e) {
            throw new UncheckedIOException("读不到 sdp-defaults.properties", e);
        }
    }
}
