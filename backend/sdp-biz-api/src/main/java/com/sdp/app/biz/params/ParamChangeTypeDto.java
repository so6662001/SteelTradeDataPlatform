package com.sdp.app.biz.params;

import com.sdp.params.ParamViews.TypeView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/** 一种可复核的变更类型（契约的 ParamChangeType）。 */
public record ParamChangeTypeDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String paramType,
        @Schema(requiredMode = RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamKind kind,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean canSubmit,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean canReview) {

    static ParamChangeTypeDto of(TypeView view) {
        return new ParamChangeTypeDto(view.code(), view.label(), view.keyValue() ? ParamKind.KEY_VALUE : ParamKind.RULE,
                view.canSubmit(), view.canReview());
    }
}
