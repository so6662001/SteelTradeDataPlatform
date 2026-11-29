package com.sdp.common.auth;

/**
 * 一项功能里的具体动作。矩阵里有几个格子写的是“●（申请）”“●（复核）”这样的限定：
 * 这个角色对这项功能可操作，但只能做括号里的动作。
 *
 * <p>接口声明权限时，动作属于这种被限定的功能就要写明是哪个动作；不写（{@link #ANY}）时，
 * 只有不带限定的 ● 才放行，带限定的角色一律拒绝。
 */
public enum FeatureAction {

    /** 不限定动作 */
    ANY("不限定"),
    /** 价格数据管控：提交开闸、关闸申请 */
    APPLY("申请"),
    /** 价格数据管控：价格数据的隔离处置 */
    QUARANTINE("隔离处置"),
    /** 价格数据管控：复核闸口申请 */
    REVIEW("复核"),
    /** 带动奖励规则：配置规则 */
    CONFIGURE("配置"),
    /** 带动奖励规则：审核 */
    AUDIT("审核"),
    /** 带动奖励规则：奖励发放的复核 */
    PAYOUT_REVIEW("发放复核");

    private final String label;

    FeatureAction(String label) {
        this.label = label;
    }

    /** PRD 矩阵里的写法。 */
    public String label() {
        return label;
    }
}
