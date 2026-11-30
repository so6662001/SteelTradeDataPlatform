package com.sdp.enterprise.listing;

/** 申报核对的跟进状态（PG-O05 的“申报核对”页签）。枚举名会写进数据库，定了以后不要改。 */
public enum CheckStatus {

    FOLLOW_UP("待跟进", true),
    REMINDED("已提醒", true),
    CORRECTED("企业已更正", false),
    EXPLAINED("已说明", false);

    private final String label;
    private final boolean open;

    CheckStatus(String label, boolean open) {
        this.label = label;
        this.open = open;
    }

    public String label() {
        return label;
    }

    /** 还在跟进（可以提醒、可以记录说明）。 */
    public boolean open() {
        return open;
    }
}
