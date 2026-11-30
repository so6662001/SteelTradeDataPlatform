package com.sdp.enterprise.qualification;

/**
 * SM-01 里能触发转换的三方。
 */
public enum QualificationActor {

    /** 厂家的企业管理员。 */
    ENTERPRISE_ADMIN("企业管理员"),
    /** 平台运营。 */
    OPERATOR("运营"),
    /** 到期检查的定时任务。 */
    SCHEDULER("调度任务");

    private final String label;

    QualificationActor(String label) {
        this.label = label;
    }

    /** 中文叫法。 */
    public String label() {
        return label;
    }
}
