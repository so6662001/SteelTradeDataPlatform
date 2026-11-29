package com.sdp.enterprise;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 企业与购买主体的配置项，前缀 sdp.enterprise。
 */
@ConfigurationProperties(prefix = "sdp.enterprise")
public class EnterpriseProperties {

    /** 退出冷静期的天数（PRD 08 第 7 节参数总表“退出冷静期”，示例 7 天，待确认 D-12）。后台参数管理做好以后改成从那里读。 */
    private int exitCoolingOffDays = 7;

    private final StatusEvent statusEvent = new StatusEvent();

    public int getExitCoolingOffDays() {
        return exitCoolingOffDays;
    }

    public void setExitCoolingOffDays(int exitCoolingOffDays) {
        if (exitCoolingOffDays < 0) {
            throw new IllegalArgumentException("sdp.enterprise.exit-cooling-off-days 不能小于 0");
        }
        this.exitCoolingOffDays = exitCoolingOffDays;
    }

    public StatusEvent getStatusEvent() {
        return statusEvent;
    }

    /** 板块状态变更事件的发出。 */
    public static class StatusEvent {

        /** 隔多久补发一遍没发成的事件。0 是不在这个应用里补发。 */
        private Duration redispatchInterval = Duration.ofSeconds(30);

        /** 一个实例开始发一个事件以后，别的实例多久之内不碰它。要比订阅方处理一个事件的时间长。 */
        private Duration claimTimeout = Duration.ofSeconds(60);

        public Duration getRedispatchInterval() {
            return redispatchInterval;
        }

        public void setRedispatchInterval(Duration redispatchInterval) {
            this.redispatchInterval = redispatchInterval;
        }

        public Duration getClaimTimeout() {
            return claimTimeout;
        }

        public void setClaimTimeout(Duration claimTimeout) {
            if (claimTimeout == null || claimTimeout.compareTo(Duration.ofSeconds(1)) < 0) {
                throw new IllegalArgumentException("sdp.enterprise.status-event.claim-timeout 不能小于 1 秒");
            }
            this.claimTimeout = claimTimeout;
        }
    }
}
