package com.sdp.app.biz.qualification;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.app.biz.qualification.QualificationBrandLinker.LinkState;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.ApplicationBrand;
import com.sdp.enterprise.qualification.ApplicationCategory;
import com.sdp.enterprise.qualification.ApplicationMaterial;
import com.sdp.enterprise.qualification.ApplicationStatus;
import com.sdp.enterprise.qualification.ApplicationType;
import com.sdp.enterprise.qualification.ApplicationView;
import com.sdp.enterprise.qualification.BrandProofType;
import com.sdp.enterprise.qualification.CategoryDecision;
import com.sdp.enterprise.qualification.FirstReviewCommand;
import com.sdp.enterprise.qualification.FirstReviewCommand.BrandLink;
import com.sdp.enterprise.qualification.FirstReviewCommand.CategoryConclusion;
import com.sdp.enterprise.qualification.FirstReviewCommand.MaterialCheck;
import com.sdp.enterprise.qualification.MaterialItem;
import com.sdp.enterprise.qualification.MaterialItemDraft;
import com.sdp.enterprise.qualification.MaterialRequirement;
import com.sdp.enterprise.qualification.MaterialScope;
import com.sdp.enterprise.qualification.MaterialVerdict;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.MillQualification.RevokeProposal;
import com.sdp.enterprise.qualification.QualificationActor;
import com.sdp.enterprise.qualification.QualificationApplication;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.ProductOption;
import com.sdp.enterprise.qualification.QualificationMaterial;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationDetail;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.CategoryStat;
import com.sdp.enterprise.qualification.QualificationOpsViews.GrantedBuyers;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationOverview;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationStats;
import com.sdp.enterprise.qualification.QualificationOpsViews.RejectReason;
import com.sdp.enterprise.qualification.QualificationStatus;
import com.sdp.enterprise.qualification.QualificationView;
import com.sdp.enterprise.qualification.RecordStep;
import com.sdp.enterprise.qualification.RegisteredCategory;
import com.sdp.enterprise.qualification.ReviewCheck;
import com.sdp.enterprise.qualification.ReviewRecord;
import com.sdp.enterprise.qualification.ReviewResult;
import com.sdp.enterprise.qualification.SuspendReason;
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.ports.storage.DownloadLink;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 厂家资格审核接口的请求和返回（契约 sdp-biz-api.yaml 里 Qualification 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。枚举直接用模块里的：
 * 模块里加了取值而契约没跟上，契约一致性测试会失败。前面几种结构（品名、大类、材料清单项、材料）和上游查询服务里
 * 给企业看的是同一种，两个应用各写一份。
 */
final class AdminQualificationViews {

    /** 一次审核里各种清单最多多少项：挡住离谱的请求，真正的规则在模块里。 */
    private static final int MAX_LIST = 500;
    private static final int MAX_ID_LENGTH = 19;
    private static final int MAX_BASIS = 500;

    private AdminQualificationViews() {
    }

    private static OffsetDateTime time(LocalDateTime value) {
        return value == null ? null : EnterpriseTime.withOffset(value);
    }

    /** 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝，不去查库。 */
    static long idOf(String text, String name) {
        if (text != null && !text.isEmpty() && text.length() <= MAX_ID_LENGTH
                && text.chars().allMatch(c -> c >= '0' && c <= '9')) {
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

    private static List<Long> idsOf(List<String> texts, String name) {
        return texts == null ? List.of() : texts.stream().map(text -> idOf(text, name)).toList();
    }

    /** 契约的 QualificationProduct。 */
    record QualificationProductView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean enabled) {

        static QualificationProductView of(ProductOption product) {
            return new QualificationProductView(Long.toString(product.productId()), product.name(), product.enabled());
        }

        /** 按标识从大类里找品名；品类树里已经没有的，名称就是标识本身。 */
        static List<QualificationProductView> of(CategoryOption category, List<Long> productIds) {
            return productIds.stream().map(id -> {
                ProductOption found = category == null ? null : category.product(id).orElse(null);
                return found == null ? new QualificationProductView(Long.toString(id), Long.toString(id), false)
                        : of(found);
            }).toList();
        }
    }

    /** 契约的 QualificationCategoryOption。 */
    record QualificationCategoryOptionView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean accepted,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationProductView> products) {

        static QualificationCategoryOptionView of(CategoryOption category) {
            return new QualificationCategoryOptionView(category.code(), category.name(), category.steel(),
                    category.accepted(), category.products().stream().map(QualificationProductView::of).toList());
        }
    }

