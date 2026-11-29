package com.sdp.enterprise.buyer;

/**
 * 购买主体的类型（PRD 05 第 1 节的 buyer_type）。
 */
public enum BuyerType {

    SINGLE("单一企业"),
    GROUP("关联集团");

    private final String label;

    BuyerType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
