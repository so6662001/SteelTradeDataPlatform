package com.sdp.enterprise.buyer;

/**
 * 关联依据（原型企业管理页“新增关联企业”的选项）。
 */
public enum AffiliationBasis {

    EQUITY("工商登记的股权关系（控股或同一母公司）"),
    SAME_CONTROLLER("同一实际控制人"),
    SELF_DECLARED("企业自行申报并提供证明"),
    CONTRACT_CONTROL("协议控制");

    private final String label;

    AffiliationBasis(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
