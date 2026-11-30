package com.sdp.app.biz.enterprise;

import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsAffiliateRequest;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsAffiliation;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsAffiliationRejectRequest;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsAffiliationRemoveRequest;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsAffiliationRequest;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsPanel;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsQuota;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsQuotaRequest;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsStatus;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsStatusChangePage;
import com.sdp.app.biz.enterprise.EnterpriseOpsViews.OpsStatusRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.ops.AffiliationOpsService;
import com.sdp.enterprise.ops.AffiliationView;
import com.sdp.enterprise.ops.EnterpriseOpsQueries;
import com.sdp.enterprise.ops.IngestQuotaService;
import com.sdp.enterprise.ops.OperatorStatusService;
import com.sdp.enterprise.status.DownstreamStatus;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 平台运营后台“企业管理”页（PG-O02）里运营能操作的部分（T-M1-12）：状态管理（暂停板块服务、恢复为正常、办理退出）、
 * 限流配额调整、关联企业维护，和它们的查询（契约 contracts/openapi/sdp-biz-api.yaml 里 EnterpriseOps 开头的操作）。
 *
 * <p>都要“企业管理、名录管理”这个功能点的权限（PRD 01 第 3.4 节）：只有平台运营和超级管理员进得来，
 * 查询要查看权限，操作要操作权限；模块里的服务还会再检查一遍。谁在操作取自登录态，
 * 请求里只有被操作的企业、购买主体、关联关系的标识（都在路径上）和要填的内容。
 * 规则、留痕都在 sdp-enterprise 的 com.sdp.enterprise.ops 里，这里只做转换。
 */
