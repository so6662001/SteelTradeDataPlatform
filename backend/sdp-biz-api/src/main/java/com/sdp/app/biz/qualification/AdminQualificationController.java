package com.sdp.app.biz.qualification;

import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationApplicationDetailView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationApplicationPageView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationDetailView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationFirstReviewRequest;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationMaterialItemListView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationMaterialItemRequest;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationMaterialItemView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationMaterialLinkView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationOverviewView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationPageView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationRecordPageView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationResumeRequest;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationRevokeDecisionRequest;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationSecondReviewRequest;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationStatsView;
import com.sdp.app.biz.qualification.AdminQualificationViews.QualificationSuspendRequest;
import com.sdp.app.biz.qualification.QualificationBrandLinker.LinkState;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.ApplicationBrand;
import com.sdp.enterprise.qualification.ApplicationStatus;
import com.sdp.enterprise.qualification.ApplicationType;
import com.sdp.enterprise.qualification.QualificationChecklistService;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationDetail;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListScope;
import com.sdp.enterprise.qualification.QualificationReviewService;
import com.sdp.enterprise.qualification.QualificationStatistics;
import com.sdp.enterprise.qualification.QualificationView;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 平台运营后台的厂家资格审核（PG-O03）：申请列表和详情、初审、复核、资格列表、发起到期复核、暂停、恢复、撤销（两步）、
 * 审核记录、指标卡、按品类的统计、材料清单配置（契约 contracts/openapi/sdp-biz-api.yaml）。
 *
 * <p>权限照 PRD 01 第 3.4 节的“厂家资格审核”：只有运营和超级管理员，看要“可查看”，改要“可操作”。
 * 同样的检查在模块的服务里还有一遍；初审和复核、提出撤销和确认撤销必须是两个人，也是模块里管。
 * 规则、状态机、留痕、通知都在模块里，这里只做参数的转换。
 */
