package com.sdp.app.downstream.uploadsetting;

import com.sdp.access.AccessEnv;
import com.sdp.access.setting.UploadGrainService;
import com.sdp.app.downstream.uploadsetting.DownstreamUploadSettingViews.GrainListView;
import com.sdp.app.downstream.uploadsetting.DownstreamUploadSettingViews.GrainSwitchItem;
import com.sdp.app.downstream.uploadsetting.DownstreamUploadSettingViews.GrainSwitchPageView;
import com.sdp.app.downstream.uploadsetting.DownstreamUploadSettingViews.GrainSwitchRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下游经销端“上传设置”页（PG-D05）的上传粒度（T-M2-03，契约 contracts/openapi/sdp-downstream-api.yaml 里
 * UploadSetting 开头的操作）：按环境看各来源系统的粒度、提交切换、撤销还没生效的切换、看切换记录。
 *
 * <p>四个接口都只看、只动登录的人自己所在的企业：请求里没有企业标识，企业和操作人都取自登录态；
 * 路径上的切换标识不是本企业的按“切换不存在”处理。权限照 PRD 01 第 3.4 节的“上传粒度切换”：
 * 企业管理员能操作，数据管理员、接口对接员只能看，只读成员进不来。同样的检查在模块的服务里还有一遍，
 * 规则、状态机（SM-10）、留痕都在 sdp-access 的 com.sdp.access.setting 里，这里只做转换。
 *
 * <p>价格上传的开关和范围不在这里（T-M2-05）。
 */
@RestController
public class DownstreamUploadSettingController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;
    private static final int MAX_SOURCE_SYSTEM_LENGTH = 32;

    private final UploadGrainService grains;

    public DownstreamUploadSettingController(UploadGrainService grains) {
        this.grains = grains;
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_GRAIN, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-settings/grain")
    @Operation(operationId = "listDownstreamUploadSettingGrains", summary = "下游经销端 · 一个环境里各来源系统的上传粒度")
    public ApiResponse<GrainListView> listGrains(@RequestParam AccessEnv env) {
        return ApiResponse.ok(GrainListView.of(grains.overview(env)));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_GRAIN, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-settings/grain/switches")
    @Operation(operationId = "listDownstreamUploadSettingGrainSwitches", summary = "下游经销端 · 粒度切换记录")
    public ApiResponse<GrainSwitchPageView> listSwitches(@RequestParam AccessEnv env,
            @RequestParam(required = false) @Size(max = MAX_SOURCE_SYSTEM_LENGTH) String sourceSystem,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(UploadGrainService.MAX_PAGE_SIZE) Integer pageSize) {
        // 先由服务检查权限并取出这一页，再问“今天是哪一天”
        var page = grains.page(env, sourceSystem, cursor, pageSize == null ? DEFAULT_PAGE_SIZE : pageSize);
        return ApiResponse.ok(GrainSwitchPageView.of(page, grains.today()));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_GRAIN, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-settings/grain/switches")
    @Operation(operationId = "submitDownstreamUploadSettingGrainSwitch", summary = "下游经销端 · 提交粒度切换")
    public ApiResponse<GrainSwitchItem> submitSwitch(@Valid @RequestBody GrainSwitchRequest request) {
        var submitted = grains.submit(request.env(), request.sourceSystem(), request.toGrain(),
                request.effectiveDate());
        return ApiResponse.ok(GrainSwitchItem.of(submitted, grains.today()));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_GRAIN, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-settings/grain/switches/{switchId}/cancel")
    @Operation(operationId = "cancelDownstreamUploadSettingGrainSwitch", summary = "下游经销端 · 撤销还没生效的粒度切换")
    public ApiResponse<GrainSwitchItem> cancelSwitch(@PathVariable String switchId) {
        var cancelled = grains.cancel(idOf(switchId));
        return ApiResponse.ok(GrainSwitchItem.of(cancelled, grains.today()));
    }

    /**
     * 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝，不去查库。
     */
    private static long idOf(String text) {
        if (text != null && text.length() <= 19 && text.chars().allMatch(c -> c >= '0' && c <= '9')) {
            try {
                long id = Long.parseLong(text);
                if (id > 0) {
                    return id;
                }
            } catch (NumberFormatException e) {
                // 19 位而超出范围的，落到下面按格式错误处理
            }
        }
        throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：switchId");
    }
}
