package com.sdp.audit;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 查询审计表 query_audit 的一行（不含摘要链的几列）。各项和列一一对应，含义见迁移脚本的列注释。
 * 没有任何放查询结果的项。
 */
public record QueryAuditRow(
        long enterpriseId,
        LocalDate auditDate,
        long auditId,
        LocalDateTime occurredAt,
        String outcome,
        String channel,
        boolean includesPrice,
        String actorType,
        String actorSide,
        long actorUserId,
        String actorName,
        String actorRoles,
        long buyerId,
        String memberVersion,
        Integer paramVersion,
        String viewCode,
        String conditions,
        int hitCells,
        int maskedCells,
        String maskedBreakdown,
        Integer exportRows,
        String exportNo,
        Integer errorCode,
        String requestId,
        String clientIp,
        String appName) {

    @Override
    public String toString() {
        return "QueryAuditRow[" + auditId + ", " + channel + "]";
    }
}