@RestController
public class AdminQualificationController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_CURSOR_LENGTH = 1024;
    private static final int MAX_KEYWORD_LENGTH = 100;

    private final QualificationReviewService reviews;
    private final QualificationChecklistService checklist;
    private final QualificationStatistics statistics;

    private final ObjectProvider<QualificationBrandLinker> brandLinker;

    public AdminQualificationController(QualificationReviewService reviews, QualificationChecklistService checklist,
            QualificationStatistics statistics, ObjectProvider<QualificationBrandLinker> brandLinker) {
        this.reviews = reviews;
        this.checklist = checklist;
        this.statistics = statistics;
        this.brandLinker = brandLinker;
    }

    /** 申请详情：登记着的品牌带上在品牌字典那边的情况。 */
    private QualificationApplicationDetailView view(ApplicationDetail detail) {
        return QualificationApplicationDetailView.of(detail, today(),
                links(detail.view().application().enterpriseId(), detail.view().brands()));
    }

    /** 资格详情：登记着的品牌带上在品牌字典那边的情况。 */
    private QualificationDetailView view(QualificationView detail) {
        return QualificationDetailView.of(detail, links(detail.qualification().enterpriseId(), detail.brands()));
    }

    private Map<String, LinkState> links(long enterpriseId, List<ApplicationBrand> brands) {
        QualificationBrandLinker linker = brandLinker.getIfAvailable();
        return linker == null ? Map.of() : linker.statesOf(enterpriseId, brands);
    }

    // ---------------------------------------------------------------- 申请

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/qualification-applications")
    @Operation(operationId = "listAdminQualificationApplications", summary = "平台运营后台 · 厂家资格申请列表")
    public ApiResponse<QualificationApplicationPageView> listApplications(
            @RequestParam(required = false) ApplicationStatus status,
            @RequestParam(required = false) ApplicationType type,
            @RequestParam(required = false) Boolean steel,
            @RequestParam(required = false) @Size(max = MAX_KEYWORD_LENGTH) String keyword,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(QualificationApplicationPageView.of(reviews.page(status, type, steel, keyword, cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/qualification-applications/{applicationId}")
    @Operation(operationId = "getAdminQualificationApplication", summary = "平台运营后台 · 厂家资格申请详情")
    public ApiResponse<QualificationApplicationDetailView> getApplication(@PathVariable String applicationId) {
        return ApiResponse.ok(view(
                reviews.detail(idOf(applicationId, "applicationId"))));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/qualification-applications/{applicationId}/materials/{materialId}/link")
    @Operation(operationId = "getAdminQualificationMaterialLink", summary = "平台运营后台 · 看一份证明材料")
    public ApiResponse<QualificationMaterialLinkView> getMaterialLink(@PathVariable String applicationId,
            @PathVariable String materialId) {
        return ApiResponse.ok(QualificationMaterialLinkView.of(reviews.materialLink(
                idOf(applicationId, "applicationId"), idOf(materialId, "materialId"))));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/qualification-applications/{applicationId}/first-review")
    @Operation(operationId = "firstReviewAdminQualificationApplication", summary = "平台运营后台 · 初审厂家资格申请")
    public ApiResponse<QualificationApplicationDetailView> firstReview(@PathVariable String applicationId,
            @Valid @RequestBody QualificationFirstReviewRequest request) {
        return ApiResponse.ok(view(
                reviews.firstReview(idOf(applicationId, "applicationId"), request.toCommand())));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/qualification-applications/{applicationId}/second-review")
    @Operation(operationId = "secondReviewAdminQualificationApplication", summary = "平台运营后台 · 复核厂家资格申请")
    public ApiResponse<QualificationApplicationDetailView> secondReview(@PathVariable String applicationId,
            @Valid @RequestBody QualificationSecondReviewRequest request) {
        return ApiResponse.ok(view(reviews.secondReview(
                idOf(applicationId, "applicationId"), request.result(), request.basis())));
    }

    // ---------------------------------------------------------------- 资格

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/qualifications")
    @Operation(operationId = "listAdminQualifications", summary = "平台运营后台 · 到期复核与资格状态")
    public ApiResponse<QualificationPageView> listQualifications(
            @RequestParam QualificationListScope scope,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(QualificationPageView.of(reviews.pageQualifications(scope, cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/qualifications/{qualificationId}")
    @Operation(operationId = "getAdminQualification", summary = "平台运营后台 · 一份厂家资格")
    public ApiResponse<QualificationDetailView> getQualification(@PathVariable String qualificationId) {
        return ApiResponse.ok(view(
                reviews.qualification(idOf(qualificationId, "qualificationId"))));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/qualifications/{qualificationId}/renewal")
    @Operation(operationId = "startAdminQualificationRenewal", summary = "平台运营后台 · 发起到期复核")
    public ApiResponse<QualificationApplicationDetailView> startRenewal(@PathVariable String qualificationId) {
        return ApiResponse.ok(view(
                reviews.startRenewal(idOf(qualificationId, "qualificationId"))));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/qualifications/{qualificationId}/suspend")
    @Operation(operationId = "suspendAdminQualification", summary = "平台运营后台 · 暂停厂家资格")
    public ApiResponse<QualificationDetailView> suspend(@PathVariable String qualificationId,
            @Valid @RequestBody QualificationSuspendRequest request) {
        return ApiResponse.ok(view(reviews.suspend(idOf(qualificationId, "qualificationId"),
                request.reason(), request.basis())));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/qualifications/{qualificationId}/resume")
    @Operation(operationId = "resumeAdminQualification", summary = "平台运营后台 · 恢复厂家资格")
    public ApiResponse<QualificationDetailView> resume(@PathVariable String qualificationId,
            @Valid @RequestBody QualificationResumeRequest request) {
        return ApiResponse.ok(view(reviews.resume(idOf(qualificationId, "qualificationId"),
                request.basis())));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/qualifications/{qualificationId}/revoke-proposal")
    @Operation(operationId = "proposeAdminQualificationRevoke", summary = "平台运营后台 · 提出撤销厂家资格")
    public ApiResponse<QualificationDetailView> proposeRevoke(@PathVariable String qualificationId,
            @Valid @RequestBody QualificationSuspendRequest request) {
        return ApiResponse.ok(view(reviews.proposeRevoke(
                idOf(qualificationId, "qualificationId"), request.reason(), request.basis())));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/qualifications/{qualificationId}/revoke-decision")
    @Operation(operationId = "decideAdminQualificationRevoke", summary = "平台运营后台 · 确认或者不同意撤销厂家资格")
    public ApiResponse<QualificationDetailView> decideRevoke(@PathVariable String qualificationId,
            @Valid @RequestBody QualificationRevokeDecisionRequest request) {
        return ApiResponse.ok(view(reviews.decideRevoke(
                idOf(qualificationId, "qualificationId"), request.confirm(), request.basis())));
    }

    // ---------------------------------------------------------------- 记录、统计

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/qualification-records")
    @Operation(operationId = "listAdminQualificationRecords", summary = "平台运营后台 · 厂家资格的审核记录")
    public ApiResponse<QualificationRecordPageView> listRecords(
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(QualificationRecordPageView.of(reviews.records(cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/qualification-overview")
    @Operation(operationId = "getAdminQualificationOverview", summary = "平台运营后台 · 厂家资格审核的指标卡")
    public ApiResponse<QualificationOverviewView> getOverview() {
        return ApiResponse.ok(QualificationOverviewView.of(statistics.overview()));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/qualification-stats")
    @Operation(operationId = "getAdminQualificationStats", summary = "平台运营后台 · 按资格品类的统计")
    public ApiResponse<QualificationStatsView> getStats() {
        return ApiResponse.ok(QualificationStatsView.of(statistics.byCategory()));
    }

    // ---------------------------------------------------------------- 材料清单

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/qualification-material-items")
    @Operation(operationId = "listAdminQualificationMaterialItems", summary = "平台运营后台 · 资格材料清单")
    public ApiResponse<QualificationMaterialItemListView> listMaterialItems() {
        return ApiResponse.ok(QualificationMaterialItemListView.of(checklist.list()));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/qualification-material-items")
    @Operation(operationId = "createAdminQualificationMaterialItem", summary = "平台运营后台 · 新增一项资格材料")
    public ApiResponse<QualificationMaterialItemView> createMaterialItem(
            @Valid @RequestBody QualificationMaterialItemRequest request) {
        return ApiResponse.ok(QualificationMaterialItemView.of(checklist.add(request.toDraft())));
    }

    @RequirePermission(feature = Feature.OP_QUALIFICATION_REVIEW, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/qualification-material-items/{itemId}")
    @Operation(operationId = "updateAdminQualificationMaterialItem", summary = "平台运营后台 · 修改一项资格材料")
    public ApiResponse<QualificationMaterialItemView> updateMaterialItem(@PathVariable String itemId,
            @Valid @RequestBody QualificationMaterialItemRequest request) {
        if (request.rowVersion() == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING,
                    CommonErrorCode.REQUIRED_FIELD_MISSING.message() + "：rowVersion");
        }
        return ApiResponse.ok(QualificationMaterialItemView.of(checklist.update(idOf(itemId, "itemId"),
                request.toDraft(), request.rowVersion())));
    }

    private static long idOf(String text, String name) {
        return AdminQualificationViews.idOf(text, name);
    }

    private static LocalDate today() {
        return LocalDate.now(EnterpriseTime.ZONE);
    }
}
