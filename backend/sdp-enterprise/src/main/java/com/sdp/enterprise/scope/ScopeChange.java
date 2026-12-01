package com.sdp.enterprise.scope;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 一张可见范围变更单（PRD 05 的 SCOPE_CHANGE）。涉及的大类另见 {@link ScopeChangeCategory}。
 *
 * @param changeNo        给人看的变更单编号
 * @param buyerId         发起时这家企业所在的购买主体
 * @param enterpriseId    资格登记在哪家企业名下（被变更可见范围的厂家）
 * @param reason          发起时写的原因；没有为 null
 * @param effectiveDate   生效日；还没有定为 null
 * @param impactAvailable 发起时受影响的内容有没有来源
 * @param applicationId   增加的变更单对应的“资格变更”申请；减少的为 null
 * @param reviewNote      复核驳回的原因、通过时的说明；资格审核不通过时是审核的依据
 */
public record ScopeChange(long changeId, String changeNo, long buyerId, String buyerName, long enterpriseId,
        String enterpriseName, long qualificationId, ScopeChangeType type, ScopeChangeOrigin origin,
        ScopeChangeStatus status, long statusVersion, String reason, LocalDate effectiveDate,
        boolean impactAvailable, Long applicationId, String applicationNo, long submittedBy, String submittedByName,
        LocalDateTime submittedAt, Long reviewerId, String reviewerName, LocalDateTime reviewedAt, String reviewNote,
        LocalDateTime executedAt) {

    /** 换了状态以后的样子：别的照原样。 */
    public ScopeChange with(ScopeChangeStatus next) {
        return new ScopeChange(changeId, changeNo, buyerId, buyerName, enterpriseId, enterpriseName,
                qualificationId, type, origin, next, statusVersion + 1, reason, effectiveDate, impactAvailable,
                applicationId, applicationNo, submittedBy, submittedByName, submittedAt, reviewerId, reviewerName,
                reviewedAt, reviewNote, executedAt);
    }

    /** 复核有了结论以后的样子。 */
    public ScopeChange reviewed(ScopeChangeStatus next, LocalDate effective, long reviewer, String reviewerLabel,
            LocalDateTime at, String note) {
        return new ScopeChange(changeId, changeNo, buyerId, buyerName, enterpriseId, enterpriseName,
                qualificationId, type, origin, next, statusVersion + 1, reason, effective, impactAvailable,
                applicationId, applicationNo, submittedBy, submittedByName, submittedAt, reviewer, reviewerLabel, at,
                note, executedAt);
    }

    /** 资格审核不通过以后的样子：记下审核的依据。 */
    public ScopeChange qualificationRejected(String basis) {
        return new ScopeChange(changeId, changeNo, buyerId, buyerName, enterpriseId, enterpriseName,
                qualificationId, type, origin, ScopeChangeStatus.REJECTED, statusVersion + 1, reason, effectiveDate,
                impactAvailable, applicationId, applicationNo, submittedBy, submittedByName, submittedAt, reviewerId,
                reviewerName, reviewedAt, basis, executedAt);
    }

    /** 执行以后的样子。 */
    public ScopeChange executed(LocalDateTime at) {
        return new ScopeChange(changeId, changeNo, buyerId, buyerName, enterpriseId, enterpriseName,
                qualificationId, type, origin, ScopeChangeStatus.EXECUTED, statusVersion + 1, reason, effectiveDate,
                impactAvailable, applicationId, applicationNo, submittedBy, submittedByName, submittedAt, reviewerId,
                reviewerName, reviewedAt, reviewNote, at);
    }

    /** 名称、原因是人写的或者企业的，不进日志。 */
    @Override
    public String toString() {
        return "ScopeChange[changeId=" + changeId + ", enterpriseId=" + enterpriseId + ", type=" + type
                + ", status=" + status + ", statusVersion=" + statusVersion + "]";
    }
}
