package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.params.ParamViews.ObjectView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;

/** 一个对象此刻生效的内容（契约的 ParamObject）。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamObjectDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String paramType,
        @Schema(requiredMode = RequiredMode.REQUIRED) String objectKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String objectName,
        @Schema(requiredMode = RequiredMode.REQUIRED) int versionNo,
        String value,
        String valueLabel,
        OffsetDateTime effectiveFrom,
        ParamInFlightDto inFlight) {

    static ParamObjectDto of(ObjectView view) {
        return new ParamObjectDto(view.paramType(), view.objectKey(), view.objectName(), view.versionNo(),
                view.value(), view.valueLabel(), ParamTimes.toApi(view.effectiveFrom()),
                ParamInFlightDto.of(view.inFlight()));
    }
}
