package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.params.ParamViews.PairView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * 一条变更所属的“一起改”的变更单（契约的 ParamPairInfo）：一张变更单是连在一起的两条或三条变更，一个申请编号，
 * 复核、驳回、撤回、申请撤销、复核撤销、生效都是整张单一起。单项变更没有这一项。
 *
 * <p>partners 是同一张单子里别的各条（主的一条在前，其余按 k_价、最小回补批量的顺序）；partner 是其中第一条，
 * 留着给只认两条的老调用方用。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamPairInfoDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String pairId,
        @Schema(requiredMode = RequiredMode.REQUIRED) String pairNo,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean lead,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamPairPartnerDto partner,
        List<ParamPairPartnerDto> partners) {

    static ParamPairInfoDto of(PairView view) {
        if (view == null) {
            return null;
        }
        return new ParamPairInfoDto(Long.toString(view.pairId()), view.pairNo(), view.lead(),
                ParamPairPartnerDto.of(view.partner()),
                view.partners().stream().map(ParamPairPartnerDto::of).toList());
    }
}
