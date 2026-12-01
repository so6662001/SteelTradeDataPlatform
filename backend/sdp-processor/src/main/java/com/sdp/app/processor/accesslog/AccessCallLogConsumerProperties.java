package com.sdp.app.processor.accesslog;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 调用记录落库的配置（sdp.processor.access-log.*）。
 */
@ConfigurationProperties(prefix = "sdp.processor.access-log")
public class AccessCallLogConsumerProperties {

    /** 要不要收调用记录。关掉以后调用记录留在消息队列里，开了再接着收。 */
    private boolean enabled = true;
    /** 网关发调用记录的主题，要和网关的 sdp.gateway.call-log.topic 一样。 */
    private String topic = "SDP_ACCESS_CALL_LOG";
    /** 消费组。 */
    private String group = "GID_SDP_PROCESSOR_CALL_LOG";
    /** 一次最多取几条消息（1 到 32）；一条消息里是网关攒的一批调用记录。 */
    private int maxMessages = 32;
    /** 没有新消息时等多久再看。 */
    private Duration idleWait = Duration.ofSeconds(2);
    /** 取不到消息或者写不进库时，等多久再试。 */
    private Duration errorBackoff = Duration.ofSeconds(5);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTopic() {
        return topic;
    }

    public void setTopic(String topic) {
        this.topic = topic;
    }

    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = group;
    }

    public int getMaxMessages() {
        return maxMessages;
    }

    public void setMaxMessages(int maxMessages) {
        this.maxMessages = maxMessages;
    }

    public Duration getIdleWait() {
        return idleWait;
    }

    public void setIdleWait(Duration idleWait) {
        this.idleWait = idleWait;
    }

    public Duration getErrorBackoff() {
        return errorBackoff;
    }

    public void setErrorBackoff(Duration errorBackoff) {
        this.errorBackoff = errorBackoff;
    }
}
