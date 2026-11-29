package com.sdp.audit;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 操作审计表 audit_log 的一行（不含摘要链的几列）。各项和列一一对应，含义见迁移脚本的列注释。
 *
 * <p>枚举在这里都是名字的字符串：从审计库读回来校验摘要时，遇到这一版代码不认识的名字也能照常处理。
 */
public record AuditRow(
        long enterpriseId,
        LocalDate auditDate,
        long auditId,
        long opId,
        LocalDateTime occurredAt,
        String outcome,
        String category,
        String action,
        String actorType,
        String actorSide,
        long actorUserId,
        String actorName,
        String actorRoles,
        long targetEnterpriseId,
        String objectType,
        String objectId,
        String summary,
        String reason,
        String refNo,
        String beforeValue,
        String afterValue,
        Integer errorCode,
        String failureReason,
        String requestId,
        String clientIp,
        String appName) {

    /** 只带标识和动作：免得随手打日志把操作内容和前后值带出去。 */
    @Override
    public String toString() {
        return "AuditRow[" + auditId + ", " + action + ", " + outcome + "]";
    }
}
