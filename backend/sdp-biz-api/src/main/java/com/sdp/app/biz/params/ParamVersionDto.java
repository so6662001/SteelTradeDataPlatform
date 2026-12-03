package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamViews.VersionView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;

/** 一个对象生效过的一个版本（契约的 ParamVersion）。来自“一起改”的变更单的版本带 pair，看得出和哪一条一起生效的。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamVersionDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) int versionNo,
        @Schema(requiredMode = RequiredMode.REQUIRED) String value,
        @Schema(requiredMode = RequiredMode.REQUIRED) String valueLabel,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamChangeStatus status,
        @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime effectiveFrom,
        OffsetDateTime supersededAt,
        @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
        @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
        ParamPairInfoDto pair,
        ParamChangeImpactDto impact) {

    static ParamVersionDto of(VersionView view) {
        ParamChange change = view.change();
        return new ParamVersionDto(change.versionNo(), change.afterValue(), view.valueLabel(), change.status(),
                ParamTimes.toApi(change.activatedAt()), ParamTimes.toApi(change.supersededAt()),
                Long.toString(change.changeId()), change.changeNo(), ParamPairInfoDto.of(view.pair()),
                ParamChangeImpactDto.of(change.impact()));
    }
}
