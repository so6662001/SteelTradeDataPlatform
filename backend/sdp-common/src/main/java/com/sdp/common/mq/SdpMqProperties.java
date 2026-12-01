package com.sdp.common.mq;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 消息队列的配置（sdp.mq.*）。配了 name-server 才有收发的组件。
 */
@ConfigurationProperties(prefix = "sdp.mq")
public class SdpMqProperties {

    /** 名称服务的地址，主机:端口，多个用分号隔开。 */
    private String nameServer;

    /** 发消息时报给消息服务的生产组名。 */
    private String producerGroup = "GID_SDP";

    /** 建连接最多等多久。 */
    private Duration connectTimeout = Duration.ofSeconds(2);

    /** 一次请求等应答最多多久。 */
    private Duration requestTimeout = Duration.ofSeconds(3);

    /** 到同一个地址最多开几条连接。 */
    private int maxConnections = 16;

    public String getNameServer() {
        return nameServer;
    }

    public void setNameServer(String nameServer) {
        this.nameServer = nameServer;
    }

    public String getProducerGroup() {
        return producerGroup;
    }

    public void setProducerGroup(String producerGroup) {
        this.producerGroup = producerGroup;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getRequestTimeout() {
        return requestTimeout;
    }

    public void setRequestTimeout(Duration requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public int getMaxConnections() {
        return maxConnections;
    }

    public void setMaxConnections(int maxConnections) {
        this.maxConnections = maxConnections;
    }
}
