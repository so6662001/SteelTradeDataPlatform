package com.sdp.access.price;

/**
 * 对价格上传能做的动作（PRD 04 的 SM-11 图上的边）。
 */
public enum PriceUploadAction {

    /** 企业管理员确认价格数据授权条款后开启，价格参与披露。 */
    OPEN_SHARE,

    /** 开启并选择仅自查与对标。 */
    OPEN_SELF,

    /** 变更披露用途：改成仅自查与对标。 */
    USAGE_TO_SELF,

    /** 变更披露用途：改成参与披露。 */
    USAGE_TO_SHARE,

    /** 关闭。 */
    CLOSE,

    /** 清除已上传的价格与金额。不改变状态。 */
    PURGE
}
