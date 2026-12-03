package com.sdp.app.biz.params;

import com.sdp.params.ParamChangeImpact;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 一条变更的影响说明（契约的 ParamChangeImpact）：它生效时会跟着改的别的对象。提交时算出来存在变更单上，
 * 这里照存下的原样给。现在只有“品名以下查询的整周期”全平台默认值的变更有：已单独设、比新默认值更细的大类。
 */
public record ParamChangeImpactDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) List<ParamChangeImpactItemDto> items) {

    private static final Logger log = LoggerFactory.getLogger(ParamChangeImpactDto.class);

    /** 一个受影响的对象（契约的 ParamChangeImpactItem）。 */
    public record ParamChangeImpactItemDto(
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String from,
            @Schema(requiredMode = RequiredMode.REQUIRED) String fromLabel,
            @Schema(requiredMode = RequiredMode.REQUIRED) String to,
            @Schema(requiredMode = RequiredMode.REQUIRED) String toLabel) {
    }

    /**
     * @param stored 变更单上存的写法；没有影响说明的变更为 null
     * @return 没有影响说明时为 null（接口上不带这个字段）
     */
    public static ParamChangeImpactDto of(String stored) {
        ParamChangeImpact impact;
        try {
            impact = ParamChangeImpact.parse(stored);
        } catch (IllegalArgumentException e) {
            // 存的时候是程序写的，读不懂只会是库里被人改过；不让整个列表因为它出错
            log.error("变更单上存的影响说明读不懂，这一条不带影响说明", e);
            return null;
        }
        if (impact == null) {
            return null;
        }
        return new ParamChangeImpactDto(impact.items().stream().map(item -> new ParamChangeImpactItemDto(
                item.objectKey(), item.objectName(), item.from(), item.fromLabel(), item.to(), item.toLabel()))
                .toList());
    }
}
