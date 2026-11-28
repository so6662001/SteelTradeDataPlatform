package com.sdp.ports.config;

import java.util.Optional;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

/**
 * 从配置里读出每个端口选了哪种实现。
 */
public final class PortSelection {

    private PortSelection() {
    }

    /** 配置项的原值，去掉首尾空白；没有配置或是空白时返回空串。 */
    public static String rawValue(Environment environment, PortKind kind) {
        return Binder.get(environment).bind(kind.providerProperty(), String.class)
                .map(String::trim).orElse("");
    }

    /** 选了哪种实现；没有配置、或值认不出来时返回空（值认不出来由 {@link PortProviderValidator} 报错）。 */
    public static Optional<PortProvider> selected(Environment environment, PortKind kind) {
        return PortProvider.fromConfigValue(rawValue(environment, kind));
    }
}
