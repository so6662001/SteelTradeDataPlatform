package com.sdp.app.biz.params;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequireAnyPermission;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ParamGroup;
import com.sdp.params.ParamChangeService;
import com.sdp.params.ParamChangeService.Scope;
import com.sdp.params.ParamChangeStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 参数中心与双人复核的页面接口（契约 contracts/openapi/sdp-biz-api.yaml 里 tags 是 params 的操作）。
 *
 * <p>权限怎么声明〔开发设计〕：这组接口是各种“可复核的变更”共用的，一条变更归哪项功能管要看它的对象
 * （平台参数各组归不同的功能，后面的任务登记的规则型变更又各归各的功能），在方法上写不出一个固定的权限点。
 * 所以除了只管平台参数的 {@link #listParams} 以外，这里只声明“要登录”，真正的权限在
 * {@link ParamChangeService} 里按对象强制：必须是平台运营后台的人；看要有这个对象所属功能的查看权限，
 * 提交要有操作权限（矩阵里对动作有限定的要有对应的动作），复核要有复核的权限并且不是提交人。
 * 控制器不做任何权限判断，也不从请求里取“我是谁”。
 */
@RestController
@Tag(name = "params")
public class ParamController {

    private static final int DEFAULT_PAGE_SIZE = 20;

    private final ParamChangeService service;

    public ParamController(ParamChangeService service) {
        this.service = service;
    }

    @RequireLogin
    @GetMapping("/api/biz/param-change-types")
    @Operation(operationId = "listParamChangeTypes", summary = "可复核的变更类型")
    public ApiResponse<List<ParamChangeTypeDto>> listParamChangeTypes() {
        return ApiResponse.ok(service.types().stream().map(ParamChangeTypeDto::of).toList());
    }

    /**
     * 平台参数归这八项功能管（{@code PlatformParams} 里登记的每个参数所属的功能），有其中一项的查看权限才进得来；
     * 进来以后服务层只返回他看得到的那些参数。登记的参数归了新的功能时这里要跟着加，有测试对着登记核对。
     */
    @RequireAnyPermission({
            @RequirePermission(feature = Feature.OP_PRIVACY_PARAMS, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_COMPLIANCE_PARAMS, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_DATA_QUALITY, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_BILLING, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_AUDIT_LOG, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.READ)})
    @GetMapping("/api/biz/params")
    @Operation(operationId = "listParams", summary = "平台参数和此刻生效的取值")
    public ApiResponse<ParamListDto> listParams(@RequestParam(required = false) ParamGroup group) {
        return ApiResponse.ok(ParamListDto.of(service.params(group)));
    }

    @RequireLogin
    @GetMapping("/api/biz/param-objects/current")
    @Operation(operationId = "getParamObject", summary = "一个对象此刻生效的内容")
    public ApiResponse<ParamObjectDto> getParamObject(@RequestParam String paramType,
            @RequestParam String objectKey) {
        return ApiResponse.ok(ParamObjectDto.of(service.object(paramType, objectKey)));
    }

    @RequireLogin
    @GetMapping("/api/biz/param-objects/versions")
    @Operation(operationId = "listParamVersions", summary = "一个对象的历史版本")
    public ApiResponse<List<ParamVersionDto>> listParamVersions(@RequestParam String paramType,
            @RequestParam String objectKey) {
        return ApiResponse.ok(service.versions(paramType, objectKey).stream().map(ParamVersionDto::of).toList());
    }

    @RequireLogin
    @GetMapping("/api/biz/param-changes")
    @Operation(operationId = "listParamChanges", summary = "变更记录")
    public ApiResponse<ParamChangePageDto> listParamChanges(@RequestParam(required = false) Scope scope,
            @RequestParam(required = false) String paramType, @RequestParam(required = false) String objectKey,
            @RequestParam(required = false) ParamChangeStatus status,
            @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer pageSize) {
        return ApiResponse.ok(ParamChangePageDto.of(service.list(scope, blankToNull(paramType),
                blankToNull(objectKey), status, blankToNull(cursor), pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequireLogin
    @PostMapping("/api/biz/param-changes")
    @Operation(operationId = "submitParamChange", summary = "提交变更")
    public ApiResponse<ParamChangeDetailDto> submitParamChange(@Valid @RequestBody ParamSubmitRequest request) {
        return ApiResponse.ok(ParamChangeDetailDto.of(service.submit(request.toCommand())));
    }

    /**
     * 一起改：一张变更单调大格子阈值 k，同时调大 k_价、最小回补批量里的一项或两项。返回主的那一条变更（k），
     * 它的 pair 里是别的各条。之后的复核、驳回、撤回、申请撤销、复核撤销用单项变更的那几个操作，
     * 对变更单里哪一条的标识做都是整张单一起。
     */
    @RequireLogin
    @PostMapping("/api/biz/param-change-pairs")
    @Operation(operationId = "submitParamPairChange", summary = "提交一起改的变更单")
    public ApiResponse<ParamChangeDetailDto> submitParamPairChange(
            @Valid @RequestBody ParamPairSubmitRequest request) {
        return ApiResponse.ok(ParamChangeDetailDto.of(service.submitPair(request.toCommand())));
    }

    @RequireLogin
    @GetMapping("/api/biz/param-changes/{changeId}")
    @Operation(operationId = "getParamChange", summary = "一条变更的详情")
    public ApiResponse<ParamChangeDetailDto> getParamChange(@PathVariable String changeId) {
        return ApiResponse.ok(ParamChangeDetailDto.of(service.get(id(changeId))));
    }

    @RequireLogin
    @PostMapping("/api/biz/param-changes/{changeId}/approve")
    @Operation(operationId = "approveParamChange", summary = "复核通过")
    public ApiResponse<ParamChangeDetailDto> approveParamChange(@PathVariable String changeId,
            @Valid @RequestBody ParamApproveRequest request) {
        return ApiResponse.ok(ParamChangeDetailDto.of(service.approve(id(changeId), request.comment())));
    }

    @RequireLogin
    @PostMapping("/api/biz/param-changes/{changeId}/reject")
    @Operation(operationId = "rejectParamChange", summary = "复核驳回")
    public ApiResponse<ParamChangeDetailDto> rejectParamChange(@PathVariable String changeId,
            @Valid @RequestBody ParamRejectRequest request) {
        return ApiResponse.ok(ParamChangeDetailDto.of(service.reject(id(changeId), request.comment())));
    }

    @RequireLogin
    @PostMapping("/api/biz/param-changes/{changeId}/withdraw")
    @Operation(operationId = "withdrawParamChange", summary = "提交人撤回")
    public ApiResponse<ParamChangeDetailDto> withdrawParamChange(@PathVariable String changeId) {
        return ApiResponse.ok(ParamChangeDetailDto.of(service.withdraw(id(changeId))));
    }

    /**
     * 申请生效前撤销。须复核的变更进入“撤销待复核”，等另一个人复核（下面两个操作）；不须复核的变更直接撤销。
     */
    @RequireLogin
    @PostMapping("/api/biz/param-changes/{changeId}/cancel")
    @Operation(operationId = "cancelParamChange", summary = "申请生效前撤销")
    public ApiResponse<ParamChangeDetailDto> cancelParamChange(@PathVariable String changeId,
            @Valid @RequestBody ParamCancelRequest request) {
        return ApiResponse.ok(ParamChangeDetailDto.of(service.cancel(id(changeId), request.reason())));
    }

    @RequireLogin
    @PostMapping("/api/biz/param-changes/{changeId}/cancel/approve")
    @Operation(operationId = "approveParamChangeCancel", summary = "复核通过撤销申请")
    public ApiResponse<ParamChangeDetailDto> approveParamChangeCancel(@PathVariable String changeId,
            @Valid @RequestBody ParamCancelApproveRequest request) {
        return ApiResponse.ok(ParamChangeDetailDto.of(service.approveCancel(id(changeId), request.comment())));
    }

    @RequireLogin
    @PostMapping("/api/biz/param-changes/{changeId}/cancel/reject")
    @Operation(operationId = "rejectParamChangeCancel", summary = "驳回撤销申请")
    public ApiResponse<ParamChangeDetailDto> rejectParamChangeCancel(@PathVariable String changeId,
            @Valid @RequestBody ParamCancelRejectRequest request) {
        return ApiResponse.ok(ParamChangeDetailDto.of(service.rejectCancel(id(changeId), request.comment())));
    }

    /** 变更标识在接口里是字符串。不是数字的标识不可能存在，按没有这条变更处理。 */
    private static long id(String changeId) {
        try {
            return Long.parseLong(changeId);
        } catch (NumberFormatException e) {
            throw new BizException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
