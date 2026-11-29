package com.sdp.common.audit;

import com.sdp.common.context.PortalSide;

/**
 * 操作主体属于哪一方（PRD 05 的 AUDIT_LOG.actor_side：上游、下游、平台、系统）。
 */
public enum AuditSide {

    /** 上游厂家端 */
    UPSTREAM,
    /** 下游钢贸端 */
    DOWNSTREAM,
    /** 平台运营后台 */
    PLATFORM,
    /** 系统任务 */
    SYSTEM;

    public static AuditSide of(PortalSide side) {
        return switch (side) {
            case UPSTREAM -> UPSTREAM;
            case DOWNSTREAM -> DOWNSTREAM;
            case PLATFORM -> PLATFORM;
        };
    }
}
