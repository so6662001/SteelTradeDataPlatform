package com.sdp.ports.config;

import java.util.Locale;
import java.util.Optional;

/**
 * 一个端口用哪种实现。写在配置 {@code sdp.ports.端口名.provider} 里。
 */
public enum PortProvider {

    /** 本地替身。只用于开发和测试，必须明确配置才生效 */
    STUB("stub"),
    /** 真的货袋子适配实现 */
    HUODAIZI("huodaizi"),
    /** 货袋子不提供这项能力，业务走兜底流程。只有个别端口允许 */
    NONE("none");

    private final String configValue;

    PortProvider(String configValue) {
        this.configValue = configValue;
    }

    public String configValue() {
        return configValue;
    }

    /** 配置值转成枚举，不分大小写、去掉首尾空白；认不出来的返回空。 */
    public static Optional<PortProvider> fromConfigValue(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (PortProvider provider : values()) {
            if (provider.configValue.equals(normalized)) {
                return Optional.of(provider);
            }
        }
        return Optional.empty();
    }
}