    /** 契约的 QualificationMaterialItem。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationMaterialItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String itemId,
            @Schema(requiredMode = RequiredMode.REQUIRED) MaterialScope scope,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String checkPoint,
            @Schema(requiredMode = RequiredMode.REQUIRED) MaterialRequirement requirement,
            String groupName,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean enabled,
            @Schema(requiredMode = RequiredMode.REQUIRED) int sortNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) int rowVersion) {

        static QualificationMaterialItemView of(MaterialItem item) {
            return new QualificationMaterialItemView(Long.toString(item.itemId()), item.scope(), item.name(),
                    item.checkPoint() == null ? "" : item.checkPoint(), item.requirement(), item.groupName(),
                    item.enabled(), item.sortNo(), item.rowVersion());
        }
    }

    /** 契约的 QualificationRegisteredCategory。 */
    record QualificationRegisteredCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationProductView> products,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate validFrom,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate validTo) {

        static QualificationRegisteredCategoryView of(RegisteredCategory category, Map<String, CategoryOption> catalog) {
            CategoryOption known = catalog.get(category.categoryCode());
            return new QualificationRegisteredCategoryView(category.categoryCode(),
                    known == null ? category.categoryCode() : known.name(), category.steel(),
                    QualificationProductView.of(known, category.productIds()), category.validFrom(),
                    category.validTo());
        }
    }

    /** 契约的 QualificationDeclaredCategory。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationDeclaredCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean accepted,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationProductView> declaredProducts,
            CategoryDecision decision,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationProductView> verifiedProducts) {

        static QualificationDeclaredCategoryView of(ApplicationCategory category, Map<String, CategoryOption> catalog) {
            CategoryOption known = catalog.get(category.categoryCode());
            return new QualificationDeclaredCategoryView(category.categoryCode(),
                    known == null ? category.categoryCode() : known.name(), category.steel(),
                    known != null && known.accepted(),
                    QualificationProductView.of(known, category.declaredProductIds()), category.decision(),
                    QualificationProductView.of(known, category.verifiedProductIds()));
        }
    }

    /** 契约的 QualificationApplicationMaterial。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationApplicationMaterialView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String materialId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String fileName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String contentType,
            @Schema(requiredMode = RequiredMode.REQUIRED) long sizeBytes,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime uploadedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) String itemId,
            String categoryCode,
            MaterialVerdict verdict) {

        static QualificationApplicationMaterialView of(ApplicationMaterial used) {
            QualificationMaterial file = used.material();
            return new QualificationApplicationMaterialView(Long.toString(file.materialId()), file.fileName(),
                    file.contentType(), file.sizeBytes(), time(file.uploadedAt()), Long.toString(used.itemId()),
                    used.categoryCode(), used.verdict());
        }
    }

    /** 契约的 QualificationBrand：运营看的，带上品牌名已经登记在哪家厂家名下、登记着的品牌在品牌字典那边的情况。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationBrandView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String brandId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> categoryCodes,
            @Schema(requiredMode = RequiredMode.REQUIRED) BrandProofType proofType,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> aliases,
            Boolean linkDecision,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean registered,
            String clashWith,
            LinkState dictionaryLink) {

        /** @param links 登记着的品牌在品牌字典那边的情况，键是品牌名称；没有查就给空的 */
        static QualificationBrandView of(ApplicationBrand brand, Map<Long, String> clashes,
                Map<String, LinkState> links) {
            return new QualificationBrandView(Long.toString(brand.brandId()), brand.brandName(),
                    brand.categoryCodes(), brand.proofType(), brand.aliases(), brand.linkDecision(),
                    brand.registered(), clashes.get(brand.brandId()),
                    brand.registered() ? links.get(brand.brandName()) : null);
        }
    }

    /** 契约的 QualificationCheckResult。 */
    record QualificationCheckResultView(
            @Schema(requiredMode = RequiredMode.REQUIRED) ReviewCheck check,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean satisfied) {
    }

    /** 契约的 QualificationApplication：运营看到的申请。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationApplicationView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String applicationId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String applicationNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) String qualificationId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) ApplicationType type,
            @Schema(requiredMode = RequiredMode.REQUIRED) ApplicationStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean hasSteel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean hasNonSteel,
            @Schema(requiredMode = RequiredMode.REQUIRED) int submitSeq,
            @Schema(requiredMode = RequiredMode.REQUIRED) String submittedByName,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime firstSubmittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationDeclaredCategoryView> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationBrandView> brands,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationApplicationMaterialView> materials,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> affiliates,
            String reviewNote,
            LocalDate grantedValidTo,
            OffsetDateTime decidedAt,
            String firstReviewerName,
            OffsetDateTime firstReviewedAt,
            String secondReviewerName,
            OffsetDateTime secondReviewedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationCheckResultView> checks,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> registeredAffiliates) {

        static QualificationApplicationView of(ApplicationView view, Map<String, CategoryOption> catalog,
                Map<Long, String> clashes, Map<String, LinkState> links) {
            QualificationApplication application = view.application();
            List<QualificationCheckResultView> checks = new ArrayList<>();
            for (ReviewCheck check : ReviewCheck.values()) {
                Boolean satisfied = application.reviewChecks().get(check);
                if (satisfied != null) {
                    checks.add(new QualificationCheckResultView(check, satisfied));
                }
            }
            return new QualificationApplicationView(Long.toString(application.applicationId()),
                    application.applicationNo(), Long.toString(application.qualificationId()),
                    Long.toString(application.enterpriseId()), application.enterpriseName(), application.type(),
                    application.status(), application.hasSteel(), application.hasNonSteel(), application.submitSeq(),
                    application.submittedByName() == null ? "" : application.submittedByName(),
                    time(application.firstSubmittedAt()), time(application.submittedAt()),
                    view.categories().stream().map(category -> QualificationDeclaredCategoryView.of(category, catalog))
                            .toList(),
                    view.brands().stream().map(brand -> QualificationBrandView.of(brand, clashes, links)).toList(),
                    view.materials().stream().map(QualificationApplicationMaterialView::of).toList(),
                    application.affiliates(), application.reviewNote(), application.grantedValidTo(),
                    time(application.decidedAt()), application.firstReviewerName(),
                    time(application.firstReviewedAt()), application.secondReviewerName(),
                    time(application.secondReviewedAt()), checks, application.registeredAffiliates());
        }
    }

    /** 契约的 QualificationRecord：运营看到的审核与变更记录。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationRecordView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String recordId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String qualificationId,
            String applicationId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) RecordStep step,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean renewal,
            ReviewResult result,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationStatus fromStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationStatus toStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationActor actor,
            String operatorName,
            SuspendReason reasonCode,
            String basis,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime createdAt) {

        static QualificationRecordView of(ReviewRecord record) {
            return new QualificationRecordView(Long.toString(record.recordId()),
                    Long.toString(record.qualificationId()),
                    record.applicationId() == null ? null : Long.toString(record.applicationId()),
                    Long.toString(record.enterpriseId()), record.enterpriseName(), record.step(), record.renewal(),
                    record.result(), record.fromStatus() == null ? QualificationStatus.NONE : record.fromStatus(),
                    record.toStatus(), record.actor(), record.operatorName(), record.reasonCode(), record.basis(),
                    time(record.createdAt()));
        }
    }

    /** 契约的 QualificationRevokeProposal。 */
    record QualificationRevokeProposalView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String proposedByName,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime proposedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) SuspendReason reason,
            @Schema(requiredMode = RequiredMode.REQUIRED) String basis) {

        static QualificationRevokeProposalView of(RevokeProposal proposal) {
            return proposal == null ? null : new QualificationRevokeProposalView(
                    proposal.proposedByName() == null ? "" : proposal.proposedByName(), time(proposal.proposedAt()),
                    proposal.reason(), proposal.basis());
        }
    }

    /** 契约的 Qualification。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationSummaryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String qualificationId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean hasSteel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean hasNonSteel,
            LocalDate validFrom,
            LocalDate validTo,
            Long remainingDays,
            SuspendReason reasonCode,
            String statusNote,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> affiliates,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime statusChangedAt,
            QualificationRevokeProposalView revokeProposal,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationRegisteredCategoryView> categories) {

        static QualificationSummaryView of(MillQualification qualification, List<RegisteredCategory> categories,
                Long remainingDays, Map<String, CategoryOption> catalog) {
            return new QualificationSummaryView(Long.toString(qualification.qualificationId()),
                    Long.toString(qualification.enterpriseId()), qualification.enterpriseName(),
                    qualification.status(), qualification.hasSteel(), qualification.hasNonSteel(),
                    qualification.validFrom(), qualification.validTo(), remainingDays, qualification.reasonCode(),
                    qualification.statusNote(), qualification.affiliates(), time(qualification.statusChangedAt()),
                    QualificationRevokeProposalView.of(qualification.revokeProposal()),
                    categories.stream().map(category -> QualificationRegisteredCategoryView.of(category, catalog))
                            .toList());
        }
    }

    /** 契约的 QualificationApplicationListItem。 */
    record QualificationApplicationListItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationApplicationView application,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> hints) {
    }

    /** 契约的 QualificationApplicationPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationApplicationPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationApplicationListItemView> items,
            String nextCursor) {

        static QualificationApplicationPageView of(KeysetPage<ApplicationListItem> page) {
            return new QualificationApplicationPageView(page.items().stream()
                    .map(item -> new QualificationApplicationListItemView(
                            QualificationApplicationView.of(item.view(), item.catalog(), Map.of(), Map.of()),
                            item.hints()))
                    .toList(), page.nextCursor());
        }
    }

    /** 契约的 QualificationApplicationDetail。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationApplicationDetailView(
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationApplicationView application,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationSummaryView qualification,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationMaterialItemView> items,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationCategoryOptionView> options,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> hints,
            CertificationStatus certificationStatus,
            String businessScope,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationRecordView> records) {

        static QualificationApplicationDetailView of(ApplicationDetail detail, LocalDate today,
                Map<String, LinkState> links) {
            MillQualification qualification = detail.qualification();
            return new QualificationApplicationDetailView(
                    QualificationApplicationView.of(detail.view(), detail.catalog(), detail.brandClashes(), links),
                    QualificationSummaryView.of(qualification, detail.registered(),
                            com.sdp.enterprise.qualification.QualificationRules.remainingDays(
                                    qualification.validTo(), today), detail.catalog()),
                    detail.items().stream().map(QualificationMaterialItemView::of).toList(),
                    detail.catalog().values().stream().map(QualificationCategoryOptionView::of).toList(),
                    detail.hints(), detail.certificationStatus(), detail.businessScope(),
                    detail.records().stream().map(QualificationRecordView::of).toList());
        }
    }

    /** 契约的 QualificationListItem。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationListItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationSummaryView qualification,
            String openRenewalId,
            ApplicationStatus openRenewalStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> signals) {

        static QualificationListItemView of(QualificationListItem item) {
            QualificationApplication renewal = item.openRenewal();
            return new QualificationListItemView(QualificationSummaryView.of(item.qualification(), item.categories(),
                    item.remainingDays(), item.catalog()),
                    renewal == null ? null : Long.toString(renewal.applicationId()),
                    renewal == null ? null : renewal.status(), item.signals());
        }
    }

    /** 契约的 QualificationPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationListItemView> items,
            String nextCursor) {

        static QualificationPageView of(KeysetPage<QualificationListItem> page) {
            return new QualificationPageView(page.items().stream().map(QualificationListItemView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 QualificationDetail。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationDetailView(
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationSummaryView qualification,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationBrandView> brands,
            QualificationApplicationView application,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationRecordView> records) {

        static QualificationDetailView of(QualificationView view, Map<String, LinkState> links) {
            return new QualificationDetailView(
                    QualificationSummaryView.of(view.qualification(), view.categories(), view.remainingDays(),
                            view.catalog()),
                    view.brands().stream().map(brand -> QualificationBrandView.of(brand, Map.of(), links)).toList(),
                    view.application() == null ? null
                            : QualificationApplicationView.of(view.application(), view.catalog(), Map.of(), links),
                    view.records().stream().map(QualificationRecordView::of).toList());
        }
    }

    /** 契约的 QualificationRecordPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationRecordPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationRecordView> items,
            String nextCursor) {

        static QualificationRecordPageView of(KeysetPage<ReviewRecord> page) {
            return new QualificationRecordPageView(page.items().stream().map(QualificationRecordView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 QualificationMaterialLink。 */
    record QualificationMaterialLinkView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String url,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime expireAt) {

        static QualificationMaterialLinkView of(DownloadLink link) {
            return new QualificationMaterialLinkView(link.url().toString(),
                    link.expireAt().atZone(EnterpriseTime.ZONE).toOffsetDateTime());
        }
    }

    /** 契约的 QualificationGrantedBuyers。 */
    record QualificationGrantedBuyersView(
            @Schema(requiredMode = RequiredMode.REQUIRED) long total,
            @Schema(requiredMode = RequiredMode.REQUIRED) long steelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) long nonSteelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) long both,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean truncated) {

        static QualificationGrantedBuyersView of(GrantedBuyers buyers) {
            return buyers == null ? null : new QualificationGrantedBuyersView(buyers.total(), buyers.steelOnly(),
                    buyers.nonSteelOnly(), buyers.both(), buyers.truncated());
        }
    }

    /** 契约的 QualificationOverview。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationOverviewView(
            @Schema(requiredMode = RequiredMode.REQUIRED) long pendingFirst,
            OffsetDateTime oldestPendingFirst,
            @Schema(requiredMode = RequiredMode.REQUIRED) long pendingSecond,
            @Schema(requiredMode = RequiredMode.REQUIRED) long expiringSoon,
            @Schema(requiredMode = RequiredMode.REQUIRED) int expiringWindowDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) long renewalInProgress,
            @Schema(requiredMode = RequiredMode.REQUIRED) long grantedSteelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) long grantedNonSteelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) long grantedBoth,
            @Schema(requiredMode = RequiredMode.REQUIRED) int recentDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) long recentPassed,
            @Schema(requiredMode = RequiredMode.REQUIRED) long recentRejected,
            Double averageReviewHours,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean recentTruncated,
            QualificationGrantedBuyersView grantedBuyers) {

        static QualificationOverviewView of(QualificationOverview overview) {
            return new QualificationOverviewView(overview.pendingFirst(), time(overview.oldestPendingFirst()),
                    overview.pendingSecond(), overview.expiringSoon(), overview.expiringWindowDays(),
                    overview.renewalInProgress(), overview.grantedSteelOnly(), overview.grantedNonSteelOnly(),
                    overview.grantedBoth(), overview.recentDays(), overview.recentPassed(),
                    overview.recentRejected(), overview.averageReviewHours(), overview.recentTruncated(),
                    QualificationGrantedBuyersView.of(overview.grantedBuyers()));
        }
    }

    /** 契约的 QualificationRejectReason。 */
    record QualificationRejectReasonView(
            @Schema(requiredMode = RequiredMode.REQUIRED) ReviewCheck check,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label,
            @Schema(requiredMode = RequiredMode.REQUIRED) long count) {

        static QualificationRejectReasonView of(RejectReason reason) {
            return new QualificationRejectReasonView(reason.check(), reason.label(), reason.count());
        }
    }

    /** 契约的 QualificationCategoryStat。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationCategoryStatView(
            String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) long applied,
            @Schema(requiredMode = RequiredMode.REQUIRED) long passed,
            @Schema(requiredMode = RequiredMode.REQUIRED) long rejected,
            @Schema(requiredMode = RequiredMode.REQUIRED) long inReview,
            Double averageReviewHours,
            @Schema(requiredMode = RequiredMode.REQUIRED) long qualifiedMills,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationRejectReasonView> mainRejectReasons,
            @Schema(requiredMode = RequiredMode.REQUIRED) long rejectedUnclassified) {

        static QualificationCategoryStatView of(CategoryStat stat) {
            return new QualificationCategoryStatView(stat.categoryCode(), stat.name(), stat.steel(), stat.applied(),
                    stat.passed(), stat.rejected(), stat.inReview(), stat.averageReviewHours(),
                    stat.qualifiedMills(),
                    stat.mainRejectReasons().stream().map(QualificationRejectReasonView::of).toList(),
                    stat.rejectedUnclassified());
        }
    }

    /** 契约的 QualificationStats。 */
    record QualificationStatsView(
            @Schema(requiredMode = RequiredMode.REQUIRED) int days,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationCategoryStatView> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationCategoryStatView steelTotal,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationCategoryStatView nonSteelTotal,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationCategoryStatView total,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean truncated) {

        static QualificationStatsView of(QualificationStats stats) {
            return new QualificationStatsView(stats.days(),
                    stats.categories().stream().map(QualificationCategoryStatView::of).toList(),
                    QualificationCategoryStatView.of(stats.steelTotal()),
                    QualificationCategoryStatView.of(stats.nonSteelTotal()),
                    QualificationCategoryStatView.of(stats.total()), stats.truncated());
        }
    }

    /** 契约的 QualificationMaterialItemList。 */
    record QualificationMaterialItemListView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationMaterialItemView> items) {

        static QualificationMaterialItemListView of(List<MaterialItem> items) {
            return new QualificationMaterialItemListView(items.stream().map(QualificationMaterialItemView::of).toList());
        }
    }

    /** 契约的 QualificationMaterialItemRequest。内容合不合要求的规则在模块里。 */
    record QualificationMaterialItemRequest(
            @NotNull MaterialScope scope,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 500) String checkPoint,
            @NotNull MaterialRequirement requirement,
            @Size(max = 100) String groupName,
            Boolean enabled,
            Integer sortNo,
            Integer rowVersion) {

        MaterialItemDraft toDraft() {
            return new MaterialItemDraft(scope, name, checkPoint, requirement, groupName, enabled, sortNo);
        }
    }

    /** 契约的 QualificationMaterialCheck。 */
    record QualificationMaterialCheckRequest(
            @NotBlank @Size(max = MAX_ID_LENGTH) String materialId,
            @NotNull MaterialVerdict verdict) {
    }

    /** 契约的 QualificationCategoryConclusion。 */
    record QualificationCategoryConclusionRequest(
            @NotBlank @Size(max = 32) String categoryCode,
            @NotNull CategoryDecision decision,
            @Size(max = MAX_LIST) List<@NotBlank @Size(max = MAX_ID_LENGTH) String> productIds) {
    }

    /** 契约的 QualificationBrandLink。 */
    record QualificationBrandLinkRequest(
            @NotBlank @Size(max = MAX_ID_LENGTH) String brandId,
            @NotNull Boolean link) {
    }

    /** 契约的 QualificationCheckResult（请求里的）。 */
    record QualificationCheckResultRequest(
            @NotNull ReviewCheck check,
            @NotNull Boolean satisfied) {
    }

    /** 契约的 QualificationFirstReviewRequest。初审人和时间不在请求里：人取登录态，时间取服务器。 */
    record QualificationFirstReviewRequest(
            @NotNull ReviewResult result,
            @Size(max = MAX_BASIS) String basis,
            @Size(max = MAX_LIST) List<@NotNull @Valid QualificationCheckResultRequest> checks,
            @Size(max = MAX_LIST) List<@NotNull @Valid QualificationMaterialCheckRequest> materials,
            @Size(max = MAX_LIST) List<@NotNull @Valid QualificationCategoryConclusionRequest> categories,
            @Size(max = MAX_LIST) List<@NotNull @Valid QualificationBrandLinkRequest> brands,
            @Size(max = MAX_LIST) List<@NotBlank @Size(max = 200) String> affiliates,
            LocalDate validTo) {

        FirstReviewCommand toCommand() {
            Map<ReviewCheck, Boolean> checked = new EnumMap<>(ReviewCheck.class);
            if (checks != null) {
                checks.forEach(check -> checked.put(check.check(), check.satisfied()));
            }
            return new FirstReviewCommand(result, basis, checked,
                    materials == null ? List.of() : materials.stream().map(material -> new MaterialCheck(
                            idOf(material.materialId(), "materialId"), material.verdict())).toList(),
                    categories == null ? List.of() : categories.stream().map(category -> new CategoryConclusion(
                            category.categoryCode(), category.decision(), idsOf(category.productIds(), "productIds")))
                            .toList(),
                    brands == null ? List.of() : brands.stream().map(brand -> new BrandLink(
                            idOf(brand.brandId(), "brandId"), brand.link())).toList(),
                    affiliates, validTo);
        }
    }

    /** 契约的 QualificationSecondReviewRequest。 */
    record QualificationSecondReviewRequest(
            @NotNull ReviewResult result,
            @Size(max = MAX_BASIS) String basis) {
    }

    /** 契约的 QualificationSuspendRequest：暂停、提出撤销都用它。 */
    record QualificationSuspendRequest(
            @NotNull SuspendReason reason,
            @NotBlank @Size(max = MAX_BASIS) String basis) {
    }

    /** 契约的 QualificationResumeRequest。 */
    record QualificationResumeRequest(
            @NotBlank @Size(max = MAX_BASIS) String basis) {
    }

    /** 契约的 QualificationRevokeDecisionRequest。 */
    record QualificationRevokeDecisionRequest(
            @NotNull Boolean confirm,
            @Size(max = MAX_BASIS) String basis) {
    }
}
