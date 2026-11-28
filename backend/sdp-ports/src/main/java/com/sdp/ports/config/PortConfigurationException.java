package com.sdp.ports.config;

/**
 * 端口的配置有问题，应用不能启动。
 */
public class PortConfigurationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String action;

    /**
     * @param description 哪里不对
     * @param action      该怎么改
     */
    public PortConfigurationException(String description, String action) {
        super(description);
        this.action = action;
    }

    public String action() {
        return action;
    }
}
