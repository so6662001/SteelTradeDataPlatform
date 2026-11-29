package com.sdp.enterprise.buyer;

/**
 * 购买主体的状态。算“家数”时只算 {@link #ACTIVE} 的：一个集团算一家，被归并进去的企业自己的购买主体不再算。
 */
public enum BuyerStatus {

    ACTIVE("有效"),
    MERGED("已归并进别的购买主体");

    private final String label;

    BuyerStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
