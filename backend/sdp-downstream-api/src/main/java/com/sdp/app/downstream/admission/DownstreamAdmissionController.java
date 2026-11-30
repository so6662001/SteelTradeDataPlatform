package com.sdp.app.downstream.admission;

import com.sdp.app.downstream.admission.DownstreamAdmissionViews.AdmissionAgreementConfirmRequest;
import com.sdp.app.downstream.admission.DownstreamAdmissionViews.AdmissionAgreementView;
import com.sdp.app.downstream.admission.DownstreamAdmissionViews.AdmissionCategoryOptionListView;
import com.sdp.app.downstream.admission.DownstreamAdmissionViews.AdmissionMineView;
import com.sdp.app.downstream.admission.DownstreamAdmissionViews.AdmissionOnboardingView;
import com.sdp.app.downstream.admission.DownstreamAdmissionViews.AdmissionSubmitRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.enterprise.admission.AdmissionApplicationService;
import com.sdp.enterprise.admission.AgreementService;
import com.sdp.enterprise.admission.AgreementType;
import com.sdp.enterprise.admission.OnboardingProgressService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.Optional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下游经销端的准入与入驻（PG-D01 工作台的入驻引导）：本企业的准入申请、协议在线确认、入驻步骤进度
 * （契约 contracts/openapi/sdp-downstream-api.yaml）。
 *
 * <p>六个接口都只看、只动登录的人自己所在的企业：请求里没有企业标识，企业和操作人都取自登录态。
 * 权限照 PRD 01 第 3.3 节：申请归“上架方式、企业画像、经营大类”（企业管理员能提交，数据管理员只能看）；
 * 协议归“签署《数据授权协议》”（只有企业管理员）；入驻进度归工作台（下游四种角色都能看）。
 * 同样的检查在模块的服务里还有一遍，规则、状态机、留痕、通知都在那里。
 */
@RestController
public class DownstreamAdmissionController {

    private final AdmissionApplicationService applications;
    private final AgreementService agreements;
    private final OnboardingProgressService onboarding;

    public DownstreamAdmissionController(AdmissionApplicationService applications, AgreementService agreements,
            OnboardingProgressService onboarding) {
        this.applications = applications;
        this.agreements = agreements;
        this.onboarding = onboarding;
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.READ)
    @GetMapping("/api/downstream/admission/category-options")
    @Operation(operationId = "listDownstreamAdmissionCategoryOptions", summary = "下游经销端 · 准入申请可以申报的经营大类")
    public ApiResponse<AdmissionCategoryOptionListView> listCategoryOptions() {
        return ApiResponse.ok(AdmissionCategoryOptionListView.of(applications.categoryOptions()));
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.READ)
    @GetMapping("/api/downstream/admission")
    @Operation(operationId = "getDownstreamAdmission", summary = "下游经销端 · 本企业的准入申请")
    public ApiResponse<AdmissionMineView> getAdmission() {
        return ApiResponse.ok(AdmissionMineView.of(applications.mine()));
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/admission/submit")
    @Operation(operationId = "submitDownstreamAdmission", summary = "下游经销端 · 提交准入申请")
    public ApiResponse<AdmissionMineView> submitAdmission(@Valid @RequestBody AdmissionSubmitRequest request) {
        return ApiResponse.ok(AdmissionMineView.of(Optional.of(applications.submit(request.toSubmission()))));
    }

    @RequirePermission(feature = Feature.DN_AGREEMENT_SIGN, level = AccessLevel.READ)
    @GetMapping("/api/downstream/agreements/current")
    @Operation(operationId = "getDownstreamAgreement", summary = "下游经销端 · 现行的协议和本企业的确认情况")
    public ApiResponse<AdmissionAgreementView> getAgreement(@RequestParam AgreementType agreementType) {
        return ApiResponse.ok(AdmissionAgreementView.of(agreements.mine(agreementType)));
    }

    @RequirePermission(feature = Feature.DN_AGREEMENT_SIGN, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/agreements/confirm")
    @Operation(operationId = "confirmDownstreamAgreement", summary = "下游经销端 · 在线确认协议")
    public ApiResponse<AdmissionAgreementView> confirmAgreement(
            @Valid @RequestBody AdmissionAgreementConfirmRequest request) {
        return ApiResponse.ok(AdmissionAgreementView.of(agreements.confirm(request.agreementType(),
                request.version(), request.acknowledged())));
    }

    @RequirePermission(feature = Feature.DN_WORKBENCH, level = AccessLevel.READ)
    @GetMapping("/api/downstream/onboarding")
    @Operation(operationId = "getDownstreamOnboarding", summary = "下游经销端 · 本企业的入驻进度")
    public ApiResponse<AdmissionOnboardingView> getOnboarding() {
        return ApiResponse.ok(AdmissionOnboardingView.of(onboarding.mine()));
    }
}
