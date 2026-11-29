package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.paging.KeysetPage;
import com.sdp.params.ParamViews.ChangeView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/** 变更记录的一页（契约的 ParamChangePage）。没有下一页时不返回游标。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamChangePageDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) List<ParamChangeDto> items,
        String nextCursor) {

    static ParamChangePageDto of(KeysetPage<ChangeView> page) {
        return new ParamChangePageDto(page.items().stream().map(ParamChangeDto::of).toList(), page.nextCursor());
    }
}
