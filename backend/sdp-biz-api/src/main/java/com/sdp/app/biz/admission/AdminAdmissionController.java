package com.sdp.app.biz.admission;

import com.sdp.app.biz.admission.AdminAdmissionViews.AdmissionDetailView;
import com.sdp.app.biz.admission.AdminAdmissionViews.AdmissionListPageView;
import com.sdp.app.biz.admission.AdminAdmissionViews.AdmissionOnboardingView;
import com.sdp.app.biz.admission.AdminAdmissionViews.AdmissionReopenRequest;
import com.sdp.app.biz.admission.AdminAdmissionViews.AdmissionReviewRequest;
import com.sdp.app.biz.admission.AdminAdmissionViews.AdmissionScopeNoticeRequest;
import com.sdp.app.biz.admission.AdminAdmissionViews.AdmissionScopeNoticeView;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequireAnyPermission;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.admission.AdmissionReviewService;
import com.sdp.enterprise.admission.AdmissionStatus;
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
 * 平台运营后台的下游准入审核（PG-O05 的“准入审核”“意向登记”页签，PG-O02 的“待审核”里准入一类）和
 * 企业详情里的入驻进度、协议签署记录（契约 contracts/openapi/sdp-biz-api.yaml）。
 *
 * <p>进得来的条件是“企业管理、名录管理”或“非钢材下游管理”两项里有一项的权限（PRD 01 第 3.4 节）：
 * 看要查看权限，下结论、放回待审核、通知要操作权限。上游、下游的人一律 1102。
 * 同样的检查在 {@link AdmissionReviewService} 里还有一遍，规则、状态机、留痕、通知都在那里。
 * 谁在操作取自登录态，请求里只有申请（或企业）的标识和审核的内容。
 */
@RestController
public class AdminAdmissionController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;

    private final AdmissionReviewService reviews;

    public AdminAdmissionController(AdmissionReviewService reviews) {
        this.reviews = reviews;
    }

    @RequireAnyPermission({
            @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.READ)})
    @GetMapping("/api/biz/admin/admissions")
    @Operation(operationId = "listAdminAdmissions", summary = "平台运营后台 · 下游准入申请列表")
    public ApiResponse<AdmissionListPageView> listAdmissions(
            @RequestParam(required = false) AdmissionStatus status,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(AdmissionReviewService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(AdmissionListPageView.of(reviews.page(status, cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequireAnyPermission({
            @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.READ)})
    @GetMapping("/api/biz/admin/admissions/{applicationId}")
    @Operation(operationId = "getAdminAdmission", summary = "平台运营后台 · 下游准入申请详情")
    public ApiResponse<AdmissionDetailView> getAdmission(@PathVariable String applicationId) {
        return ApiResponse.ok(AdmissionDetailView.of(reviews.detail(idOf(applicationId, "applicationId"))));
    }

    @RequireAnyPermission({
            @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE),
            @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.OPERATE)})
    @PostMapping("/api/biz/admin/admissions/{applicationId}/review")
    @Operation(operationId = "reviewAdminAdmission", summary = "平台运营后台 · 审核下游准入申请")
    public ApiResponse<AdmissionDetailView> reviewAdmission(@PathVariable String applicationId,
            @Valid @RequestBody AdmissionReviewRequest request) {
        return ApiResponse.ok(AdmissionDetailView.of(reviews.review(idOf(applicationId, "applicationId"),
                request.conclusion(), request.supplementItems(), request.note())));
    }

    @RequireAnyPermission({
            @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE),
            @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.OPERATE)})
    @PostMapping("/api/biz/admin/admissions/{applicationId}/reopen")
    @Operation(operationId = "reopenAdminAdmission", summary = "平台运营后台 · 把暂缓的准入申请放回待审核")
    public ApiResponse<AdmissionDetailView> reopenAdmission(@PathVariable String applicationId,
            @Valid @RequestBody AdmissionReopenRequest request) {
        return ApiResponse.ok(AdmissionDetailView.of(reviews.reopen(idOf(applicationId, "applicationId"),
                request.reason())));
    }

    @RequireAnyPermission({
            @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE),
            @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.OPERATE)})
    @PostMapping("/api/biz/admin/admissions/{applicationId}/scope-notice")
    @Operation(operationId = "notifyAdminAdmissionScopeOpened", summary = "平台运营后台 · 通知一家登记意向的企业可以接入")
    public ApiResponse<AdmissionScopeNoticeView> notifyScopeOpened(@PathVariable String applicationId) {
        return ApiResponse.ok(new AdmissionScopeNoticeView(
                reviews.noticeScopeOpened(idOf(applicationId, "applicationId"))));
    }

    @RequireAnyPermission({
            @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE),
            @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.OPERATE)})
    @PostMapping("/api/biz/admin/admission-scope-notices")
    @Operation(operationId = "notifyAdminAdmissionScopeOpenedByCategories",
            summary = "平台运营后台 · 受理范围扩大后批量通知")
    public ApiResponse<AdmissionScopeNoticeView> notifyScopeOpenedByCategories(
            @Valid @RequestBody AdmissionScopeNoticeRequest request) {
        return ApiResponse.ok(new AdmissionScopeNoticeView(
                reviews.noticeScopeOpenedByCategories(request.categoryCodes())));
    }

    @RequireAnyPermission({
            @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ),
            @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.READ)})
    @GetMapping("/api/biz/admin/enterprises/{enterpriseId}/onboarding")
    @Operation(operationId = "getAdminEnterpriseOnboarding",
            summary = "平台运营后台 · 一家下游企业的入驻进度和协议签署记录")
    public ApiResponse<AdmissionOnboardingView> getEnterpriseOnboarding(@PathVariable String enterpriseId) {
        return ApiResponse.ok(AdmissionOnboardingView.of(reviews.onboardingOf(idOf(enterpriseId, "enterpriseId"))));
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
