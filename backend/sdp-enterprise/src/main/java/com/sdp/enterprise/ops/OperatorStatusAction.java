package com.sdp.enterprise.ops;

/**
 * 运营对一家下游企业的板块状态能做的操作（原型企业管理页的三个按钮）。
 */
public enum OperatorStatusAction {

    /** 暂停板块服务：正常变成已暂停。 */
    PAUSE,

    /** 恢复为正常：运营暂停的才能由运营恢复。 */
    RESUME,

    /** 办理退出：企业已经申请退出、冷静期已满，办结为已退出。 */
    COMPLETE_EXIT
}
