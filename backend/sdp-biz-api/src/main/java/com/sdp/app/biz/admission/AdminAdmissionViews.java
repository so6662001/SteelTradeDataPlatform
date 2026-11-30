package com.sdp.app.biz.admission;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.AdmissionApplication;
import com.sdp.enterprise.admission.AdmissionConclusion;
import com.sdp.enterprise.admission.AdmissionDetail;
import com.sdp.enterprise.admission.AdmissionListItem;
import com.sdp.enterprise.admission.AdmissionStatus;
import com.sdp.enterprise.admission.AgreementType;
import com.sdp.enterprise.admission.ApproveBlocker;
import com.sdp.enterprise.admission.BusinessForm;
import com.sdp.enterprise.admission.EvaluatedCategory;
import com.sdp.enterprise.admission.OnboardingOverview;
import com.sdp.enterprise.admission.OnboardingProgress;
import com.sdp.enterprise.admission.OnboardingStep;
import com.sdp.enterprise.admission.OnboardingStepState;
import com.sdp.enterprise.admission.OnboardingStepStatus;
import com.sdp.enterprise.admission.SigningView;
import com.sdp.enterprise.admission.SupplementItem;
import com.sdp.ports.certification.CertificationStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 准入审核接口的请求和返回（契约里 Admission 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。
 * 枚举直接用模块里的：模块里加了取值而契约没跟上，契约一致性测试会失败。只有认证状态多一个“查不到”，单独有一个枚举。
 */
final class AdminAdmissionViews {

    private AdminAdmissionViews() {
    }

    private static OffsetDateTime time(LocalDateTime value) {
        return value == null ? null : EnterpriseTime.withOffset(value);
    }

    /** 契约的 AdmissionCertificationStatus：比认证端口的状态多一个 UNKNOWN（货袋子没有这家企业，或者认证服务没有接入）。 */
    enum AdmissionCertificationStatus {
        NOT_SUBMITTED, IN_REVIEW, CERTIFIED, INVALIDATED, UNKNOWN;

        static AdmissionCertificationStatus of(CertificationStatus status) {
            return status == null ? UNKNOWN : valueOf(status.name());
        }
    }

