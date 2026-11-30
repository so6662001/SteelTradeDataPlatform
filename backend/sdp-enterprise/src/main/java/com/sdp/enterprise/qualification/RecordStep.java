package com.sdp.enterprise.qualification;

/**
 * 审核与变更记录里的环节。
 */
public enum RecordStep {

    SUBMIT("提交"),
    FIRST_REVIEW("初审"),
    SECOND_REVIEW("复核"),
    RENEWAL_START("发起到期复核"),
    SUSPEND("暂停"),
    RESUME("恢复"),
    EXPIRE("到期"),
    REVOKE_PROPOSE("提出撤销"),
    REVOKE_DECLINE("不同意撤销"),
    REVOKE("撤销");

    private final String label;

    RecordStep(String label) {
        this.label = label;
    }

    /** 中文叫法。 */
    public String label() {
        return label;
    }
}
