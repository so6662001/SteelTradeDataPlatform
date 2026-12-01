package com.sdp.enterprise.qualification;

/**
 * 资格申请的类型。
 */
public enum ApplicationType {

    /** 首次申请，也包括驳回、撤销以后重新申请。 */
    FIRST("首次申请"),
    /** 有效期届满前后的复核。 */
    RENEWAL("到期复核"),
    /**
     * 资格变更：已有资格的厂家申请增加资格大类（UP-117）。只含要增加的大类，不是资格的“最近一份申请”，审核过程不动资格的状态；
     * 复核通过以后不直接登记，交给可见范围变更单（SM-02）复核、到生效日再登记。减少资格大类不用资格审核，没有申请。
     */
    CHANGE("资格变更");

    private final String label;

    ApplicationType(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
