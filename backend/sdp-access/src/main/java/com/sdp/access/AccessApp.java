package com.sdp.access;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 一个接入应用（PRD 05 的 ACCESS_APP）。这里没有密钥：密钥在 {@link AccessSecret}，而且只有编号、末四位和有效期，没有明文。
 *
 * @param appId            应用的内部标识（雪花）
 * @param enterpriseId     所属企业
 * @param env              所在环境
 * @param appKey           应用标识（给 ERP 放在 X-App-Key 里的那一串）
 * @param name             应用名称
 * @param sourceSystem     来源系统编码，例如 SRC-HQ
 * @param sourceSystemName 来源系统的名称
 * @param status           状态（SM-06）
 * @param whitelistEnabled IP 白名单开没开
 * @param whitelist        IP 白名单的条目（规范写法）；没开的时候也可以留着
 * @param rotationEndsAt   并行期到什么时候（不含这一刻）；只有轮换中有
 * @param disabledBy       谁停用的；只有已停用有
 * @param version          版本号，从 1 起，每改一次加 1。网关的缓存按它失效
 * @param createdAt        创建时间
 * @param updatedAt        最近一次改动的时间
 */
public record AccessApp(long appId, long enterpriseId, AccessEnv env, String appKey, String name, String sourceSystem,
                        String sourceSystemName, AccessAppStatus status, boolean whitelistEnabled,
                        List<String> whitelist, LocalDateTime rotationEndsAt, AccessDisabledBy disabledBy,
                        long version, LocalDateTime createdAt, LocalDateTime updatedAt) {

    public AccessApp {
        whitelist = List.copyOf(whitelist);
    }
}
