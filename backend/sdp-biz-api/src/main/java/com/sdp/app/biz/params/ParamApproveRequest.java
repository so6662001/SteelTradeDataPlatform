package com.sdp.app.biz.params;

/** 复核通过的请求（契约的 ParamApproveRequest）。意见可以不填。 */
public record ParamApproveRequest(String comment) {
}
