package com.sdp.engine.admission;

/**
 * 出数的出口。只用来留痕和记范围外请求；准入的规则不因出口而异（PV-87、PV-118）。
 */
public enum QueryExit {
    /** 看板。 */
    DASHBOARD,
    /** 多维查询。 */
    MULTI_DIM_QUERY,
    /** 量价视图。 */
    VOLUME_PRICE_VIEW,
    /** 导出。 */
    EXPORT,
    /** 查询方案（保存、打开、执行）。 */
    SAVED_QUERY,
    /** 定时发送。 */
    SCHEDULED_SEND,
    /** 拉取接口。 */
    PULL_API
}
