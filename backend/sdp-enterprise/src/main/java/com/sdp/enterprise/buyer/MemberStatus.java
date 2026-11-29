package com.sdp.enterprise.buyer;

/**
 * 一条集团归并关系的状态。登记以后要另一个人复核，复核通过才按同一个购买主体归并。
 */
public enum MemberStatus {

    PENDING_REVIEW("待复核", true),
    ACTIVE("已生效", true),
    REJECTED("复核不通过", false),
    REMOVED("已解除", false);

    private final String label;
    private final boolean open;

    MemberStatus(String label, boolean open) {
        this.label = label;
        this.open = open;
    }

    public String label() {
        return label;
    }

    /** 这条关系还没结束（待复核或已生效）。一家企业同一时间最多有一条没结束的关系。 */
    public boolean open() {
        return open;
    }
}
