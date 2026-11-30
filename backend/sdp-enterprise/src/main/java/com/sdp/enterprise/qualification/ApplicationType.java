package com.sdp.enterprise.qualification;

/**
 * 资格申请的类型。资格变更（增减资格大类）是可见范围变更流程的事，不在这里。
 */
public enum ApplicationType {

    /** 首次申请，也包括驳回、撤销以后重新申请。 */
    FIRST("首次申请"),
    /** 有效期届满前后的复核。 */
    RENEWAL("到期复核");

    private final String label;

    ApplicationType(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
