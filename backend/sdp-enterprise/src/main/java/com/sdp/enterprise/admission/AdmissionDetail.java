package com.sdp.enterprise.admission;

import com.sdp.ports.certification.CertificationStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 运营看一份申请时要的全部内容：申请本身、现在的认证和协议情况、现在能下哪些结论。
 *
 * @param certificationStatus 企业认证现在的状态；认证服务没有接入或查不到这家企业时是 null
 * @param certifiedAt         认证通过的时间；没有通过是 null
 * @param agreementConfirmed  是不是已经确认了现行的《数据授权协议》
 * @param approveBlockers     现在不能通过的原因；空的就是可以通过
 * @param allowedConclusions  现在能下的结论；不在待审核时是空的
 * @param signings            这家企业的协议签署记录，新签的在前
 */
public record AdmissionDetail(AdmissionView view, CertificationStatus certificationStatus, LocalDateTime certifiedAt,
        boolean agreementConfirmed, Set<ApproveBlocker> approveBlockers, List<AdmissionConclusion> allowedConclusions,
        List<SigningView> signings) {

    public AdmissionApplication application() {
        return view.application();
    }
}