@RestController
public class EnterpriseOpsController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;

    private final EnterpriseOpsQueries queries;
    private final OperatorStatusService statuses;
    private final IngestQuotaService quotas;
    private final AffiliationOpsService affiliations;

    public EnterpriseOpsController(EnterpriseOpsQueries queries, OperatorStatusService statuses,
            IngestQuotaService quotas, AffiliationOpsService affiliations) {
        this.queries = queries;
        this.statuses = statuses;
        this.quotas = quotas;
        this.affiliations = affiliations;
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/enterprises/{enterpriseId}/ops")
    @Operation(operationId = "getEnterpriseOpsPanel", summary = "平台运营后台 · 下游企业的状态管理、限流配额和关联企业")
    public ApiResponse<OpsPanel> getPanel(@PathVariable String enterpriseId) {
        return ApiResponse.ok(OpsPanel.of(queries.panel(idOf(enterpriseId, "enterpriseId")), viewer()));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/enterprises/{enterpriseId}/status-changes")
    @Operation(operationId = "listEnterpriseOpsStatusChanges", summary = "平台运营后台 · 下游企业的板块状态变更记录")
    public ApiResponse<OpsStatusChangePage> listStatusChanges(@PathVariable String enterpriseId,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(EnterpriseOpsQueries.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(OpsStatusChangePage.of(queries.statusChanges(idOf(enterpriseId, "enterpriseId"), cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/enterprises/{enterpriseId}/sector-status/pause")
    @Operation(operationId = "pauseEnterpriseOpsSector", summary = "平台运营后台 · 暂停板块服务")
    public ApiResponse<OpsStatus> pause(@PathVariable String enterpriseId,
            @Valid @RequestBody OpsStatusRequest request) {
        return ApiResponse.ok(statusOf(statuses.pause(idOf(enterpriseId, "enterpriseId"), request.reason())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/enterprises/{enterpriseId}/sector-status/resume")
    @Operation(operationId = "resumeEnterpriseOpsSector", summary = "平台运营后台 · 恢复为正常")
    public ApiResponse<OpsStatus> resume(@PathVariable String enterpriseId,
            @Valid @RequestBody OpsStatusRequest request) {
        return ApiResponse.ok(statusOf(statuses.resume(idOf(enterpriseId, "enterpriseId"), request.reason())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/enterprises/{enterpriseId}/sector-status/complete-exit")
    @Operation(operationId = "completeEnterpriseOpsExit", summary = "平台运营后台 · 办理退出")
    public ApiResponse<OpsStatus> completeExit(@PathVariable String enterpriseId,
            @Valid @RequestBody OpsStatusRequest request) {
        return ApiResponse.ok(statusOf(statuses.completeExit(idOf(enterpriseId, "enterpriseId"), request.reason())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PutMapping("/api/biz/admin/enterprises/{enterpriseId}/ingest-quota")
    @Operation(operationId = "adjustEnterpriseOpsQuota", summary = "平台运营后台 · 调整限流配额")
    public ApiResponse<OpsQuota> adjustQuota(@PathVariable String enterpriseId,
            @Valid @RequestBody OpsQuotaRequest request) {
        return ApiResponse.ok(OpsQuota.of(quotas.adjust(idOf(enterpriseId, "enterpriseId"), request.ratePerMinute(),
                request.batchMaxRows(), request.reason())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/enterprises/{enterpriseId}/affiliation")
    @Operation(operationId = "registerEnterpriseOpsAffiliation", summary = "平台运营后台 · 给一家下游企业登记关联关系")
    public ApiResponse<OpsAffiliation> registerAffiliation(@PathVariable String enterpriseId,
            @Valid @RequestBody OpsAffiliationRequest request) {
        return ApiResponse.ok(affiliationOf(affiliations.registerForEnterprise(idOf(enterpriseId, "enterpriseId"),
                request.groupEnterpriseName(), request.basis(), request.note())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/buyers/{buyerId}/affiliates")
    @Operation(operationId = "registerEnterpriseOpsAffiliate", summary = "平台运营后台 · 给一个购买主体新增关联企业")
    public ApiResponse<OpsAffiliation> registerAffiliate(@PathVariable String buyerId,
            @Valid @RequestBody OpsAffiliateRequest request) {
        return ApiResponse.ok(affiliationOf(affiliations.registerUnderBuyer(idOf(buyerId, "buyerId"),
                request.enterpriseName(), request.creditCode(), request.relation(), request.basis(),
                request.note())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/affiliations/{memberId}/confirm")
    @Operation(operationId = "confirmEnterpriseOpsAffiliation", summary = "平台运营后台 · 复核通过关联企业登记")
    public ApiResponse<OpsAffiliation> confirmAffiliation(@PathVariable String memberId) {
        return ApiResponse.ok(affiliationOf(affiliations.confirm(idOf(memberId, "memberId"))));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/affiliations/{memberId}/reject")
    @Operation(operationId = "rejectEnterpriseOpsAffiliation", summary = "平台运营后台 · 复核不通过关联企业登记")
    public ApiResponse<OpsAffiliation> rejectAffiliation(@PathVariable String memberId,
            @Valid @RequestBody OpsAffiliationRejectRequest request) {
        return ApiResponse.ok(affiliationOf(affiliations.reject(idOf(memberId, "memberId"), request.reason())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/affiliations/{memberId}/remove")
    @Operation(operationId = "removeEnterpriseOpsAffiliation", summary = "平台运营后台 · 解除关联关系")
    public ApiResponse<OpsAffiliation> removeAffiliation(@PathVariable String memberId,
            @Valid @RequestBody OpsAffiliationRemoveRequest request) {
        return ApiResponse.ok(affiliationOf(affiliations.remove(idOf(memberId, "memberId"), request.reason())));
    }

    private OpsStatus statusOf(DownstreamStatus status) {
        return OpsStatus.of(status, statuses.availableActions(status), statuses.operatorPauseEnabled());
    }

    private static OpsAffiliation affiliationOf(AffiliationView view) {
        return OpsAffiliation.of(view, viewer());
    }

    private static long viewer() {
        return RequestContext.requireUser().userId();
    }

    /**
     * 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝，不去查库。
     */
    private static long idOf(String text, String name) {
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
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：" + name);
    }
}
