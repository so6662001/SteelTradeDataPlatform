package com.sdp.enterprise.admission;

/**
 * 申请列表里的一行。
 *
 * @param agreementConfirmed 这家企业是不是已经确认了现行的《数据授权协议》
 */
public record AdmissionListItem(AdmissionView view, boolean agreementConfirmed) {

    public AdmissionApplication application() {
        return view.application();
    }
}
