package com.sdp.app.downstream.access;

import com.sdp.access.AccessAppService;
import com.sdp.access.AccessCallLogQueries;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessQuotaLookup;
import com.sdp.app.downstream.access.DownstreamAccessViews.AccessAppCreateRequest;
import com.sdp.app.downstream.access.DownstreamAccessViews.AccessAppIssuedView;
import com.sdp.app.downstream.access.DownstreamAccessViews.AccessAppItem;
import com.sdp.app.downstream.access.DownstreamAccessViews.AccessAppListView;
import com.sdp.app.downstream.access.DownstreamAccessViews.AccessAppRotateRequest;
import com.sdp.app.downstream.access.DownstreamAccessViews.AccessCallLogPageView;
import com.sdp.app.downstream.access.DownstreamAccessViews.AccessWhitelistRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下游经销端“ERP 接口接入”页（PG-D02）的应用管理和接口调用日志（T-M2-01，契约 contracts/openapi/sdp-downstream-api.yaml
 * 里 Access 开头的操作）：按环境看应用、创建应用、轮换密钥、保存 IP 白名单、停用、重新启用、看调用日志。
 *
 * <p>七个接口都只看、只动登录的人自己所在的企业：请求里没有企业标识，企业和操作人都取自登录态；
 * 路径上的应用标识不是本企业的按“应用不存在”处理。权限照 PRD 01 第 3.4 节的“ERP 接口接入”：
 * 企业管理员、接口对接员能操作，数据管理员只能看，只读成员进不来。同样的检查在模块的服务里还有一遍，
 * 规则、状态机、留痕都在 sdp-access 里，这里只做转换。
 *
 * <p>密钥的完整内容只在创建和轮换的返回里出现一次，这个类和它用到的结构都不把它写进日志。
 */
@RestController
public class DownstreamAccessController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;
    private static final int MAX_SOURCE_SYSTEM_LENGTH = 32;

    private final ObjectProvider<AccessAppService> appService;
    private final AccessCallLogQueries callLogs;
    private final AccessQuotaLookup quotas;

    /**
     * 应用管理的服务到用的时候才取。它要有主密钥才装得出来；这个应用没有配主密钥本来就启动不了，
     * 报的应该是“没有配置主密钥的来源”那一句，而不是先在这里报一句“缺少某个组件”把真正的原因盖住。
     */
    public DownstreamAccessController(ObjectProvider<AccessAppService> appService, AccessCallLogQueries callLogs,
            AccessQuotaLookup quotas) {
        this.appService = appService;
        this.callLogs = callLogs;
        this.quotas = quotas;
    }

    private AccessAppService apps() {
        return appService.getObject();
    }

    @RequirePermission(feature = Feature.DN_API_ACCESS, level = AccessLevel.READ)
    @GetMapping("/api/downstream/access/apps")
    @Operation(operationId = "listDownstreamAccessApps", summary = "下游经销端 · 一个环境里的应用")
    public ApiResponse<AccessAppListView> listApps(@RequestParam AccessEnv env) {
        // 先由服务检查权限并取出应用，再问配额：没有权限的人走不到问配额那一步
        var views = apps().list(env);
        long enterpriseId = RequestContext.requireUser().enterpriseId();
        return ApiResponse.ok(AccessAppListView.of(env, views, quotas.quotaOf(enterpriseId),
                apps().defaultParallelDays()));
    }

    @RequirePermission(feature = Feature.DN_API_ACCESS, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/access/apps")
    @Operation(operationId = "createDownstreamAccessApp", summary = "下游经销端 · 创建应用并生成密钥")
    public ApiResponse<AccessAppIssuedView> createApp(@Valid @RequestBody AccessAppCreateRequest request) {
        return ApiResponse.ok(AccessAppIssuedView.of(apps().create(request.env(), request.name(),
                request.sourceSystem(), request.sourceSystemName(), request.validityYears())));
    }

    @RequirePermission(feature = Feature.DN_API_ACCESS, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/access/apps/{appId}/rotate")
    @Operation(operationId = "rotateDownstreamAccessSecret", summary = "下游经销端 · 轮换密钥")
    public ApiResponse<AccessAppIssuedView> rotateSecret(@PathVariable String appId,
            @Valid @RequestBody AccessAppRotateRequest request) {
        return ApiResponse.ok(AccessAppIssuedView.of(apps().rotate(idOf(appId), request.parallelDays())));
    }

    @RequirePermission(feature = Feature.DN_API_ACCESS, level = AccessLevel.OPERATE)
    @PutMapping("/api/downstream/access/apps/{appId}/whitelist")
    @Operation(operationId = "updateDownstreamAccessWhitelist", summary = "下游经销端 · 保存 IP 白名单")
    public ApiResponse<AccessAppItem> updateWhitelist(@PathVariable String appId,
            @Valid @RequestBody AccessWhitelistRequest request) {
        return ApiResponse.ok(AccessAppItem.of(apps().updateWhitelist(idOf(appId), request.enabled(),
                request.entries())));
    }

    @RequirePermission(feature = Feature.DN_API_ACCESS, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/access/apps/{appId}/disable")
    @Operation(operationId = "disableDownstreamAccessApp", summary = "下游经销端 · 停用应用")
    public ApiResponse<AccessAppItem> disableApp(@PathVariable String appId) {
        return ApiResponse.ok(AccessAppItem.of(apps().disable(idOf(appId))));
    }

    @RequirePermission(feature = Feature.DN_API_ACCESS, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/access/apps/{appId}/enable")
    @Operation(operationId = "enableDownstreamAccessApp", summary = "下游经销端 · 重新启用应用")
    public ApiResponse<AccessAppItem> enableApp(@PathVariable String appId) {
        return ApiResponse.ok(AccessAppItem.of(apps().enable(idOf(appId))));
    }

    @RequirePermission(feature = Feature.DN_API_ACCESS, level = AccessLevel.READ)
    @GetMapping("/api/downstream/access/call-logs")
    @Operation(operationId = "listDownstreamAccessCallLogs", summary = "下游经销端 · 接口调用日志")
    public ApiResponse<AccessCallLogPageView> listCallLogs(@RequestParam AccessEnv env,
            @RequestParam(required = false) @Size(max = MAX_SOURCE_SYSTEM_LENGTH) String sourceSystem,
            @RequestParam(required = false) Boolean success,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(AccessCallLogQueries.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(AccessCallLogPageView.of(callLogs.page(env, sourceSystem, success, cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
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
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：appId");
    }
}
