package com.sdp.enterprise.qualification;

/**
 * 初审核对一份证明材料的结论。
 */
public enum MaterialVerdict {

    MATCHED("相符"),
    UNMATCHED("不符");

    private final String label;

    MaterialVerdict(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
