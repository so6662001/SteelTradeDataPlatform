package com.sdp.enterprise.qualification;

/**
 * 初审要逐项给结论的四项审核内容（OP-25，原型审核弹窗）。
 */
public enum ReviewCheck {

    CAPACITY("是否有自己的生产能力", "否"),
    IN_SCOPE("资格品类是否在受理范围内", "不在"),
    BRAND_OWNED("品牌是否归其所有", "否"),
    AFFILIATES_CHECKED("集团关联企业是否已核对", "有疑问");

    private final String label;
    private final String unsatisfiedLabel;

    ReviewCheck(String label, String unsatisfiedLabel) {
        this.label = label;
        this.unsatisfiedLabel = unsatisfiedLabel;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }

    /** 这一项不满足时，原型审核弹窗里选的那个答案。 */
    public String unsatisfiedLabel() {
        return unsatisfiedLabel;
    }
}
