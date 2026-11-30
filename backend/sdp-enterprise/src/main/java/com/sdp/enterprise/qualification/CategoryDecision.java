package com.sdp.enterprise.qualification;

/**
 * 初审对一个申报的资格大类的结论。
 */
public enum CategoryDecision {

    REGISTER("登记"),
    NOT_REGISTER("不登记");

    private final String label;

    CategoryDecision(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
