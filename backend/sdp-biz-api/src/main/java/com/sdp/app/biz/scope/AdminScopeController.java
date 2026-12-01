package com.sdp.app.biz.scope;

import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeAdminDetailView;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeAdminPageView;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeAdminReduceRequest;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeBuyerPageView;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeFrequentView;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeImpactPreviewView;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeLowPoolView;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeOutOfScopeView;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeOverviewView;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeRecordPageView;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeReducePreviewRequest;
import com.sdp.app.biz.scope.AdminScopeViews.ScopeChangeReviewRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.enterprise.scope.ScopeChangeQueries;
import com.sdp.enterprise.scope.ScopeChangeService;
import com.sdp.enterprise.scope.ScopeChangeStatus;
import com.sdp.enterprise.scope.ScopeChangeType;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeView;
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
 * 平台运营后台的可见范围管理（PG-O04，OP-26、US-O05、US-O06）：指标卡、各购买主体的可见范围、范围变更单的列表和详情、
 * 运营发起减少、复核、发起人撤回、操作记录、三项范围异常的监控（契约 contracts/openapi/sdp-biz-api.yaml）。
 *
 * <p>权限照 PRD 01 第 3.4 节的“可见范围管理”：运营和超级管理员可操作，安全审计员只读。同样的检查在模块的服务里还有一遍；
 * 复核人不能是发起人、只有发起人能撤回，也是模块里管。规则、状态机（SM-02）、留痕、通知都在模块里，这里只做参数的转换。
 *
 * <p>可见范围不能在这里直接改：只有变更单走到“已执行”才会变。增加资格大类只能由厂家自己申请，这里没有发起增加的接口。
 */
