package com.sdp.app.biz.params;

import jakarta.validation.constraints.NotBlank;

/** 驳回一条生效前撤销申请的请求（契约的 ParamCancelRejectRequest）。意见必填。 */
public record ParamCancelRejectRequest(@NotBlank String comment) {
}
