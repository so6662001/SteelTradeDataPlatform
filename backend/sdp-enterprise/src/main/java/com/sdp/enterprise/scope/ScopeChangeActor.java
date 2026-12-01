package com.sdp.enterprise.scope;

/**
 * SM-02 的转换由谁触发。
 */
public enum ScopeChangeActor {

    /** 厂家的企业管理员。 */
    ENTERPRISE_ADMIN,
    /** 平台运营。 */
    OPERATOR,
    /** 调度任务。 */
    SCHEDULER
}
