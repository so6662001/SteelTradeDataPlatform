package com.sdp.common.audit;

/**
 * 操作主体是什么。
 */
public enum AuditActorType {

    /** 登录的人 */
    USER,
    /** 系统任务：定时任务、消息消费 */
    SYSTEM,
    /** 没有登录：只用于登录失败这类还不知道是谁的操作 */
    ANONYMOUS
}
