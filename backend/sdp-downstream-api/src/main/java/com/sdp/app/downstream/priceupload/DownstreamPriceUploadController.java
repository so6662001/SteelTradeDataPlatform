package com.sdp.app.downstream.priceupload;

import com.sdp.access.price.PriceUploadService;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.ChangePageView;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.CloseRequest;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.CloseView;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.DefaultsBody;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.OpenRequest;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.PurgePageView;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.PurgeSubmitRequest;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.PurgeView;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.ScopeBody;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.SettingView;
import com.sdp.app.downstream.priceupload.DownstreamPriceUploadViews.UsageRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下游经销端“上传设置”页（PG-D05）的“价格上传”区块（T-M2-05；SM-11，US-D14、US-D15，DN-70 至 DN-78；
 * 契约里 PriceUpload、PricePurge 开头的结构）：看现在的设置、开启、关闭、改披露用途、改范围、改口径默认值、
 * 提交清除已上传的价格、看变更记录和清除请求。
 *
 * <p>九个接口都只看、只动登录的人自己所在的企业：请求里没有企业标识，企业和操作人都取自登录态。
 * 状态机、规则、留痕、通知都在 sdp-access 的 com.sdp.access.price.PriceUploadService 里，这里只做转换。
 *
 * <p>权限用权限矩阵里“价格上传开关、范围、清除”这一行（Feature.DN_PRICE_UPLOAD）：只有企业管理员能看、能改，
 * 这里不写死角色。同样的检查在模块的服务里还有一遍。页面不在这一步（T-M2-23）。
 */
@RestController
public class DownstreamPriceUploadController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;

    private final PriceUploadService prices;

    public DownstreamPriceUploadController(PriceUploadService prices) {
        this.prices = prices;
    }

    @RequirePermission(feature = Feature.DN_PRICE_UPLOAD, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-settings/price")
    @Operation(operationId = "getDownstreamPriceUpload", summary = "下游经销端 · 价格上传现在的设置")
    public ApiResponse<SettingView> get() {
        return ApiResponse.ok(SettingView.of(prices.view()));
    }

    @RequirePermission(feature = Feature.DN_PRICE_UPLOAD, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-settings/price/open")
    @Operation(operationId = "openDownstreamPriceUpload", summary = "下游经销端 · 开启价格上传")
    public ApiResponse<SettingView> open(@Valid @RequestBody OpenRequest request) {
        return ApiResponse.ok(SettingView.of(prices.open(request.termsConfirmed(), request.usage().status(),
                request.scope() == null ? null : request.scope().toScope(),
                request.defaults() == null ? null : request.defaults().toDefaults())));
    }

    @RequirePermission(feature = Feature.DN_PRICE_UPLOAD, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-settings/price/close")
    @Operation(operationId = "closeDownstreamPriceUpload", summary = "下游经销端 · 关闭价格上传")
    public ApiResponse<CloseView> close(@Valid @RequestBody CloseRequest request) {
        return ApiResponse.ok(CloseView.of(prices.close(Boolean.TRUE.equals(request.purgeUploaded()))));
    }

    @RequirePermission(feature = Feature.DN_PRICE_UPLOAD, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-settings/price/usage")
    @Operation(operationId = "changeDownstreamPriceUploadUsage", summary = "下游经销端 · 修改价格的披露用途")
    public ApiResponse<SettingView> changeUsage(@Valid @RequestBody UsageRequest request) {
        return ApiResponse.ok(SettingView.of(prices.changeUsage(request.usage().status())));
    }

    @RequirePermission(feature = Feature.DN_PRICE_UPLOAD, level = AccessLevel.OPERATE)
    @PutMapping("/api/downstream/upload-settings/price/scope")
    @Operation(operationId = "changeDownstreamPriceUploadScope", summary = "下游经销端 · 修改价格上传范围")
    public ApiResponse<SettingView> changeScope(@Valid @RequestBody ScopeBody request) {
        return ApiResponse.ok(SettingView.of(prices.changeScope(request.toScope())));
    }

    @RequirePermission(feature = Feature.DN_PRICE_UPLOAD, level = AccessLevel.OPERATE)
    @PutMapping("/api/downstream/upload-settings/price/defaults")
    @Operation(operationId = "changeDownstreamPriceUploadDefaults", summary = "下游经销端 · 修改价格口径默认值")
    public ApiResponse<SettingView> changeDefaults(@Valid @RequestBody DefaultsBody request) {
        return ApiResponse.ok(SettingView.of(prices.changeDefaults(request.toDefaults())));
    }

    @RequirePermission(feature = Feature.DN_PRICE_UPLOAD, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-settings/price/changes")
    @Operation(operationId = "listDownstreamPriceUploadChanges", summary = "下游经销端 · 价格上传的变更记录")
    public ApiResponse<ChangePageView> listChanges(
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(PriceUploadService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ChangePageView.of(
                prices.changes(cursor, pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.DN_PRICE_UPLOAD, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-settings/price/purges")
    @Operation(operationId = "listDownstreamPricePurges", summary = "下游经销端 · 清除已上传价格的请求")
    public ApiResponse<PurgePageView> listPurges(
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(PriceUploadService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(PurgePageView.of(
                prices.purgeRequests(cursor, pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.DN_PRICE_UPLOAD, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-settings/price/purges")
    @Operation(operationId = "submitDownstreamPricePurge", summary = "下游经销端 · 提交清除已上传的价格")
    public ApiResponse<PurgeView> submitPurge(@Valid @RequestBody PurgeSubmitRequest request) {
        return ApiResponse.ok(PurgeView.of(prices.submitPurge(request.range(), request.beforeDate()).request()));
    }
}
