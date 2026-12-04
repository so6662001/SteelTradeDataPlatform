package com.sdp.app.biz.params;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/** 已向下游公示的披露门槛的当前值（契约的 DisclosureNotice）。 */
public record DisclosureNoticeDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) List<DisclosureNoticeItemDto> items) {
}
