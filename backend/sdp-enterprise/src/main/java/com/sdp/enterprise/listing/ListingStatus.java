package com.sdp.enterprise.listing;

/**
 * 上架状态（PRD 04 的 SM-05）：一家下游企业在名录中的上架情况。枚举名会写进数据库，定了以后不要改。
 *
 * <p>没有上架记录的企业就是“未上架”。
 */
public enum ListingStatus {

    /** 尚未选择上架方式，或选择了“不上架”。 */
    NOT_LISTED("未上架"),

    /** 已选择上架方式并确认画像，等待运营审核。 */
    PENDING("待审核"),

    /** 在名录中可见。方式为实名、匿名、只对指定厂家可见三者之一。 */
    LISTED("已上架"),

    /** 企业改为不上架、退出，或运营下架。 */
    DELISTED("已下架");

    private final String label;

    ListingStatus(String label) {
        this.label = label;
    }

    /** PRD 里的叫法。 */
    public String label() {
        return label;
    }
}
