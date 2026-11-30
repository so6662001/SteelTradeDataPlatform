package com.sdp.enterprise.qualification;

/**
 * 厂家资格的状态（PRD 04 的 SM-01），九个。“未申请”不进库：这家企业没有资格那一行就是未申请。
 */
public enum QualificationStatus {

    /** 以上游身份进入板块，尚未提交。 */
    NONE("未申请"),
    /** 已提交，等待运营初审。 */
    PENDING_FIRST("待初审"),
    /** 运营要求补充材料。 */
    SUPPLEMENT("待补充"),
    /** 初审通过，等待另一人复核。 */
    PENDING_SECOND("待复核"),
    /** 初审或复核不通过。 */
    REJECTED("已驳回"),
    /** 资格有效。 */
    APPROVED("已通过"),
    /** 材料过期、停产待核实等，由运营暂停。 */
    SUSPENDED("已暂停"),
    /** 有效期届满且未通过复核。 */
    EXPIRED("已到期"),
    /** 申报不实等，由运营撤销。 */
    REVOKED("已撤销");

    private final String label;

    QualificationStatus(String label) {
        this.label = label;
    }

    /** PRD 里的叫法。 */
    public String label() {
        return label;
    }
}
