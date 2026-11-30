package com.sdp.enterprise.admission;

import com.sdp.enterprise.EnterpriseSource;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 一份下游准入申请（表 downstream_admission 的一行）。申报的经营大类另取，见 {@link AdmissionView}。
 *
 * @param enterpriseName    最近一次提交时企业在货袋子认证的名称
 * @param statusVersion     状态版本号，每变一次加 1；带条件的更新用它
 * @param nonSteelOnly      最近一次提交时是不是只经营非钢材
 * @param certifiedAtSubmit 最近一次提交时企业认证是不是已通过
 * @param submitSeq         第几次提交
 * @param conclusion        最近一次审核的结论；没审核过是 null
 * @param supplementItems   最近一次退回补充时要补充的内容；没有是空的
 * @param scopeNoticedAt    登记意向以后最近一次通知“可以接入”的时间
 */
public record AdmissionApplication(long applicationId, long enterpriseId, String enterpriseName,
        AdmissionStatus status, long statusVersion, BusinessForm businessForm, boolean nonSteelOnly,
        String regionCode, String steelScaleTier, String nonSteelScaleTier, EnterpriseSource source,
        boolean certifiedAtSubmit, int submitSeq, long submittedBy, String submittedByName,
        LocalDateTime firstSubmittedAt, LocalDateTime submittedAt, AdmissionConclusion conclusion,
        List<SupplementItem> supplementItems, String reviewNote, Long reviewedBy, LocalDateTime reviewedAt,
        LocalDateTime scopeNoticedAt) {

    public AdmissionApplication {
        supplementItems = supplementItems == null ? List.of() : List.copyOf(supplementItems);
    }
}
