package com.sdp.enterprise.admission;

/**
 * 运营对一份待审核的申请能下的四种结论（PG-O05 准入审核页签），各对应 SM-03 的一条转换。
 */
public enum AdmissionConclusion {

    APPROVE(AdmissionTransition.APPROVE, "通过"),
    RETURN(AdmissionTransition.RETURN, "退回补充"),
    REGISTER_INTENT(AdmissionTransition.REGISTER_INTENT, "登记意向"),
    DEFER(AdmissionTransition.DEFER, "暂缓");

    private final AdmissionTransition transition;
    private final String label;

    AdmissionConclusion(AdmissionTransition transition, String label) {
        this.transition = transition;
        this.label = label;
    }

    public AdmissionTransition transition() {
        return transition;
    }

    public String label() {
        return label;
    }
}
