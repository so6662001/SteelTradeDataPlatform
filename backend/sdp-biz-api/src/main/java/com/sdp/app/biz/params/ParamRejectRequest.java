package com.sdp.app.biz.params;

import jakarta.validation.constraints.NotBlank;

/** 复核驳回的请求（契约的 ParamRejectRequest）。意见必填。 */
public record ParamRejectRequest(@NotBlank String comment) {
}
