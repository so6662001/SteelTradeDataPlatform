package com.sdp.app.downstream.uploadsetting;

import com.sdp.access.AccessEnv;
import com.sdp.access.setting.SpecWritingService;
import com.sdp.app.downstream.uploadsetting.DownstreamSpecWritingViews.SpecWritingChangePageView;
import com.sdp.app.downstream.uploadsetting.DownstreamSpecWritingViews.SpecWritingChangeRequest;
import com.sdp.app.downstream.uploadsetting.DownstreamSpecWritingViews.SpecWritingListView;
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
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下游经销端“上传设置”页（PG-D05）的“规格写法声明”区块（T-M2-03 第二步；DN-131、PV-131，PRD V1.3 的 US-D36；
 * 契约里 UploadSettingSpecWriting 开头的结构）：看焊管、镀锌管现在的声明、改声明、看变更记录。
 *
 * <p>三个接口都只看、只动登录的人自己所在的企业：请求里没有企业标识，企业和操作人都取自登录态。
 * 规则和留痕都在 sdp-access 的 com.sdp.access.setting.SpecWritingService 里，这里只做转换。
 *
 * <p>权限（业务方 2026-12-01 确认，需求文档 V0.15 的 DN-131 第（3）点）：企业管理员和数据管理员都能改，接口对接员只能看；
 * 只读成员暂按看不到（OQ-261）。用权限矩阵里“规格写法声明”这一行（Feature.DN_SPEC_WRITING），这里不写死角色；
 * 和上传粒度不是一行（上传粒度数据管理员只能看）。同样的检查在模块的服务里还有一遍。
 * 页面不在这一步（T-M2-23）；声明不出现在给 ERP 的开放接口里（N-93 待确认）。
 */
@RestController
public class DownstreamSpecWritingController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;

    private final SpecWritingService declarations;

    public DownstreamSpecWritingController(SpecWritingService declarations) {
        this.declarations = declarations;
    }

    @RequirePermission(feature = Feature.DN_SPEC_WRITING, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-settings/spec-writing")
    @Operation(operationId = "listDownstreamUploadSettingSpecWritings",
            summary = "下游经销端 · 焊管、镀锌管现在的规格写法声明")
    public ApiResponse<SpecWritingListView> list(@RequestParam AccessEnv env) {
        return ApiResponse.ok(SpecWritingListView.of(declarations.overview(env)));
    }

    @RequirePermission(feature = Feature.DN_SPEC_WRITING, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-settings/spec-writing/changes")
    @Operation(operationId = "listDownstreamUploadSettingSpecWritingChanges",
            summary = "下游经销端 · 规格写法声明的变更记录")
    public ApiResponse<SpecWritingChangePageView> listChanges(@RequestParam(required = false) AccessEnv env,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(SpecWritingService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(SpecWritingChangePageView.of(
                declarations.page(env, cursor, pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.DN_SPEC_WRITING, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-settings/spec-writing/changes")
    @Operation(operationId = "changeDownstreamUploadSettingSpecWriting", summary = "下游经销端 · 修改规格写法声明")
    public ApiResponse<SpecWritingListView> change(@Valid @RequestBody SpecWritingChangeRequest request) {
        List<Long> productIds = new ArrayList<>();
        for (String productId : request.productIds()) {
            productIds.add(idOf(productId));
        }
        return ApiResponse.ok(SpecWritingListView.of(
                declarations.change(request.env(), productIds, request.writing())));
    }

    /**
     * 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝，不去查库。
     */
    private static long idOf(String text) {
        if (text != null && !text.isEmpty() && text.length() <= 19
                && text.chars().allMatch(c -> c >= '0' && c <= '9')) {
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
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：productIds");
    }
}
