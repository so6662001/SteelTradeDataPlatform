package com.sdp.app.biz.params;

/** 复核通过一条生效前撤销申请的请求（契约的 ParamCancelApproveRequest）。意见可以不填。 */
public record ParamCancelApproveRequest(String comment) {
}
