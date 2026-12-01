package com.sdp.enterprise.scope;

/**
 * 可见范围变更单的状态（PRD 04 的 SM-02），六个，一个不多一个不少。
 */
public enum ScopeChangeStatus {

    PENDING_QUALIFICATION("待资格审核"),
    PENDING_REVIEW("待复核"),
    PENDING_EFFECTIVE("待生效"),
    EXECUTED("已执行"),
    REJECTED("已驳回"),
    WITHDRAWN("已撤回");

    private final String label;

    ScopeChangeStatus(String label) {
        this.label = label;
    }

    /** SM-02 里的叫法。 */
    public String label() {
        return label;
    }

    /** 还没有办完：待资格审核、待复核、待生效。 */
    public boolean open() {
        return this == PENDING_QUALIFICATION || this == PENDING_REVIEW || this == PENDING_EFFECTIVE;
    }
}
