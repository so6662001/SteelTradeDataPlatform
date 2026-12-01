package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.params.ParamViews.PairView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/**
 * 一条变更所属的“两项一起改”的变更单（契约的 ParamPairInfo）：一张变更单是连在一起的两条变更，
 * 复核、驳回、撤回、撤销、生效都是两条一起。单项变更没有这一项。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamPairInfoDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String pairId,
        @Schema(requiredMode = RequiredMode.REQUIRED) String pairNo,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean lead,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamPairPartnerDto partner) {

    static ParamPairInfoDto of(PairView view) {
        if (view == null) {
            return null;
        }
        return new ParamPairInfoDto(Long.toString(view.pairId()), view.pairNo(), view.lead(),
                ParamPairPartnerDto.of(view.partner()));
    }
}
