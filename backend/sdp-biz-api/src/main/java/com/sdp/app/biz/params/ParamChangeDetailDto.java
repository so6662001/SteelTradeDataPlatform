package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.params.ParamViews.ChangeView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/** 一条变更的详情：在列表项的基础上带变更前后的内容原文（契约的 ParamChangeDetail）。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamChangeDetailDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamChangeDto change,
        String beforeValue,
        @Schema(requiredMode = RequiredMode.REQUIRED) String afterValue) {

    static ParamChangeDetailDto of(ChangeView view) {
        return new ParamChangeDetailDto(ParamChangeDto.of(view), view.change().beforeValue(),
                view.change().afterValue());
    }
}
