package com.sdp.enterprise.listing;

/** 为什么下架（SM-05 的“已上架 → 已下架”的三种情况）。枚举名会写进数据库，定了以后不要改。 */
public enum DelistReason {

    /** 企业自己改为不上架。 */
    ENTERPRISE(ListingActor.ENTERPRISE, "企业改为不上架"),

    /** 运营下架。 */
    OPERATOR(ListingActor.OPERATOR, "运营下架"),

    /** 企业退出板块。 */
    EXIT(ListingActor.SYSTEM, "企业退出板块");

    private final ListingActor actor;
    private final String label;

    DelistReason(ListingActor actor, String label) {
        this.actor = actor;
        this.label = label;
    }

    /** 这种情况是谁触发的。 */
    public ListingActor actor() {
        return actor;
    }

    public String label() {
        return label;
    }
}
