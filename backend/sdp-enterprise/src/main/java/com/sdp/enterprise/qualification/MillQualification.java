package com.sdp.enterprise.qualification;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 一家厂家的资格（PRD 05 的 MILL_QUALIFICATION）。一家企业一份；状态不会是“未申请”（未申请没有这一行）。
 *
 * @param enterpriseName       最近一次提交时企业在货袋子认证的名称
 * @param statusVersion        状态版本号，每变一次加 1
 * @param hasSteel             登记的资格大类里有没有钢材（还没有通过过的是 false）
 * @param validFrom            有效期起；还没有通过过的为 null
 * @param validTo              有效期至（含当天）；还没有通过过的为 null
 * @param reasonCode           最近一次暂停、撤销的原因
 * @param statusNote           最近一次驳回的理由，暂停、恢复、撤销的依据
 * @param affiliates           通过时登记的集团关联企业名称
 * @param currentApplicationId 最近一份申请
 * @param remindedDays         这一个有效期里已经提醒过的最小一档天数；没有提醒过为 null
 * @param revokeProposal       有人提出、还在等另一人确认的撤销；没有为 null
 */
public record MillQualification(long qualificationId, long enterpriseId, String enterpriseName,
        QualificationStatus status, long statusVersion, boolean hasSteel, boolean hasNonSteel, LocalDate validFrom,
        LocalDate validTo, SuspendReason reasonCode, String statusNote, List<String> affiliates,
        long currentApplicationId, Integer remindedDays, RevokeProposal revokeProposal,
        LocalDateTime statusChangedAt, LocalDateTime createdAt) {

    public MillQualification {
        affiliates = affiliates == null ? List.of() : List.copyOf(affiliates);
    }

    /** 在这一天资格是不是有效：状态是已通过，而且没有过有效期。 */
    public boolean validOn(LocalDate day) {
        return status == QualificationStatus.APPROVED && validTo != null && !day.isAfter(validTo);
    }

    /**
     * 一人提出、等另一人确认的撤销（原型：撤销须另一人复核后生效）。
     *
     * @param proposedBy 提出的人的用户标识
     * @param reason     选的原因
     * @param basis      写的依据
     */
    public record RevokeProposal(long proposedBy, String proposedByName, LocalDateTime proposedAt,
            SuspendReason reason, String basis) {
    }
}
