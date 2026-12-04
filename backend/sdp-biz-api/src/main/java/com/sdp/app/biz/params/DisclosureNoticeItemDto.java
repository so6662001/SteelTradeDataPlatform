package com.sdp.app.biz.params;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;

/** 公示的一项（契约的 DisclosureNoticeItem）：只有编码、名称和此刻生效的值，没有参数页才有的内容。 */
public record DisclosureNoticeItemDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String code,
        @Schema(requiredMode = RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String value,
        @Schema(requiredMode = RequiredMode.REQUIRED) String valueLabel,
        String unit,
        OffsetDateTime effectiveFrom) {
}
