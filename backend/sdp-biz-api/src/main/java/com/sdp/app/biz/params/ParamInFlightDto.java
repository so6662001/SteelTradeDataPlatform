package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamViews.ChangeView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;

/** 一个对象在途的变更（契约的 ParamInFlight）。变更标识是字符串：雪花标识超出了浏览器里数字的精度。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamInFlightDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
        @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamChangeStatus status,
        @Schema(requiredMode = RequiredMode.REQUIRED) String afterValue,
        @Schema(requiredMode = RequiredMode.REQUIRED) String afterLabel,
        OffsetDateTime effectiveAt,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean submittedByMe,
        ParamPairInfoDto pair) {

    static ParamInFlightDto of(ChangeView view) {
        if (view == null) {
            return null;
        }
        ParamChange change = view.change();
        return new ParamInFlightDto(Long.toString(change.changeId()), change.changeNo(), change.status(),
                change.afterValue(), change.afterLabel(), ParamTimes.toApi(change.effectiveAt()),
                view.submittedByMe(), ParamPairInfoDto.of(view.pair()));
    }
}
