package com.sdp.app.biz.params;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/** CHOICE 类型的一个选项（契约的 ParamOption）。 */
public record ParamOptionDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String value,
        @Schema(requiredMode = RequiredMode.REQUIRED) String label) {
}
