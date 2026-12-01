package com.sdp.enterprise.scope;

/**
 * 操作记录里做了什么。
 */
public enum ScopeChangeAction {

    SUBMIT("发起"),
    QUALIFICATION_PASS("资格审核通过"),
    QUALIFICATION_REJECT("资格审核不通过"),
    REVIEW_APPROVE("复核通过"),
    REVIEW_REJECT("复核驳回"),
    WITHDRAW("发起人撤回"),
    EXECUTE("到生效日执行");

    private final String label;

    ScopeChangeAction(String label) {
        this.label = label;
    }

    /** 中文叫法。 */
    public String label() {
        return label;
    }
}
