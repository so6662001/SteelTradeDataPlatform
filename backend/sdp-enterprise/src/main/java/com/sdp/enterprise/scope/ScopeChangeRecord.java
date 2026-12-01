package com.sdp.enterprise.scope;

import java.time.LocalDateTime;

/**
 * 可见范围变更的一条操作记录。
 *
 * @param toStatus     变更单之后的状态
 * @param operatorId   操作人；调度任务为 null
 * @param operatorName 操作人的姓名；调度任务是“系统”
 * @param note         原因、依据、执行的结果；没有为 null
 */
public record ScopeChangeRecord(long recordId, long changeId, String changeNo, String buyerName, long enterpriseId,
        String enterpriseName, ScopeChangeAction action, ScopeChangeStatus toStatus, ScopeChangeActor actor,
        Long operatorId, String operatorName, String note, LocalDateTime createdAt) {
}
