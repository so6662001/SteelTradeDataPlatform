package com.sdp.enterprise.listing;

/**
 * 上架方式（DN-02，已确认 D-03）：实名、匿名、只对指定厂家可见，由下游自选；另有“不上架”。
 * “对指定厂家不可见”是二期的，本版没有。枚举名会写进数据库，定了以后不要改。
 */
public enum ListingMode {

    REAL_NAME("实名上架", true),
    ANONYMOUS("匿名带编号", true),
    DESIGNATED("只对指定厂家可见", true),
    NONE("不上架", false);

    private final String label;
    private final boolean listed;

    ListingMode(String label, boolean listed) {
        this.label = label;
        this.listed = listed;
    }

    public String label() {
        return label;
    }

    /** 是不是一种“在名录里”的方式（除了“不上架”都是）。 */
    public boolean listed() {
        return listed;
    }
}
