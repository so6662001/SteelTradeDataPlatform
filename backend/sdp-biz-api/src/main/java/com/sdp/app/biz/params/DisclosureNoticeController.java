package com.sdp.app.biz.params;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.params.EffectiveParam;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PublishedDisclosureParams;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 已向下游公示的披露参数的当前值（需求 DN-52，V0.28 修订后的二十项，清单在 PublishedDisclosureParams），给运营后台里任何登录的人看。
 *
 * <p>业务方 2026-12-04 确认（修订 OQ-466）：已经向下游公示的当前值不算秘密，可以出现在别的页面的说明文字里；
 * 没有“防反推参数”权限的角色仍然进不了参数页、看不到待生效变更、变更历史和没有公示的参数。
 * 所以这里只给 {@link PublishedDisclosureParams} 清单里各项“此刻生效的值”，不给在途的变更、历史版本、
 * 取值范围和默认值这些参数页才有的内容；清单以外的参数（k_价等）不经这里出去。
 * 取值和下游公示页将来用的是同一份清单、同一个读取组件（{@link ParamReader}，带几秒的缓存）。
 */
@RestController
@Tag(name = "params")
public class DisclosureNoticeController {

    private final ParamReader reader;

    public DisclosureNoticeController(ParamReader reader) {
        this.reader = reader;
    }

    @RequireLogin
    @GetMapping("/api/biz/disclosure-notice")
    @Operation(operationId = "getDisclosureNotice", summary = "已向下游公示的披露门槛的当前值")
    public ApiResponse<DisclosureNoticeDto> getDisclosureNotice() {
        RequestContext.requireSide(PortalSide.PLATFORM);
        ParamSnapshot snapshot = reader.snapshot();
        return ApiResponse.ok(new DisclosureNoticeDto(PublishedDisclosureParams.all().stream()
                .map(definition -> {
                    EffectiveParam effective = snapshot.get(definition);
                    return new DisclosureNoticeItemDto(definition.code(), definition.name(), effective.value(),
                            definition.label(effective.value()), definition.unit(),
                            ParamTimes.toApi(effective.effectiveFrom()));
                })
                .toList()));
    }
}
