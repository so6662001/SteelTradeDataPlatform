package com.sdp.app.downstream.admission;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.AdmissionApplication;
import com.sdp.enterprise.admission.AdmissionApplicationService;
import com.sdp.enterprise.admission.AdmissionConclusion;
import com.sdp.enterprise.admission.AdmissionStatus;
import com.sdp.enterprise.admission.AdmissionSubmission;
import com.sdp.enterprise.admission.AdmissionView;
import com.sdp.enterprise.admission.AgreementSigning;
import com.sdp.enterprise.admission.AgreementStatus;
import com.sdp.enterprise.admission.AgreementType;
import com.sdp.enterprise.admission.BusinessForm;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.admission.OnboardingProgress;
import com.sdp.enterprise.admission.OnboardingStep;
import com.sdp.enterprise.admission.OnboardingStepStatus;
import com.sdp.enterprise.admission.SupplementItem;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 下游准入与入驻接口的请求和返回（契约里 Admission 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。
 * 给企业看的申请里没有审核人、入驻来源这些运营侧的内容。枚举直接用模块里的：
 * 模块里加了取值而契约没跟上，契约一致性测试会失败。
 */
final class DownstreamAdmissionViews {

    private DownstreamAdmissionViews() {
    }

    private static OffsetDateTime time(LocalDateTime value) {
        return value == null ? null : EnterpriseTime.withOffset(value);
    }

    /** 契约的 AdmissionCategoryOption。 */
    record AdmissionCategoryOptionView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean accepted) {
    }

    /** 契约的 AdmissionCategoryOptionList。 */
    record AdmissionCategoryOptionListView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionCategoryOptionView> items) {

        static AdmissionCategoryOptionListView of(List<CategoryAcceptance> options) {
            return new AdmissionCategoryOptionListView(options.stream().map(option -> new AdmissionCategoryOptionView(
                    option.categoryCode(), option.name(), option.steel(), option.accepted())).toList());
        }
    }

    /** 契约的 AdmissionCategory。 */
    record AdmissionCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean accepted,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean main) {
    }

    /** 契约的 AdmissionApplication：企业看到的自己的申请。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdmissionApplicationView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String applicationId,
            @Schema(requiredMode = RequiredMode.REQUIRED) AdmissionStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) BusinessForm businessForm,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean nonSteelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionCategoryView> categories,
            String regionCode,
            String steelScaleTier,
            String nonSteelScaleTier,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) int submitCount,
            AdmissionConclusion conclusion,
            List<SupplementItem> supplementItems,
            String reviewNote,
            OffsetDateTime reviewedAt) {

        static AdmissionApplicationView of(AdmissionView view) {
            AdmissionApplication a = view.application();
            return new AdmissionApplicationView(Long.toString(a.applicationId()), a.status(), a.businessForm(),
                    a.nonSteelOnly(),
                    view.categories().stream().map(category -> new AdmissionCategoryView(category.categoryCode(),
                            category.acceptance().name(), category.acceptance().steel(),
                            category.acceptance().accepted(), category.main())).toList(),
                    a.regionCode(), a.steelScaleTier(), a.nonSteelScaleTier(), time(a.submittedAt()), a.submitSeq(),
                    a.conclusion(), a.conclusion() == AdmissionConclusion.RETURN ? a.supplementItems() : null,
                    a.reviewNote(), time(a.reviewedAt()));
        }
    }

    /** 契约的 AdmissionMine。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdmissionMineView(
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean submitted,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canSubmit,
            AdmissionApplicationView application) {

        static AdmissionMineView of(Optional<AdmissionView> view) {
            AdmissionStatus status = view.map(found -> found.application().status()).orElse(null);
            return new AdmissionMineView(view.isPresent(), AdmissionApplicationService.canSubmit(status),
                    view.map(AdmissionApplicationView::of).orElse(null));
        }
    }

    /** 契约的 AdmissionDeclaredCategory。 */
    record AdmissionDeclaredCategoryRequest(
            @NotBlank @Size(max = 32) String categoryCode,
            @NotNull Boolean main) {
    }

    /**
     * 契约的 AdmissionSubmitRequest。企业、提交人不在请求里，取登录态；企业名称取货袋子的企业认证。
     * 大类存不存在、主营是不是正好一个、规模档和大类对不对得上，在模块里核对。
     */
    record AdmissionSubmitRequest(
            @NotEmpty @Size(max = 50) List<@NotNull @Valid AdmissionDeclaredCategoryRequest> categories,
            @NotNull BusinessForm businessForm,
            @Size(max = 12) String regionCode,
            @Size(max = 32) String steelScaleTier,
            @Size(max = 32) String nonSteelScaleTier) {

        AdmissionSubmission toSubmission() {
            return new AdmissionSubmission(categories.stream()
                    .map(category -> new DeclaredCategory(category.categoryCode(), category.main())).toList(),
                    businessForm, regionCode, steelScaleTier, nonSteelScaleTier);
        }
    }

    /** 契约的 AdmissionAgreementSigning。 */
    record AdmissionSigningView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String signingId,
            @Schema(requiredMode = RequiredMode.REQUIRED) AgreementType agreementType,
            @Schema(requiredMode = RequiredMode.REQUIRED) String agreementVersion,
            @Schema(requiredMode = RequiredMode.REQUIRED) String signerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime signedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean current) {
    }

    /** 契约的 AdmissionAgreement：现行的协议和本企业的确认情况。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdmissionAgreementView(
            @Schema(requiredMode = RequiredMode.REQUIRED) AgreementType agreementType,
            @Schema(requiredMode = RequiredMode.REQUIRED) String version,
            @Schema(requiredMode = RequiredMode.REQUIRED) String title,
            String contentUrl,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime effectiveAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean confirmed,
            AdmissionSigningView signing) {

        static AdmissionAgreementView of(AgreementStatus status) {
            AgreementSigning signing = status.signing();
            return new AdmissionAgreementView(status.current().agreementType(), status.current().version(),
                    status.current().title(), status.current().contentUrl(), time(status.current().effectiveAt()),
                    status.confirmed(),
                    signing == null ? null : new AdmissionSigningView(Long.toString(signing.signingId()),
                            signing.agreementType(), signing.agreementVersion(), signing.signerName(),
                            time(signing.signedAt()), true));
        }
    }

    /** 契约的 AdmissionAgreementConfirmRequest。确认人和时间不在请求里：人取登录态，时间取服务器。 */
    record AdmissionAgreementConfirmRequest(
            @NotNull AgreementType agreementType,
            @NotBlank @Size(max = 32) String version,
            @NotNull Boolean acknowledged) {
    }

    /** 契约的 AdmissionOnboardingStep。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdmissionStepView(
            @Schema(requiredMode = RequiredMode.REQUIRED) OnboardingStep stepCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String title,
            @Schema(requiredMode = RequiredMode.REQUIRED) OnboardingStepStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean technical,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt) {
    }

    /** 契约的 AdmissionOnboarding（企业看的，不带协议签署记录）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdmissionOnboardingView(
            AdmissionStatus admissionStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean nonSteelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) int doneCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int totalCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionStepView> steps) {

        static AdmissionOnboardingView of(OnboardingProgress progress) {
            return new AdmissionOnboardingView(progress.admissionStatus(), progress.nonSteelOnly(),
                    progress.doneCount(), progress.totalCount(),
                    progress.steps().stream().map(state -> new AdmissionStepView(state.step(),
                            state.step().title(progress.nonSteelOnly()), state.status(), state.step().technical(),
                            time(state.startedAt()), time(state.completedAt()))).toList());
        }
    }
}
