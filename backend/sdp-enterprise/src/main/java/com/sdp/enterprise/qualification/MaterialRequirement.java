package com.sdp.enterprise.qualification;

/**
 * 材料清单项的要求（原型“材料清单配置”）。
 */
public enum MaterialRequirement {

    REQUIRED("必传"),
    ANY_OF_GROUP("同组任选其一");

    private final String label;

    MaterialRequirement(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
