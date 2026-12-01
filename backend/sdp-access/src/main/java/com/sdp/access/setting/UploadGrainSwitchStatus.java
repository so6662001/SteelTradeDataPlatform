package com.sdp.access.setting;

/**
 * 一次粒度切换的状态（PRD 04 的 SM-10）。只有这三个。
 */
public enum UploadGrainSwitchStatus {

    PENDING("待生效"),
    ACTIVE("已生效"),
    CANCELLED("已取消");

    private final String label;

    UploadGrainSwitchStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
