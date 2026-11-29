package com.sdp.common.audit;

/**
 * 查询结果从哪个出口出去（PRD 05 的 QUERY_AUDIT.channel：页面、导出、定时发送、接口四个出口，页面分看板和多维查询）。
 * 名字会写进审计库，不要改名。
 */
public enum QueryChannel {

    DASHBOARD("看板", false),
    MULTIDIM_QUERY("多维查询", false),
    EXPORT("导出", true),
    SCHEDULED_DELIVERY("定时发送", true),
    OPEN_API("接口", false);

    private final String label;
    private final boolean leavesPlatform;

    QueryChannel(String label, boolean leavesPlatform) {
        this.label = label;
        this.leavesPlatform = leavesPlatform;
    }

    public String label() {
        return label;
    }

    /** 结果是不是以文件的形式离开平台。是的话查询审计当场写进审计库，不攒批。 */
    public boolean leavesPlatform() {
        return leavesPlatform;
    }
}
