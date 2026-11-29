package com.sdp.common.notify;

/**
 * 一条通知要人注意的程度，站内信列表按它显示（原型运营工作台“通知”卡片上的三种颜色）。
 */
public enum NotifyLevel {
    /** 知会 */
    INFO,
    /** 需要留意或尽快处理 */
    WARN,
    /** 出了问题 */
    ERROR
}
