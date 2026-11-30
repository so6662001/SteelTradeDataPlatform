package com.sdp.access;

import java.time.LocalDateTime;

/**
 * 应用上发生了一件事。给同一个进程里关心的一方（{@link AccessAppListener}）用，里面没有密钥。
 *
 * @param type         发生了什么
 * @param appId        应用的内部标识
 * @param enterpriseId 所属企业
 * @param env          环境
 * @param appKey       应用标识
 * @param status       事情发生以后应用的状态
 * @param version      事情发生以后应用的版本号
 * @param occurredAt   发生的时间
 */
public record AccessAppEvent(Type type, long appId, long enterpriseId, AccessEnv env, String appKey,
                             AccessAppStatus status, long version, LocalDateTime occurredAt) {

    /** 事情的种类。前五种和 SM-06 的转换一一对应（两条停用算一种），白名单变更不改状态。 */
    public enum Type {
        CREATED,
        ROTATION_STARTED,
        ROTATION_FINISHED,
        DISABLED,
        ENABLED,
        WHITELIST_CHANGED
    }
}
