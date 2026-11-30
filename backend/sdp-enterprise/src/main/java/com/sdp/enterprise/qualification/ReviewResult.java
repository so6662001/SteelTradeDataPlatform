package com.sdp.enterprise.qualification;

/**
 * 初审、复核的结论。初审：通过、驳回、要求补充；复核：通过、驳回、退回初审。
 */
public enum ReviewResult {

    PASS("通过"),
    REJECT("驳回"),
    SUPPLEMENT("要求补充"),
    RETURN("退回初审");

    private final String label;

    ReviewResult(String label) {
        this.label = label;
    }

    /** 中文叫法。 */
    public String label() {
        return label;
    }
}
