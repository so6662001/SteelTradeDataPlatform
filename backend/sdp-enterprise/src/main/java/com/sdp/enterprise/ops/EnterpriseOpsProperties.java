package com.sdp.enterprise.ops;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 运营侧企业状态管理的配置项，前缀 sdp.enterprise.ops。
 */
@ConfigurationProperties(prefix = "sdp.enterprise.ops")
public class EnterpriseOpsProperties {

    /**
     * “运营暂停板块服务”启用没有，默认不启用。PRD 09 第 6.4 节第 1 条：这个操作保留，但触发情形、是否复核、
     * 是否影响带动厂家的达标与返还还没定，“定之前不建议启用”。PRD 没有把它列成后台参数，所以是部署时的配置项，
     * 不进参数中心。只管“暂停”这一个操作：恢复和办理退出不受它影响，关掉以前暂停的企业照样能恢复。
     */
    private boolean operatorPauseEnabled = false;

    public boolean isOperatorPauseEnabled() {
        return operatorPauseEnabled;
    }

    public void setOperatorPauseEnabled(boolean operatorPauseEnabled) {
        this.operatorPauseEnabled = operatorPauseEnabled;
    }
}
