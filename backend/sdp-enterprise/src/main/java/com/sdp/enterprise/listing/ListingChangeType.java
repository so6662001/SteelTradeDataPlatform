package com.sdp.enterprise.listing;

/** 变更记录的类型。枚举名会写进数据库，定了以后不要改。 */
public enum ListingChangeType {

    /** 上架状态：申请、审核、下架。 */
    STATUS("上架状态"),

    /** 上架方式（含指定厂家的名单）。 */
    MODE("上架方式"),

    /** 企业画像。 */
    PROFILE("企业画像");

    private final String label;

    ListingChangeType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
