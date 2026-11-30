package com.sdp.masterdata.change;

/** 主数据变更单的状态，照 PRD 04 的 SM-25，一个不多一个不少。 */
public enum MasterChangeStatus {

    DRAFT("草稿"),
    ASSESSING("影响评估"),
    IN_REVIEW("待复核"),
    PENDING_EFFECTIVE("待生效"),
    EFFECTIVE("已生效"),
    REJECTED("已驳回"),
    WITHDRAWN("已撤回");

    private final String label;

    MasterChangeStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 内容还能改的状态：草稿，以及要先退回草稿才能改的驳回、撤回。 */
    public boolean editable() {
        return this == DRAFT;
    }
}
