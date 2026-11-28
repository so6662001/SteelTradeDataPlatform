package com.sdp.common.datasource;

/**
 * 数据源的配置不符合规定。应用启动时抛出，应用不会起来。提示里不带密码。
 */
public class SdpDataSourceConfigException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public SdpDataSourceConfigException(String message) {
        super(message);
    }
}
