package com.sdp.enterprise.qualification;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 一份资格申请。要求补充以后重新提交还是这一份，{@code submitSeq} 加 1。
 *
 * @param applicationNo        给人看的申请编号
 * @param hasSteel             最近一次提交申报的大类里有没有钢材
 * @param submittedBy          最近一次提交的人（运营发起的到期复核是发起的运营）
 * @param affiliates           企业申报的集团关联企业名称
 * @param reviewNote           最近一次审核写的依据
 * @param reviewChecks         初审对四项审核内容的结论；还没有初审是空的
 * @param registeredAffiliates 初审核对后拟登记的集团关联企业名称
 * @param grantedValidTo       初审拟定的有效期至
 * @param decidedAt            有了最终结论的时间
 */
public record QualificationApplication(long applicationId, String applicationNo, long qualificationId,
        long enterpriseId, String enterpriseName, ApplicationType type, ApplicationStatus status, long statusVersion,
        boolean hasSteel, boolean hasNonSteel, int submitSeq, long submittedBy, String submittedByName,
        LocalDateTime firstSubmittedAt, LocalDateTime submittedAt, List<String> affiliates, Long firstReviewerId,
        String firstReviewerName, LocalDateTime firstReviewedAt, Long secondReviewerId, String secondReviewerName,
        LocalDateTime secondReviewedAt, String reviewNote, Map<ReviewCheck, Boolean> reviewChecks,
        List<String> registeredAffiliates, LocalDate grantedValidTo, LocalDateTime decidedAt) {

    public QualificationApplication {
        affiliates = affiliates == null ? List.of() : List.copyOf(affiliates);
        reviewChecks = reviewChecks == null ? Map.of() : Map.copyOf(reviewChecks);
        registeredAffiliates = registeredAffiliates == null ? List.of() : List.copyOf(registeredAffiliates);
    }

    public boolean renewal() {
        return type == ApplicationType.RENEWAL;
    }

    /** 是不是资格变更（增加资格大类）的申请。 */
    public boolean change() {
        return type == ApplicationType.CHANGE;
    }
}
