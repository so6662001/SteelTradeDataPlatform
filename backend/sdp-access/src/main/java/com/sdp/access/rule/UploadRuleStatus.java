package com.sdp.access.rule;

/**
 * 规则版本的状态（PRD 04 的 SM-09）。
 */
public enum UploadRuleStatus {

    /** 编辑中，还没有试算或保存。 */
    DRAFT("草稿"),
    /** 已保存，指定的生效时间还没到。 */
    PENDING("待生效"),
    /** 当前执行的版本，同一种数据类型只有一个。 */
    ACTIVE("生效中"),
    /** 被新版本取代。 */
    RETIRED("已失效");

    private final String label;

    UploadRuleStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
