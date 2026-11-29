package com.sdp.app.biz.params;

import jakarta.validation.constraints.NotBlank;

/** 生效前撤销的请求（契约的 ParamCancelRequest）。原因必填。 */
public record ParamCancelRequest(@NotBlank String reason) {
}
