package com.sdp.enterprise;

/**
 * 企业类型：运营做“身份类型认定”的结论（原型的企业管理页）。认定以前是 {@link #UNDETERMINED}。
 */
public enum EnterpriseType {

    UNDETERMINED("尚未认定"),
    MANUFACTURER("生产厂家"),
    AFFILIATED_TRADER("厂家关联贸易公司"),
    TRADER("贸易企业");

    private final String label;

    EnterpriseType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
