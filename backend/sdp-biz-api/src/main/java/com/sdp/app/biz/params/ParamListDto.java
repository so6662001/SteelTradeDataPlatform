package com.sdp.app.biz.params;

import com.sdp.params.ParamViews.ParamListView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/** 平台参数的列表（契约的 ParamList）。 */
public record ParamListDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) int revision,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<ParamItemDto> items) {

    static ParamListDto of(ParamListView view) {
        return new ParamListDto(view.revision(), view.items().stream().map(ParamItemDto::of).toList());
    }
}
