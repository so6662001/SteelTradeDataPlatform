package com.sdp.enterprise.qualification;

import java.time.LocalDateTime;

/**
 * 审核与变更记录里的一条（PRD 05 的 QUALIFICATION_REVIEW）。
 *
 * @param applicationId 相关的申请；暂停、恢复、到期、撤销没有
 * @param renewal       相关的申请是不是到期复核
 * @param result        审核的结论；不是审核的为 null
 * @param fromStatus    资格原来的状态；原来没有申请过为 null
 * @param operatorId    操作人；调度任务为 null
 * @param reasonCode    暂停、撤销的原因
 * @param basis         写明的依据或理由
 */
public record ReviewRecord(long recordId, long qualificationId, Long applicationId, long enterpriseId,
        String enterpriseName, RecordStep step, boolean renewal, ReviewResult result, QualificationStatus fromStatus,
        QualificationStatus toStatus, QualificationActor actor, Long operatorId, String operatorName,
        SuspendReason reasonCode, String basis, LocalDateTime createdAt) {
}