@RestController
public class AdminScopeController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_BUYER_PAGE_SIZE = ScopeChangeQueries.MAX_PAGE_SIZE;
    private static final int MAX_CURSOR_LENGTH = 1024;
    private static final int MAX_KEYWORD_LENGTH = 100;

    private final ScopeChangeService changes;
    private final ScopeChangeQueries queries;

    public AdminScopeController(ScopeChangeService changes, ScopeChangeQueries queries) {
        this.changes = changes;
        this.queries = queries;
    }

    /** 动过变更单以后返回的内容：重新读一遍详情，带上刚写的操作记录。 */
    private ScopeChangeAdminDetailView detailOf(ChangeView changed) {
        return ScopeChangeAdminDetailView.of(changes.detail(changed.change().changeId()));
    }

    // ---------------------------------------------------------------- 可见范围

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/scope/overview")
    @Operation(operationId = "getAdminScopeOverview", summary = "平台运营后台 · 可见范围管理的指标卡")
    public ApiResponse<ScopeChangeOverviewView> overview() {
        return ApiResponse.ok(ScopeChangeOverviewView.of(queries.overview()));
    }

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/scope/buyers")
    @Operation(operationId = "listAdminScopeBuyers", summary = "平台运营后台 · 各购买主体的可见范围")
    public ApiResponse<ScopeChangeBuyerPageView> listBuyers(
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(MAX_BUYER_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ScopeChangeBuyerPageView.of(queries.buyerScopes(cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    // ---------------------------------------------------------------- 范围变更单

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/scope/changes")
    @Operation(operationId = "listAdminScopeChanges", summary = "平台运营后台 · 范围变更单的列表")
    public ApiResponse<ScopeChangeAdminPageView> listChanges(
            @RequestParam(required = false) @Size(max = MAX_KEYWORD_LENGTH) String keyword,
            @RequestParam(required = false) ScopeChangeType type,
            @RequestParam(required = false) ScopeChangeStatus status,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ScopeChangeAdminPageView.of(changes.page(type, status, keyword, cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/scope/changes/{changeId}")
    @Operation(operationId = "getAdminScopeChange", summary = "平台运营后台 · 一张范围变更单")
    public ApiResponse<ScopeChangeAdminDetailView> getChange(@PathVariable String changeId) {
        return ApiResponse.ok(ScopeChangeAdminDetailView.of(
                changes.detail(AdminScopeViews.idOf(changeId, "changeId"))));
    }

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/scope/enterprises/{enterpriseId}/reduce-preview")
    @Operation(operationId = "previewAdminScopeReduce", summary = "平台运营后台 · 发起减少以前看受影响的内容")
    public ApiResponse<ScopeChangeImpactPreviewView> previewReduce(@PathVariable String enterpriseId,
            @Valid @RequestBody ScopeChangeReducePreviewRequest request) {
        return ApiResponse.ok(ScopeChangeImpactPreviewView.of(changes.previewReduceFor(
                AdminScopeViews.idOf(enterpriseId, "enterpriseId"), request.categoryCodes())));
    }

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/scope/enterprises/{enterpriseId}/reduce")
    @Operation(operationId = "submitAdminScopeReduce", summary = "平台运营后台 · 发起减少资格大类的范围变更")
    public ApiResponse<ScopeChangeAdminDetailView> submitReduce(@PathVariable String enterpriseId,
            @Valid @RequestBody ScopeChangeAdminReduceRequest request) {
        return ApiResponse.ok(detailOf(changes.initiateReduce(AdminScopeViews.idOf(enterpriseId, "enterpriseId"),
                request.categoryCodes(), request.reason(), request.effectiveDate(), request.impactConfirmed())));
    }

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/scope/changes/{changeId}/review")
    @Operation(operationId = "reviewAdminScopeChange", summary = "平台运营后台 · 复核范围变更")
    public ApiResponse<ScopeChangeAdminDetailView> review(@PathVariable String changeId,
            @Valid @RequestBody ScopeChangeReviewRequest request) {
        return ApiResponse.ok(detailOf(changes.review(AdminScopeViews.idOf(changeId, "changeId"), request.approve(),
                request.effectiveDate(), request.note())));
    }

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/scope/changes/{changeId}/withdraw")
    @Operation(operationId = "withdrawAdminScopeChange", summary = "平台运营后台 · 发起人撤回范围变更")
    public ApiResponse<ScopeChangeAdminDetailView> withdraw(@PathVariable String changeId) {
        return ApiResponse.ok(detailOf(changes.withdrawByOperator(AdminScopeViews.idOf(changeId, "changeId"))));
    }

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/scope/records")
    @Operation(operationId = "listAdminScopeChangeRecords", summary = "平台运营后台 · 范围变更的操作记录")
    public ApiResponse<ScopeChangeRecordPageView> listRecords(
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ScopeChangeRecordPageView.of(changes.records(cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    // ---------------------------------------------------------------- 范围异常的监控

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/scope/monitor/out-of-scope-requests")
    @Operation(operationId = "listAdminScopeOutOfScopeRequests", summary = "平台运营后台 · 监控：对范围外品类的请求")
    public ApiResponse<ScopeChangeOutOfScopeView> outOfScopeRequests() {
        return ApiResponse.ok(ScopeChangeOutOfScopeView.of(queries.outOfScopeRequests()));
    }

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/scope/monitor/frequent-changes")
    @Operation(operationId = "listAdminScopeFrequentChanges", summary = "平台运营后台 · 监控：短期内反复增减资格大类的厂家")
    public ApiResponse<ScopeChangeFrequentView> frequentChanges() {
        return ApiResponse.ok(ScopeChangeFrequentView.of(queries.frequentChanges()));
    }

    @RequirePermission(feature = Feature.OP_VISIBLE_SCOPE, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/scope/monitor/low-pools")
    @Operation(operationId = "listAdminScopeLowPools", summary = "平台运营后台 · 监控：品类有效池不足的厂家")
    public ApiResponse<ScopeChangeLowPoolView> lowPools() {
        return ApiResponse.ok(ScopeChangeLowPoolView.of(queries.lowPools()));
    }
}
