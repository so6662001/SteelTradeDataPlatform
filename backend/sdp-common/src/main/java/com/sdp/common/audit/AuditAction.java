package com.sdp.common.audit;

/**
 * 具体的动作。每个动作属于一个操作类型。
 *
 * <p>业务任务要记一种这里没有的动作时，在这里加一项。名字会写进审计库，定了以后不要改名、不要删。
 */
public enum AuditAction {

    LOGIN(AuditCategory.LOGIN, "登录"),
    LOGOUT(AuditCategory.LOGIN, "退出登录"),
    PORTAL_SWITCH(AuditCategory.LOGIN, "切换身份"),
    CREDENTIAL_REJECTED(AuditCategory.LOGIN, "登录凭据验证不通过"),
    CROSS_SITE_REJECTED(AuditCategory.LOGIN, "跨站请求被拒绝"),
    ACCESS_DENIED(AuditCategory.LOGIN, "访问被拒绝"),

    ACCOUNT_CHANGE(AuditCategory.PERMISSION_CHANGE, "账号的新增、停用、启用"),
    ROLE_CHANGE(AuditCategory.PERMISSION_CHANGE, "角色、权限点、数据范围的变更"),
    ROLE_CONFLICT(AuditCategory.PERMISSION_CHANGE, "互斥的角色同时出现，都不生效"),
    DETAIL_ACCESS_AUTHORIZATION(AuditCategory.PERMISSION_CHANGE, "明细访问的授权、拒绝、回收"),
    ENTERPRISE_PROFILE_CHANGE(AuditCategory.PERMISSION_CHANGE, "企业板块档案的建立，身份类型、企业类型的变更"),
    ENTERPRISE_STATUS_CHANGE(AuditCategory.PERMISSION_CHANGE, "下游企业板块状态变更"),
    ADMISSION_SUBMIT(AuditCategory.PERMISSION_CHANGE, "下游准入申请的提交"),
    ADMISSION_REVIEW(AuditCategory.PERMISSION_CHANGE, "下游准入申请的审核"),
    AGREEMENT_CONFIRM(AuditCategory.PERMISSION_CHANGE, "协议的在线确认"),
    QUALIFICATION_SUBMIT(AuditCategory.PERMISSION_CHANGE, "厂家资格申请的提交"),
    QUALIFICATION_REVIEW(AuditCategory.PERMISSION_CHANGE, "厂家资格申请的初审、复核"),
    QUALIFICATION_STATUS_CHANGE(AuditCategory.PERMISSION_CHANGE, "厂家资格的暂停、恢复、到期、撤销，发起到期复核"),

    LISTING_CHANGE(AuditCategory.PERMISSION_CHANGE, "上架申请、上架方式、企业画像与经营大类申报的变更"),
    LISTING_REVIEW(AuditCategory.PERMISSION_CHANGE, "上架审核与运营下架"),
    DECLARATION_CHECK_FOLLOW_UP(AuditCategory.PERMISSION_CHANGE, "经营大类申报核对的提醒与跟进记录"),

    UPLOAD_RULE_CHANGE(AuditCategory.RULE_CHANGE, "上传条件规则变更"),
    UPLOAD_SETTING_CHANGE(AuditCategory.RULE_CHANGE, "上传设置变更"),

    KEY_CREATE(AuditCategory.KEY_OPERATION, "生成密钥"),
    KEY_ROTATE(AuditCategory.KEY_OPERATION, "轮换密钥"),
    KEY_DISABLE(AuditCategory.KEY_OPERATION, "停用密钥"),
    KEY_ENABLE(AuditCategory.KEY_OPERATION, "重新启用密钥"),
    KEY_WHITELIST_CHANGE(AuditCategory.KEY_OPERATION, "应用的 IP 白名单变更"),

    DATA_QUERY(AuditCategory.QUERY, "数据查询"),
    PRICE_QUERY(AuditCategory.QUERY, "含价格的查询"),

    DATA_EXPORT(AuditCategory.EXPORT, "数据导出"),
    PRICE_EXPORT(AuditCategory.EXPORT, "含价格的导出"),
    AUDIT_EXPORT(AuditCategory.EXPORT, "导出审计检索结果"),

    POOL_CHANGE(AuditCategory.POOL_CHANGE, "数据池变更"),

    PARAM_CHANGE(AuditCategory.PARAM_CHANGE, "后台参数变更"),
    MASTER_DATA_CHANGE(AuditCategory.PARAM_CHANGE, "主数据变更"),
    NOTIFY_TEMPLATE_CHANGE(AuditCategory.PARAM_CHANGE, "通知模板和通知通道的变更"),
    INGEST_QUOTA_CHANGE(AuditCategory.PARAM_CHANGE, "下游企业限流配额的调整"),
    QUALIFICATION_CHECKLIST_CHANGE(AuditCategory.PARAM_CHANGE, "厂家资格证明材料清单的变更"),

    REFERRAL_ESTABLISH(AuditCategory.REFERRAL_RELATION, "建立带动关系"),
    REFERRAL_TERMINATE(AuditCategory.REFERRAL_RELATION, "解除带动关系"),

    ROSTER_IMPORT(AuditCategory.ROSTER_TRANSFER, "导入协议户名单"),
    ROSTER_EXPORT(AuditCategory.ROSTER_TRANSFER, "导出协议户名单"),

    VISIBLE_SCOPE_CHANGE(AuditCategory.VISIBLE_SCOPE_CHANGE, "可见范围变更"),
    BUYER_GROUPING_CHANGE(AuditCategory.VISIBLE_SCOPE_CHANGE, "集团归并关系的登记、复核、解除"),

    PRICE_GATE_OPERATION(AuditCategory.PRICE_GATE, "价格闸口的申请、复核、开启、关闭"),

    REWARD_RULE_CHANGE(AuditCategory.REWARD_RULE_CHANGE, "带动奖励规则变更");

    private final AuditCategory category;
    private final String label;

    AuditAction(AuditCategory category, String label) {
        this.category = category;
        this.label = label;
    }

    public AuditCategory category() {
        return category;
    }

    public String label() {
        return label;
    }
}
