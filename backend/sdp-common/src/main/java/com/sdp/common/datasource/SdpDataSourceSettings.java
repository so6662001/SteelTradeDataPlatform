package com.sdp.common.datasource;

import java.time.Duration;

/**
 * 一个库的连接配置，对应 sdp.datasource.库名.* 。
 */
public class SdpDataSourceSettings {

    /** 连接地址，例如 jdbc:mysql://127.0.0.1:4000/sdp_biz。不配就不创建这个库的数据源。 */
    private String url;
    private String username;
    private String password;
    /** 连接池最多多少个连接。 */
    private int maxPoolSize = 10;
    /** 空闲时保留多少个连接。 */
    private int minIdle = 2;
    /** 取不到连接等多久算失败。健康检查在数据库连不上时最多卡这么久。 */
    private Duration connectionTimeout = Duration.ofSeconds(5);
    /** 一条语句最多执行多久。 */
    private Duration queryTimeout = Duration.ofSeconds(30);

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public int getMaxPoolSize() {
        return maxPoolSize;
    }

    public void setMaxPoolSize(int maxPoolSize) {
        this.maxPoolSize = maxPoolSize;
    }

    public int getMinIdle() {
        return minIdle;
    }

    public void setMinIdle(int minIdle) {
        this.minIdle = minIdle;
    }

    public Duration getConnectionTimeout() {
        return connectionTimeout;
    }

    public void setConnectionTimeout(Duration connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public Duration getQueryTimeout() {
        return queryTimeout;
    }

    public void setQueryTimeout(Duration queryTimeout) {
        this.queryTimeout = queryTimeout;
    }

    public boolean hasUrl() {
        return url != null && !url.isBlank();
    }

    /** 不输出密码。 */
    @Override
    public String toString() {
        return "SdpDataSourceSettings{username=" + username + "}";
    }
}
