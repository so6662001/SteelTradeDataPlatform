package com.sdp.app.gateway.web;

import com.sdp.access.gateway.UploadSettingGatewayReader;
import com.sdp.access.gateway.UploadSettingGatewayReader.PendingSwitch;
import com.sdp.access.gateway.UploadSettingGatewayReader.PriceDefaults;
import com.sdp.access.gateway.UploadSettingGatewayReader.PriceScope;
import com.sdp.access.gateway.UploadSettingGatewayReader.PriceUpload;
import com.sdp.access.gateway.UploadSettingGatewayReader.Setting;
import com.sdp.app.gateway.open.OpenApi;
import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.app.gateway.open.OpenErrorCode;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.error.BizException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 上传设置查询（T-M2-03，US-D09 第 7 条，需求文档 12.2）：这个应用对应的来源系统现在的上传粒度、粒度的生效业务日期、
 * 已提交还没有生效的切换、价格上传的开关与范围。字段照原型“接口文档”页。
 *
 * <p>薄的一层：企业、环境、来源系统都取自验签通过的应用，请求里带什么都不看；内容由 sdp-access 的只读入口给。
 * 没有做的：原型里标“v1.2 计划”的 reporting；规格写法声明（需求文档 N-93 待确认，OQ-223）；
 * 价格上传在 T-M2-05 做出来以前一律是“没有开启”。
 */
@RestController
@Tag(name = "上传设置查询")
public class UploadSettingController {

    private final UploadSettingGatewayReader settings;

    public UploadSettingController(UploadSettingGatewayReader settings) {
        this.settings = settings;
    }

    @Schema(name = "OpenUploadSettingPendingSwitch", description = "已提交、尚未生效的粒度切换")
    public record OpenUploadSettingPendingSwitch(
            @Schema(description = "目标粒度", requiredMode = RequiredMode.REQUIRED,
                    allowableValues = {"LINE", "DAILY_SUMMARY"}) String toGrain,
            @Schema(description = "生效业务日期", requiredMode = RequiredMode.REQUIRED) LocalDate effectiveDate) {

        static OpenUploadSettingPendingSwitch of(PendingSwitch pending) {
            return pending == null ? null
                    : new OpenUploadSettingPendingSwitch(pending.toGrain(), pending.effectiveDate());
        }
    }

    @Schema(name = "OpenUploadSettingPriceScope", description = "价格上传范围")
    public record OpenUploadSettingPriceScope(
            @Schema(description = "大类", requiredMode = RequiredMode.REQUIRED) List<String> categories,
            @Schema(description = "品名", requiredMode = RequiredMode.REQUIRED) List<String> products,
            @Schema(description = "品牌（生产厂家）", requiredMode = RequiredMode.REQUIRED) List<String> mills,
            @Schema(description = "仓库", requiredMode = RequiredMode.REQUIRED) List<String> warehouses) {

        static OpenUploadSettingPriceScope of(PriceScope scope) {
            return scope == null ? null : new OpenUploadSettingPriceScope(scope.categories(), scope.products(),
                    scope.mills(), scope.warehouses());
        }
    }

    @Schema(name = "OpenUploadSettingPriceDefaults", description = "价格口径默认值")
    public record OpenUploadSettingPriceDefaults(
            @Schema(description = "是否含税", requiredMode = RequiredMode.REQUIRED) boolean taxIncluded,
            @Schema(description = "价格条件", requiredMode = RequiredMode.REQUIRED) String priceTerm,
            @Schema(description = "计重方式", requiredMode = RequiredMode.REQUIRED) String weightMode) {

        static OpenUploadSettingPriceDefaults of(PriceDefaults defaults) {
            return defaults == null ? null : new OpenUploadSettingPriceDefaults(defaults.taxIncluded(),
                    defaults.priceTerm(), defaults.weightMode());
        }
    }

    @Schema(name = "OpenUploadSettingPrice", description = "价格上传")
    public record OpenUploadSettingPrice(
            @Schema(description = "企业是否已开启价格上传", requiredMode = RequiredMode.REQUIRED) boolean enabled,
            @Schema(description = "价格上传范围；没有开启时为 null", requiredMode = RequiredMode.REQUIRED,
                    types = {"object", "null"}) OpenUploadSettingPriceScope scope,
            @Schema(description = "价格口径默认值；没有开启时为 null", requiredMode = RequiredMode.REQUIRED,
                    types = {"object", "null"}) OpenUploadSettingPriceDefaults defaults) {

        static OpenUploadSettingPrice of(PriceUpload price) {
            return new OpenUploadSettingPrice(price.enabled(), OpenUploadSettingPriceScope.of(price.scope()),
                    OpenUploadSettingPriceDefaults.of(price.defaults()));
        }
    }

    @Schema(name = "OpenUploadSetting", description = "一个来源系统现在的上传设置")
    public record OpenUploadSetting(
            @Schema(description = "应用对应的来源系统", requiredMode = RequiredMode.REQUIRED) String sourceSystem,
            @Schema(description = "今天的业务日期用的上传粒度：LINE 行级模式，DAILY_SUMMARY 日汇总模式",
                    requiredMode = RequiredMode.REQUIRED, allowableValues = {"LINE", "DAILY_SUMMARY"}) String grain,
            @Schema(description = "当前粒度的生效业务日期", requiredMode = RequiredMode.REQUIRED)
            LocalDate grainEffectiveFrom,
            @Schema(description = "已提交、尚未生效的粒度切换；没有则为 null", requiredMode = RequiredMode.REQUIRED,
                    types = {"object", "null"}) OpenUploadSettingPendingSwitch pendingSwitch,
            @Schema(description = "价格上传", requiredMode = RequiredMode.REQUIRED) OpenUploadSettingPrice priceUpload) {

        static OpenUploadSetting of(Setting setting) {
            return new OpenUploadSetting(setting.sourceSystem(), setting.grain(), setting.grainEffectiveFrom(),
                    OpenUploadSettingPendingSwitch.of(setting.pendingSwitch()),
                    OpenUploadSettingPrice.of(setting.priceUpload()));
        }
    }

    @GetMapping("/openapi/v1/settings")
    @OpenApi
    @Operation(operationId = "openGetUploadSettings", summary = "上传设置查询",
            description = "返回这个应用对应的来源系统现在的上传粒度、粒度的生效业务日期、已提交还没有生效的粒度切换、"
                    + "价格上传的开关与范围。企业、环境、来源系统取自验签通过的应用，没有查询参数。")
    public ApiResponse<OpenUploadSetting> settings(OpenCaller caller) {
        // 验签通过以后应用被删掉才会找不到：照“应用不存在”答，不把模块里的错误码漏给对方
        Setting setting = settings.find(caller.enterpriseId(), caller.env(), caller.sourceSystem())
                .orElseThrow(() -> new BizException(OpenErrorCode.INVALID_APP));
        return ApiResponse.ok(OpenUploadSetting.of(setting));
    }
}
