package com.sdp.params;

/**
 * 变更的状态，照 PRD 04 的 SM-26。名字写进库里，定了以后不要改。
 */
public enum ParamChangeStatus {

    IN_REVIEW("待复核"),
    PENDING_EFFECTIVE("待生效"),
    EFFECTIVE("已生效"),
    REJECTED("已驳回"),
    WITHDRAWN("已撤回"),
    SUPERSEDED("已被取代");

    private final String label;

    ParamChangeStatus(String label) {
        this.label = label;
    }

    /** PRD 里的叫法。 */
    public String label() {
        return label;
    }

    /** 在途：待复核或待生效。同一个对象同时只能有一条在途的变更。 */
    public boolean inFlight() {
        return this == IN_REVIEW || this == PENDING_EFFECTIVE;
    }
}