    /** 契约的 AdmissionCategory。 */
    record AdmissionCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean accepted,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean main) {

        static List<AdmissionCategoryView> of(List<EvaluatedCategory> categories) {
            return categories.stream().map(category -> new AdmissionCategoryView(category.categoryCode(),
                    category.acceptance().name(), category.acceptance().steel(), category.acceptance().accepted(),
                    category.main())).toList();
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

        static List<AdmissionSigningView> of(List<SigningView> signings) {
            return signings.stream().map(view -> new AdmissionSigningView(Long.toString(view.signing().signingId()),
                    view.signing().agreementType(), view.signing().agreementVersion(), view.signing().signerName(),
                    time(view.signing().signedAt()), view.current())).toList();
        }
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

        static List<AdmissionStepView> of(OnboardingProgress progress) {
            return progress.steps().stream().map(state -> of(state, progress.nonSteelOnly())).toList();
        }

        private static AdmissionStepView of(OnboardingStepState state, boolean nonSteelOnly) {
            return new AdmissionStepView(state.step(), state.step().title(nonSteelOnly), state.status(),
                    state.step().technical(), time(state.startedAt()), time(state.completedAt()));
        }
    }

    /** 契约的 AdmissionListItem。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdmissionListItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String applicationId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) AdmissionStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) BusinessForm businessForm,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean nonSteelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionCategoryView> categories,
            String regionCode,
            String steelScaleTier,
            String nonSteelScaleTier,
            @Schema(requiredMode = RequiredMode.REQUIRED) EnterpriseSource source,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean certifiedAtSubmit,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean agreementConfirmed,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) int submitCount,
            String contactName,
            OffsetDateTime reviewedAt,
            OffsetDateTime scopeNoticedAt) {

        static AdmissionListItemView of(AdmissionListItem item) {
            AdmissionApplication a = item.application();
            return new AdmissionListItemView(Long.toString(a.applicationId()), Long.toString(a.enterpriseId()),
                    a.enterpriseName(), a.status(), a.businessForm(), a.nonSteelOnly(),
                    AdmissionCategoryView.of(item.view().categories()), a.regionCode(), a.steelScaleTier(),
                    a.nonSteelScaleTier(), a.source(), a.certifiedAtSubmit(), item.agreementConfirmed(),
                    time(a.submittedAt()), a.submitSeq(), a.submittedByName(), time(a.reviewedAt()),
                    time(a.scopeNoticedAt()));
        }
    }

    /** 契约的 AdmissionListPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdmissionListPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionListItemView> items,
            String nextCursor) {

        static AdmissionListPageView of(KeysetPage<AdmissionListItem> page) {
            return new AdmissionListPageView(page.items().stream().map(AdmissionListItemView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 AdmissionDetail。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdmissionDetailView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String applicationId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) AdmissionStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) BusinessForm businessForm,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean nonSteelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionCategoryView> categories,
            String regionCode,
            String steelScaleTier,
            String nonSteelScaleTier,
            @Schema(requiredMode = RequiredMode.REQUIRED) EnterpriseSource source,
            @Schema(requiredMode = RequiredMode.REQUIRED) AdmissionCertificationStatus certificationStatus,
            OffsetDateTime certifiedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean agreementConfirmed,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime firstSubmittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) int submitCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) String contactName,
            AdmissionConclusion conclusion,
            List<SupplementItem> supplementItems,
            String reviewNote,
            OffsetDateTime reviewedAt,
            OffsetDateTime scopeNoticedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionConclusion> allowedConclusions,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ApproveBlocker> approveBlockers,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionSigningView> signings) {

        static AdmissionDetailView of(AdmissionDetail detail) {
            AdmissionApplication a = detail.application();
            return new AdmissionDetailView(Long.toString(a.applicationId()), Long.toString(a.enterpriseId()),
                    a.enterpriseName(), a.status(), a.businessForm(), a.nonSteelOnly(),
                    AdmissionCategoryView.of(detail.view().categories()), a.regionCode(), a.steelScaleTier(),
                    a.nonSteelScaleTier(), a.source(), AdmissionCertificationStatus.of(detail.certificationStatus()),
                    time(detail.certifiedAt()), detail.agreementConfirmed(), time(a.submittedAt()),
                    time(a.firstSubmittedAt()), a.submitSeq(), a.submittedByName(), a.conclusion(),
                    a.conclusion() == AdmissionConclusion.RETURN ? a.supplementItems() : null, a.reviewNote(),
                    time(a.reviewedAt()), time(a.scopeNoticedAt()), detail.allowedConclusions(),
                    detail.approveBlockers().stream().sorted().toList(), AdmissionSigningView.of(detail.signings()));
        }
    }

    /** 契约的 AdmissionOnboarding（运营看的，带协议签署记录）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdmissionOnboardingView(
            AdmissionStatus admissionStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean nonSteelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) int doneCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int totalCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionStepView> steps,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdmissionSigningView> signings) {

        static AdmissionOnboardingView of(OnboardingOverview overview) {
            OnboardingProgress progress = overview.progress();
            return new AdmissionOnboardingView(progress.admissionStatus(), progress.nonSteelOnly(),
                    progress.doneCount(), progress.totalCount(), AdmissionStepView.of(progress),
                    AdmissionSigningView.of(overview.signings()));
        }
    }

    /** 契约的 AdmissionScopeNotice。 */
    record AdmissionScopeNoticeView(@Schema(requiredMode = RequiredMode.REQUIRED) int noticedCount) {
    }

    /** 契约的 AdmissionReviewRequest。退回补充要列出补充什么，在服务里核对（3651）。 */
    record AdmissionReviewRequest(
            @NotNull AdmissionConclusion conclusion,
            @Size(max = 4) List<@NotNull SupplementItem> supplementItems,
            @Size(max = 500) String note) {
    }

    /** 契约的 AdmissionReopenRequest。 */
    record AdmissionReopenRequest(@NotBlank @Size(max = 500) String reason) {
    }

    /** 契约的 AdmissionScopeNoticeRequest。 */
    record AdmissionScopeNoticeRequest(
            @NotEmpty @Size(max = 50) List<@NotBlank @Size(max = 32) String> categoryCodes) {
    }
}
