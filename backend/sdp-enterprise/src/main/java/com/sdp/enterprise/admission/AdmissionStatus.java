package com.sdp.enterprise.admission;

/**
 * 下游准入申请的状态（PRD 04 的 SM-03）。
 */
public enum AdmissionStatus {

    PENDING("待审核"),
    RETURNED("退回补充"),
    APPROVED("已通过"),
    INTENT("登记意向"),
    DEFERRED("暂缓");

    private final String label;

    AdmissionStatus(String label) {
        this.label = label;
    }

    /** PRD 里的叫法。 */
    public String label() {
        return label;
    }
}
