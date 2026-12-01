package com.sdp.enterprise.scope;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 可见范围变更的配置项，前缀 sdp.enterprise.scope。
 *
 * <p>这几项 PRD 08 第 7 节的参数总表里没有，所以是应用配置而不是参数中心的参数；原型写着“次数和天数是参数”，
 * 业务方定了要在后台可调时再搬过去。
 */
@ConfigurationProperties(prefix = "sdp.enterprise.scope")
public class ScopeChangeProperties {

    /** 到生效日的变更单隔多久执行一遍。0 是这个应用不跑；默认不跑，业务后台里打开。 */
    private Duration executeInterval = Duration.ZERO;

    /** 监控“短期内反复增减资格大类”：看近多少天。 */
    private int frequentWindowDays = 90;

    /** 监控“短期内反复增减资格大类”：同一个大类已执行的增减达到几次算。 */
    private int frequentThreshold = 2;

    /** 监控“对范围外品类的请求”：看近多少天。 */
    private int outOfScopeWindowDays = 7;

    public Duration getExecuteInterval() {
        return executeInterval;
    }

    public void setExecuteInterval(Duration executeInterval) {
        this.executeInterval = executeInterval == null ? Duration.ZERO : executeInterval;
    }

    public int getFrequentWindowDays() {
        return frequentWindowDays;
    }

    public void setFrequentWindowDays(int frequentWindowDays) {
        this.frequentWindowDays = Math.max(frequentWindowDays, 1);
    }

    public int getFrequentThreshold() {
        return frequentThreshold;
    }

    public void setFrequentThreshold(int frequentThreshold) {
        this.frequentThreshold = Math.max(frequentThreshold, 2);
    }

    public int getOutOfScopeWindowDays() {
        return outOfScopeWindowDays;
    }

    public void setOutOfScopeWindowDays(int outOfScopeWindowDays) {
        this.outOfScopeWindowDays = Math.max(outOfScopeWindowDays, 1);
    }
}
