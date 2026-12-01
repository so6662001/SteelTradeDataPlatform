package com.sdp.app.upstream.scope;

import com.sdp.app.upstream.scope.UpstreamScopeChangeViews.ScopeChangeAddRequest;
import com.sdp.app.upstream.scope.UpstreamScopeChangeViews.ScopeChangeImpactPreviewView;
import com.sdp.app.upstream.scope.UpstreamScopeChangeViews.ScopeChangeItemView;
import com.sdp.app.upstream.scope.UpstreamScopeChangeViews.ScopeChangeMineView;
import com.sdp.app.upstream.scope.UpstreamScopeChangeViews.ScopeChangeReducePreviewRequest;
import com.sdp.app.upstream.scope.UpstreamScopeChangeViews.ScopeChangeReduceRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.enterprise.scope.ScopeChangeService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 上游厂家端的资格品类变更（PG-U10 的“增加/减少资格品类”，UP-117、US-U03）：本企业的变更单、减少之前看受影响的内容、
 * 提交减少、申请增加、撤回（契约 contracts/openapi/sdp-upstream-api.yaml）。
 *
 * <p>五个接口都只看、只动登录的人自己所在的企业：请求里没有企业标识，企业和操作人都取自登录态。
 * 权限照 PRD 01 第 3.2 节的“厂家资格认证”：上游五种角色都能看，只有企业管理员能提交、撤回。
 * 同样的检查在模块的服务里还有一遍，规则、状态机（SM-02）、留痕、通知都在那里。
 *
 * <p>这里的接口受资格前置的限制：没有有效厂家资格的企业进不来（3750），先去申请资格。
 */
@RestController
public class UpstreamScopeChangeController {

    private final ScopeChangeService changes;

    public UpstreamScopeChangeController(ScopeChangeService changes) {
        this.changes = changes;
    }

    @RequirePermission(feature = Feature.UP_QUALIFICATION, level = AccessLevel.READ)
    @GetMapping("/api/upstream/scope-changes")
    @Operation(operationId = "listUpstreamScopeChanges", summary = "上游厂家端 · 本企业的资格品类变更")
    public ApiResponse<ScopeChangeMineView> list() {
        return ApiResponse.ok(ScopeChangeMineView.of(changes.mine()));
    }

    @RequirePermission(feature = Feature.UP_QUALIFICATION, level = AccessLevel.OPERATE)
    @PostMapping("/api/upstream/scope-changes/reduce-preview")
    @Operation(operationId = "previewUpstreamScopeReduce", summary = "上游厂家端 · 减少资格大类之前看受影响的内容")
    public ApiResponse<ScopeChangeImpactPreviewView> previewReduce(
            @Valid @RequestBody ScopeChangeReducePreviewRequest request) {
        return ApiResponse.ok(ScopeChangeImpactPreviewView.of(changes.previewReduce(request.categoryCodes())));
    }

    @RequirePermission(feature = Feature.UP_QUALIFICATION, level = AccessLevel.OPERATE)
    @PostMapping("/api/upstream/scope-changes/reduce")
    @Operation(operationId = "submitUpstreamScopeReduce", summary = "上游厂家端 · 提交减少资格大类的变更")
    public ApiResponse<ScopeChangeItemView> submitReduce(@Valid @RequestBody ScopeChangeReduceRequest request) {
        return ApiResponse.ok(ScopeChangeItemView.of(changes.submitReduce(request.categoryCodes(), request.reason(),
                request.impactConfirmed())));
    }

    @RequirePermission(feature = Feature.UP_QUALIFICATION, level = AccessLevel.OPERATE)
    @PostMapping("/api/upstream/scope-changes/add")
    @Operation(operationId = "submitUpstreamScopeAdd", summary = "上游厂家端 · 申请增加资格大类")
    public ApiResponse<ScopeChangeItemView> submitAdd(@Valid @RequestBody ScopeChangeAddRequest request) {
        return ApiResponse.ok(ScopeChangeItemView.of(changes.submitAdd(request.toCategories(), request.toMaterials(),
                request.reason(), request.committed())));
    }

    @RequirePermission(feature = Feature.UP_QUALIFICATION, level = AccessLevel.OPERATE)
    @PostMapping("/api/upstream/scope-changes/{changeId}/withdraw")
    @Operation(operationId = "withdrawUpstreamScopeChange", summary = "上游厂家端 · 撤回变更")
    public ApiResponse<ScopeChangeItemView> withdraw(@PathVariable String changeId) {
        return ApiResponse.ok(ScopeChangeItemView.of(
                changes.withdrawByMill(UpstreamScopeChangeViews.idOf(changeId, "changeId"))));
    }
}
