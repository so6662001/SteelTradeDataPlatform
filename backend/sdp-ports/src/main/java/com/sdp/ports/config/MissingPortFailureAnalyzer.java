package com.sdp.ports.config;

import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.core.Ordered;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.Order;

/**
 * 业务代码要用某个端口，但没有配置用哪种实现时，启动会因为找不到实现而失败。
 * 这里把“找不到 Bean”翻译成“去配置 sdp.ports.端口名.provider”。不是端口的情况不管，交给 Spring Boot 自己的说明。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MissingPortFailureAnalyzer extends AbstractFailureAnalyzer<NoSuchBeanDefinitionException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, NoSuchBeanDefinitionException cause) {
        if (cause instanceof NoUniqueBeanDefinitionException) {
            return null;
        }
        Class<?> wanted = cause.getBeanType();
        if (wanted == null) {
            ResolvableType resolvableType = cause.getResolvableType();
            wanted = resolvableType == null ? null : resolvableType.resolve();
        }
        if (wanted == null) {
            return null;
        }
        for (PortKind kind : PortKind.values()) {
            if (kind.portType() == wanted) {
                String description = "应用要用" + kind.displayName() + "端口（" + wanted.getSimpleName()
                        + "），但没有配置用哪种实现。端口没有默认实现，本地替身不会自动生效。";
                String action = "配置 " + kind.providerProperty() + "：开发和测试环境用 stub（本地替身）；"
                        + "生产环境用 huodaizi（货袋子适配实现，接入后可用）"
                        + (kind.noneAllowed() ? "，货袋子不提供这项能力时用 none（走兜底流程）" : "") + "。";
                return new FailureAnalysis(description, action, cause);
            }
        }
        return null;
    }
}
