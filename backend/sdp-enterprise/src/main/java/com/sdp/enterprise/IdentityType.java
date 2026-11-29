package com.sdp.enterprise;

/**
 * 身份类型（PRD 05 第 1 节）。一家企业可以两种都有，两种身份的数据权限互不相通。
 */
public enum IdentityType {

    UPSTREAM("上游"),
    DOWNSTREAM("下游");

    private final String label;

    IdentityType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
