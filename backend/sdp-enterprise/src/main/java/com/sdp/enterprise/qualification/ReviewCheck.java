package com.sdp.enterprise.qualification;

/**
 * 初审要逐项给结论的四项审核内容（OP-25，原型审核弹窗）。
 */
public enum ReviewCheck {

    CAPACITY("是否有自己的生产能力"),
    IN_SCOPE("资格品类是否在受理范围内"),
    BRAND_OWNED("品牌是否归其所有"),
    AFFILIATES_CHECKED("集团关联企业是否已核对");

    private final String label;

    ReviewCheck(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
