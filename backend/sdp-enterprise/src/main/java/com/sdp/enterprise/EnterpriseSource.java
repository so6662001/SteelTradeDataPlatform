package com.sdp.enterprise;

/**
 * 入驻来源（PRD 05 第 1 节的 source；取值照原型的企业管理页）。
 */
public enum EnterpriseSource {

    MILL_REFERRAL("厂家带动"),
    AGENT_REFERRAL("一级代理带动"),
    PLATFORM_INVITE("平台运营邀请"),
    SELF_REGISTERED("自主注册");

    private final String label;

    EnterpriseSource(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
