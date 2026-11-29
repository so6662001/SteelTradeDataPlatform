package com.sdp.enterprise;

import com.sdp.enterprise.status.DownstreamStatus;

/**
 * 一家下游企业：板块档案加板块状态。
 */
public record DownstreamEnterprise(EnterpriseProfile profile, DownstreamStatus status) {

    public long enterpriseId() {
        return profile.enterpriseId();
    }
}
