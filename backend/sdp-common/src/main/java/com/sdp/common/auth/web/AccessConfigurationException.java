package com.sdp.common.auth.web;

/**
 * 身份和权限的接线不符合规定：页面接口没有声明权限、有页面接口的应用没有配置登录态的来源等。
 * 应用启动时抛出，应用不会起来。
 */
public class AccessConfigurationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String action;

    public AccessConfigurationException(String message, String action) {
        super(message);
        this.action = action;
    }

    /** 给开发、运维看的处理办法。 */
    public String action() {
        return action;
    }
}
