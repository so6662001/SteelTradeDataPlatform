package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamEffect;
import com.sdp.common.params.ParamGroup;
import com.sdp.common.params.ParamValueType;
import com.sdp.params.ParamViews.ParamItemView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 一个键值型参数：定义和此刻生效的取值（契约的 ParamItem）。取值一律是字符串。
 * 没有单位、没有取值范围、不是选项类的参数，对应的字段不返回。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamItemDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String code,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamGroup group,
        @Schema(requiredMode = RequiredMode.REQUIRED) String groupName,
        @Schema(requiredMode = RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamValueType valueType,
        @Schema(requiredMode = RequiredMode.REQUIRED) String value,
        @Schema(requiredMode = RequiredMode.REQUIRED) String valueLabel,
        @Schema(requiredMode = RequiredMode.REQUIRED) String defaultValue,
        String unit,
        String min,
        String max,
        List<ParamOptionDto> options,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean reviewRequired,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean announceBeforeEffective,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamEffect effect,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean tentative,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean usingDefault,
        @Schema(requiredMode = RequiredMode.REQUIRED) int versionNo,
        OffsetDateTime effectiveFrom,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean canSubmit,
        ParamInFlightDto inFlight) {

    static ParamItemDto of(ParamItemView view) {
        ParamDefinition definition = view.definition();
        List<ParamOptionDto> options = definition.options().isEmpty() ? null : definition.options().stream()
                .map(option -> new ParamOptionDto(option.value(), option.label())).toList();
        return new ParamItemDto(definition.code(), definition.group(), definition.group().label(), definition.name(),
                definition.type(), view.value(), view.valueLabel(), definition.defaultValue(), definition.unit(),
                definition.min(), definition.max(), options, definition.reviewRequired(), definition.announce(),
                definition.effect(), definition.tentative(), view.usingDefault(), view.versionNo(),
                ParamTimes.toApi(view.effectiveFrom()), view.canSubmit(), ParamInFlightDto.of(view.inFlight()));
    }
}
