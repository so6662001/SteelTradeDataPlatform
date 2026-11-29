package com.sdp.enterprise.buyer;

/**
 * 关联企业在集团里的角色（原型企业管理页“新增关联企业”）。
 *
 * <p>关联贸易公司在名录里标注“关联企业”；关联生产企业的资格大类要另走厂家资格审核。这些由后面的任务按这个角色去做。
 */
public enum MemberRole {

    AFFILIATED_TRADER("关联贸易公司"),
    AFFILIATED_MILL("关联生产企业");

    private final String label;

    MemberRole(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
