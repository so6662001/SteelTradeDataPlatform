package com.sdp.enterprise.status;

/**
 * 是哪一方触发的状态变化。
 */
public enum StatusActorType {

    /** 这家企业自己的企业管理员 */
    ENTERPRISE("企业管理员"),
    /** 平台运营人员 */
    OPERATOR("运营"),
    /** 系统：调度任务、数据处理 */
    SYSTEM("系统");

    private final String label;

    StatusActorType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
