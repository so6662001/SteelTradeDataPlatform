package com.sdp.access.price;

/**
 * 一家下游经销企业价格上传的状态（PRD 04 的 SM-11）。
 */
public enum PriceUploadStatus {

    /** 默认。接口对价格字段：丢弃不落盘，提示 PRICE_DROPPED。 */
    OFF("关闭", false),

    /** 已确认条款，价格参与对上游的聚合披露。范围内接收，范围外丢弃。 */
    ON_SHARE("开启·参与披露", true),

    /** 价格只用于本企业自查和行业对标（P1，需求文档 N-06 待确认）。范围内接收，范围外丢弃。 */
    ON_SELF("开启·仅自查与对标", true);

    private final String label;
    private final boolean enabled;

    PriceUploadStatus(String label, boolean enabled) {
        this.label = label;
        this.enabled = enabled;
    }

    /** PRD 里的叫法。 */
    public String label() {
        return label;
    }

    /** 是不是开着（两种开启都算）。 */
    public boolean enabled() {
        return enabled;
    }
}
