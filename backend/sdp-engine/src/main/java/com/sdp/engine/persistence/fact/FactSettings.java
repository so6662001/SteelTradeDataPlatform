package com.sdp.engine.persistence.fact;

import com.sdp.common.datasource.SdpDataSourceSettings;
import java.time.Duration;

/**
 * 事实库的连接配置，对应 sdp.datasource.fact.* 。查询连接的几项和交易库一样（url、username、password 等）。
 */
public class FactSettings extends SdpDataSourceSettings {

    /**
     * Stream Load 的地址，例如 http://127.0.0.1:8035。不配就不能导入（只查询的应用不用配）。
     * 测试环境要填直连后端节点的端口；填前端节点的端口会被转到容器内部的地址上。
     */
    private String streamLoadUrl;
    /** 同一张表两次导入之间最少隔多久（docs/dev/architecture.md 第 3.6 节的起步值是 5 秒）。 */
    private Duration minLoadInterval = Duration.ofSeconds(5);
    /** 一次导入最多等多久。 */
    private Duration loadTimeout = Duration.ofSeconds(120);
    /** 攒批：攒到多少行就导入。 */
    private int batchMaxRows = 50_000;
    /** 攒批：最早的一行等了多久就导入。 */
    private Duration batchMaxDelay = Duration.ofSeconds(10);

    public String getStreamLoadUrl() {
        return streamLoadUrl;
    }

    public void setStreamLoadUrl(String streamLoadUrl) {
        this.streamLoadUrl = streamLoadUrl;
    }

    public Duration getMinLoadInterval() {
        return minLoadInterval;
    }

    public void setMinLoadInterval(Duration minLoadInterval) {
        this.minLoadInterval = minLoadInterval;
    }

    public Duration getLoadTimeout() {
        return loadTimeout;
    }

    public void setLoadTimeout(Duration loadTimeout) {
        this.loadTimeout = loadTimeout;
    }

    public int getBatchMaxRows() {
        return batchMaxRows;
    }

    public void setBatchMaxRows(int batchMaxRows) {
        this.batchMaxRows = batchMaxRows;
    }

    public Duration getBatchMaxDelay() {
        return batchMaxDelay;
    }

    public void setBatchMaxDelay(Duration batchMaxDelay) {
        this.batchMaxDelay = batchMaxDelay;
    }

    public boolean hasStreamLoadUrl() {
        return streamLoadUrl != null && !streamLoadUrl.isBlank();
    }
}
