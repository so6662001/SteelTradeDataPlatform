package com.sdp.common.auth;

/**
 * 矩阵格子里不限制“能做哪些动作”、但业务代码要知道的附注。
 */
public enum GrantNote {

    /** 上游数据分析员的导出受配额约束，配额由导出功能自己判断 */
    QUOTA_LIMITED("受配额"),
    /** 下游接口对接员的工作台不含业务数值：工作台接口对这个角色不返回销量、库存、金额等数值 */
    NO_BUSINESS_FIGURES("不含业务数值"),
    /** 下游企业管理员默认就有“查看价格与金额列” */
    DEFAULT_GRANT("默认");

    private final String label;

    GrantNote(String label) {
        this.label = label;
    }

    /** PRD 矩阵里的写法。 */
    public String label() {
        return label;
    }
}
