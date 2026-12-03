package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/** “一起改”的变更单里别的一条变更（契约的 ParamPairPartner）。申请编号和整张单的一样。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamPairPartnerDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
        @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
        @Schema(requiredMode = RequiredMode.REQUIRED) String objectKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String objectName,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamChangeStatus status,
        String beforeLabel,
        @Schema(requiredMode = RequiredMode.REQUIRED) String afterLabel,
        Integer versionNo) {

    static ParamPairPartnerDto of(ParamChange partner) {
        return new ParamPairPartnerDto(Long.toString(partner.changeId()), partner.changeNo(), partner.objectKey(),
                partner.objectName(), partner.status(), partner.beforeLabel(), partner.afterLabel(),
                partner.versionNo());
    }
}
