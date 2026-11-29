package com.sdp.common.audit;

/**
 * 操作类型：审计按它分类，审计日志页按它筛选。
 *
 * <p>前十项是 SEC-04 逐项列出的，第十一项是 US-S13 另外列出的，最后两项是原型审计日志页列出的。
 * 名字会写进审计库，定了以后不要改名、不要删；不再用的标 {@code @Deprecated}。
 */
public enum AuditCategory {

    LOGIN("登录", true),
    PERMISSION_CHANGE("权限变更", true),
    RULE_CHANGE("规则变更", true),
    KEY_OPERATION("密钥操作", true),
    QUERY("查询", true),
    EXPORT("导出", true),
    POOL_CHANGE("数据池变更", true),
    PARAM_CHANGE("后台参数变更", true),
    REFERRAL_RELATION("带动关系的建立与解除", true),
    ROSTER_TRANSFER("协议户名单的导入与导出", true),
    VISIBLE_SCOPE_CHANGE("可见范围变更", false),
    PRICE_GATE("价格闸口操作", false),
    REWARD_RULE_CHANGE("奖励规则变更", false);

    private final String label;
    private final boolean listedInSec04;

    AuditCategory(String label, boolean listedInSec04) {
        this.label = label;
        this.listedInSec04 = listedInSec04;
    }

    /** 中文名，和 PRD 的叫法一致。 */
    public String label() {
        return label;
    }

    /** 是不是 SEC-04 逐项列出的那十类。 */
    public boolean listedInSec04() {
        return listedInSec04;
    }
}
