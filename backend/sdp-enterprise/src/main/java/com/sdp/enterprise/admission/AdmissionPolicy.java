package com.sdp.enterprise.admission;

import java.util.Set;

/**
 * 准入的口径里会随业务方的决定变化的部分。
 *
 * @param admittedForms 已经纳入下游接入范围的企业类型。本版只有贸易、经销企业（AUTH-14）；
 *                      业务方确定纳入加工企业、终端用户以后在配置里加上，再把暂缓的申请放回待审核
 */
public record AdmissionPolicy(Set<BusinessForm> admittedForms) {

    public static final AdmissionPolicy DEFAULT = new AdmissionPolicy(Set.of(BusinessForm.TRADER));

    public AdmissionPolicy {
        admittedForms = Set.copyOf(admittedForms);
        if (!admittedForms.contains(BusinessForm.TRADER)) {
            throw new IllegalArgumentException("贸易、经销企业一定在接入范围内");
        }
    }

    public boolean admits(BusinessForm form) {
        return admittedForms.contains(form);
    }
}
