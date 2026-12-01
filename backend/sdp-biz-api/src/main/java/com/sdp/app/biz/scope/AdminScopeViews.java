package com.sdp.app.biz.scope;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.buyer.BuyerType;
import com.sdp.enterprise.scope.CategoryPoolLookup.LowPool;
import com.sdp.enterprise.scope.ScopeChange;
import com.sdp.enterprise.scope.ScopeChangeAction;
import com.sdp.enterprise.scope.ScopeChangeOrigin;
import com.sdp.enterprise.scope.ScopeChangeRecord;
import com.sdp.enterprise.scope.ScopeChangeStatus;
import com.sdp.enterprise.scope.ScopeChangeType;
import com.sdp.enterprise.scope.ScopeChangeViews.BuyerCategory;
import com.sdp.enterprise.scope.ScopeChangeViews.BuyerScope;
import com.sdp.enterprise.scope.ScopeChangeViews.CategoryState;
import com.sdp.enterprise.scope.ScopeChangeViews.CategoryView;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeDetail;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeView;
import com.sdp.enterprise.scope.ScopeChangeViews.FrequentItem;
import com.sdp.enterprise.scope.ScopeChangeViews.FrequentView;
import com.sdp.enterprise.scope.ScopeChangeViews.ImpactPreview;
import com.sdp.enterprise.scope.ScopeChangeViews.LowPoolItem;
import com.sdp.enterprise.scope.ScopeChangeViews.LowPoolView;
import com.sdp.enterprise.scope.ScopeChangeViews.OutOfScopeItem;
import com.sdp.enterprise.scope.ScopeChangeViews.OutOfScopeView;
import com.sdp.enterprise.scope.ScopeChangeViews.Overview;
import com.sdp.enterprise.scope.ScopeChangeViews.SourceKind;
import com.sdp.enterprise.scope.ScopeImpact;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 可见范围管理接口的请求和返回（契约 sdp-biz-api.yaml 里 ScopeChange 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回，“没有来源”的数照样返回 null。
 * 枚举直接用模块里的：模块里加了取值而契约没跟上，契约一致性测试会失败。
 */
final class AdminScopeViews {

    private static final int MAX_CATEGORIES = 30;
    private static final int MAX_CODE_LENGTH = 64;
    private static final int MAX_TEXT_LENGTH = 500;
    private static final int MAX_ID_LENGTH = 19;

    private AdminScopeViews() {
    }

    private static OffsetDateTime time(LocalDateTime value) {
        return value == null ? null : EnterpriseTime.withOffset(value);
    }

    private static String id(Long value) {
        return value == null ? null : Long.toString(value);
    }

    /** 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝。 */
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

    /** 契约的 ScopeChangeImpact。四个数没有来源时是 null，照样返回。 */
    record ScopeChangeImpactView(
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean available,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer poolEnterprises,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer exportFiles,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer scheduledTasks,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer queryPlans) {

        static ScopeChangeImpactView of(ScopeImpact impact) {
            return impact == null ? null : new ScopeChangeImpactView(impact.available(), impact.poolEnterprises(),
                    impact.exportFiles(), impact.scheduledTasks(), impact.queryPlans());
        }
    }

    /** 契约的 ScopeChangeCategory。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ScopeChangeCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> productIds,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> productNames,
            ScopeChangeImpactView impact) {

        static ScopeChangeCategoryView of(CategoryView category) {
            return new ScopeChangeCategoryView(category.categoryCode(), category.categoryName(), category.steel(),
                    category.productIds().stream().map(String::valueOf).toList(), category.productNames(),
                    ScopeChangeImpactView.of(category.impact()));
        }
    }

    /** 契约的 ScopeChangeRecord。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ScopeChangeRecordView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String recordId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeAction action,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeStatus toStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) String operatorName,
            String note,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime createdAt) {

        static ScopeChangeRecordView of(ScopeChangeRecord record) {
            return new ScopeChangeRecordView(Long.toString(record.recordId()), Long.toString(record.changeId()),
                    record.changeNo(), record.buyerName(), record.enterpriseName(), record.action(),
                    record.toStatus(), record.operatorName(), record.note(), time(record.createdAt()));
        }
    }

    /** 契约的 ScopeChangeAdminItem。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ScopeChangeAdminItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeType type,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeOrigin origin,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeCategoryView> categories,
            String reason,
            ScopeChangeImpactView impact,
            LocalDate effectiveDate,
            String applicationId,
            String applicationNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) String submittedByName,
            String reviewerName,
            OffsetDateTime reviewedAt,
            String reviewNote,
            OffsetDateTime executedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean reviewable,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean withdrawable) {

        static ScopeChangeAdminItemView of(ChangeView view) {
            ScopeChange change = view.change();
            return new ScopeChangeAdminItemView(Long.toString(change.changeId()), change.changeNo(), change.type(),
                    change.origin(), change.status(), Long.toString(change.buyerId()), change.buyerName(),
                    Long.toString(change.enterpriseId()), change.enterpriseName(),
                    view.categories().stream().map(ScopeChangeCategoryView::of).toList(), change.reason(),
                    ScopeChangeImpactView.of(view.impact()), change.effectiveDate(), id(change.applicationId()),
                    change.applicationNo(), time(change.submittedAt()), change.submittedByName(),
                    change.reviewerName(), time(change.reviewedAt()), change.reviewNote(), time(change.executedAt()),
                    view.reviewable(), view.withdrawable());
        }
    }

    /** 契约的 ScopeChangeAdminPage。 */
    record ScopeChangeAdminPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeAdminItemView> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static ScopeChangeAdminPageView of(KeysetPage<ChangeView> page) {
            return new ScopeChangeAdminPageView(page.items().stream().map(ScopeChangeAdminItemView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 ScopeChangeAdminDetail：列表里的那些，加上这张变更单的操作记录（早的在前）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ScopeChangeAdminDetailView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeType type,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeOrigin origin,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeCategoryView> categories,
            String reason,
            ScopeChangeImpactView impact,
            LocalDate effectiveDate,
            String applicationId,
            String applicationNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) String submittedByName,
            String reviewerName,
            OffsetDateTime reviewedAt,
            String reviewNote,
            OffsetDateTime executedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean reviewable,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean withdrawable,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeRecordView> records) {

        static ScopeChangeAdminDetailView of(ChangeDetail detail) {
            ScopeChangeAdminItemView item = ScopeChangeAdminItemView.of(detail.view());
            return new ScopeChangeAdminDetailView(item.changeId(), item.changeNo(), item.type(), item.origin(),
                    item.status(), item.buyerId(), item.buyerName(), item.enterpriseId(), item.enterpriseName(),
                    item.categories(), item.reason(), item.impact(), item.effectiveDate(), item.applicationId(),
                    item.applicationNo(), item.submittedAt(), item.submittedByName(), item.reviewerName(),
                    item.reviewedAt(), item.reviewNote(), item.executedAt(), item.reviewable(), item.withdrawable(),
                    detail.records().stream().map(ScopeChangeRecordView::of).toList());
        }
    }

    /** 契约的 ScopeChangeRecordPage。 */
    record ScopeChangeRecordPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeRecordView> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static ScopeChangeRecordPageView of(KeysetPage<ScopeChangeRecord> page) {
            return new ScopeChangeRecordPageView(page.items().stream().map(ScopeChangeRecordView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 ScopeChangeImpactPreview。 */
    record ScopeChangeImpactPreviewView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeCategoryView> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeImpactView total) {

        static ScopeChangeImpactPreviewView of(ImpactPreview preview) {
            return new ScopeChangeImpactPreviewView(
                    preview.categories().stream().map(ScopeChangeCategoryView::of).toList(),
                    ScopeChangeImpactView.of(preview.total()));
        }
    }

    /** 契约的 ScopeChangeReducePreviewRequest。 */
    record ScopeChangeReducePreviewRequest(
            @NotEmpty @Size(max = MAX_CATEGORIES)
            List<@NotBlank @Size(max = MAX_CODE_LENGTH) String> categoryCodes) {
    }

    /**
     * 契约的 ScopeChangeAdminReduceRequest。被操作的企业在地址里，发起人、时间取登录态和服务器。
     * 原因这个字段必须带；带了而是空白的由模块按“没有写原因”拒绝。
     */
    record ScopeChangeAdminReduceRequest(
            @NotEmpty @Size(max = MAX_CATEGORIES)
            List<@NotBlank @Size(max = MAX_CODE_LENGTH) String> categoryCodes,
            @NotNull @Size(max = MAX_TEXT_LENGTH) String reason,
            @NotNull LocalDate effectiveDate,
            @NotNull Boolean impactConfirmed) {
    }

    /** 契约的 ScopeChangeReviewRequest。 */
    record ScopeChangeReviewRequest(
            @NotNull Boolean approve,
            LocalDate effectiveDate,
            @Size(max = MAX_TEXT_LENGTH) String note) {
    }

    /** 契约的 ScopeChangeOverview。 */
    record ScopeChangeOverviewView(
            @Schema(requiredMode = RequiredMode.REQUIRED) int pendingQualification,
            @Schema(requiredMode = RequiredMode.REQUIRED) int pendingReview,
            @Schema(requiredMode = RequiredMode.REQUIRED) int pendingEffective,
            @Schema(requiredMode = RequiredMode.REQUIRED) int outOfScopeRequests,
            @Schema(requiredMode = RequiredMode.REQUIRED) int outOfScopeEnterprises,
            @Schema(requiredMode = RequiredMode.REQUIRED) int frequentChangeEnterprises,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean lowPoolAvailable,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer lowPoolBuyers) {

        static ScopeChangeOverviewView of(Overview overview) {
            return new ScopeChangeOverviewView(clamp(overview.pendingQualification()),
                    clamp(overview.pendingReview()), clamp(overview.pendingEffective()),
                    clamp(overview.outOfScopeRequests()), clamp(overview.outOfScopeEnterprises()),
                    overview.frequentChangeEnterprises(), overview.lowPoolAvailable(), overview.lowPoolBuyers());
        }
    }

    /** 接口上的数是 32 位的；真的大到装不下时给最大值，不让它翻成负数。 */
    private static int clamp(long value) {
        return (int) Math.min(value, Integer.MAX_VALUE);
    }

    /** 契约的 ScopeChangeBuyerCategory。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ScopeChangeBuyerCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceEnterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceEnterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) SourceKind sourceKind,
            String applicationNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> productIds,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> productNames,
            LocalDate validFrom,
            LocalDate validTo,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryState state,
            String pendingChangeId,
            LocalDate pendingEffectiveDate,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"})
            @JsonInclude(JsonInclude.Include.ALWAYS) Integer categoryPool) {

        static ScopeChangeBuyerCategoryView of(BuyerCategory category) {
            return new ScopeChangeBuyerCategoryView(category.categoryCode(), category.categoryName(),
                    category.steel(), Long.toString(category.sourceEnterpriseId()), category.sourceEnterpriseName(),
                    category.sourceKind(), category.applicationNo(),
                    category.productIds().stream().map(String::valueOf).toList(), category.productNames(),
                    category.validFrom(), category.validTo(), category.state(), id(category.pendingChangeId()),
                    category.pendingEffectiveDate(), category.categoryPool());
        }
    }

    /** 契约的 ScopeChangeBuyerScope。 */
    record ScopeChangeBuyerScopeView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) BuyerType buyerType,
            @Schema(requiredMode = RequiredMode.REQUIRED) int memberCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeBuyerCategoryView> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer poolEnterprises,
            @Schema(requiredMode = RequiredMode.REQUIRED) int pendingChanges) {

        static ScopeChangeBuyerScopeView of(BuyerScope scope) {
            return new ScopeChangeBuyerScopeView(Long.toString(scope.buyerId()), scope.buyerName(),
                    scope.group() ? BuyerType.GROUP : BuyerType.SINGLE, scope.memberCount(),
                    scope.categories().stream().map(ScopeChangeBuyerCategoryView::of).toList(),
                    scope.poolEnterprises(), scope.pendingChanges());
        }
    }

    /** 契约的 ScopeChangeBuyerPage。 */
    record ScopeChangeBuyerPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeBuyerScopeView> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static ScopeChangeBuyerPageView of(KeysetPage<BuyerScope> page) {
            return new ScopeChangeBuyerPageView(page.items().stream().map(ScopeChangeBuyerScopeView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 ScopeChangeOutOfScopeItem。 */
    record ScopeChangeOutOfScopeItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String account,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String entry,
            @Schema(requiredMode = RequiredMode.REQUIRED) int count,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime lastAt) {

        static ScopeChangeOutOfScopeItemView of(OutOfScopeItem item) {
            return new ScopeChangeOutOfScopeItemView(Long.toString(item.enterpriseId()), item.enterpriseName(),
                    item.account(), item.categoryCode(), item.categoryName(), item.entry(), clamp(item.count()),
                    time(item.lastAt()));
        }
    }

    /** 契约的 ScopeChangeOutOfScope。 */
    record ScopeChangeOutOfScopeView(
            @Schema(requiredMode = RequiredMode.REQUIRED) int windowDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeOutOfScopeItemView> items) {

        static ScopeChangeOutOfScopeView of(OutOfScopeView view) {
            return new ScopeChangeOutOfScopeView(view.windowDays(),
                    view.items().stream().map(ScopeChangeOutOfScopeItemView::of).toList());
        }
    }

    /** 契约的 ScopeChangeFrequentStep。 */
    record ScopeChangeFrequentStepView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeType type,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate executedOn) {

        /** 哪天执行的：按生效日算（窗口也是按它算的）；执行晚了一拍的也算在生效日那天。 */
        static ScopeChangeFrequentStepView of(ScopeChange change) {
            return new ScopeChangeFrequentStepView(change.changeNo(), change.type(), change.effectiveDate());
        }
    }

    /** 契约的 ScopeChangeFrequentItem。 */
    record ScopeChangeFrequentItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeFrequentStepView> steps,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer exportFiles) {

        static ScopeChangeFrequentItemView of(FrequentItem item) {
            return new ScopeChangeFrequentItemView(Long.toString(item.enterpriseId()), item.enterpriseName(),
                    item.categoryCode(), item.categoryName(),
                    item.steps().stream().map(ScopeChangeFrequentStepView::of).toList(), item.exportFiles());
        }
    }

    /** 契约的 ScopeChangeFrequent。 */
    record ScopeChangeFrequentView(
            @Schema(requiredMode = RequiredMode.REQUIRED) int windowDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) int threshold,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeFrequentItemView> items) {

        static ScopeChangeFrequentView of(FrequentView view) {
            return new ScopeChangeFrequentView(view.windowDays(), view.threshold(),
                    view.items().stream().map(ScopeChangeFrequentItemView::of).toList());
        }
    }

    /** 契约的 ScopeChangeLowPoolItem。 */
    record ScopeChangeLowPoolItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) int poolEnterprises,
            @Schema(requiredMode = RequiredMode.REQUIRED) int categoryPool,
            @Schema(requiredMode = RequiredMode.REQUIRED) int shortfall,
            @Schema(requiredMode = RequiredMode.REQUIRED) int directoryCandidates) {

        static ScopeChangeLowPoolItemView of(LowPoolItem item) {
            LowPool pool = item.pool();
            return new ScopeChangeLowPoolItemView(Long.toString(pool.buyerId()), pool.buyerName(),
                    pool.categoryCode(), item.categoryName(), pool.poolEnterprises(), pool.categoryPool(),
                    pool.shortfall(), pool.directoryCandidates());
        }
    }

    /** 契约的 ScopeChangeLowPool。 */
    record ScopeChangeLowPoolView(
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean available,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeLowPoolItemView> items) {

        static ScopeChangeLowPoolView of(LowPoolView view) {
            return new ScopeChangeLowPoolView(view.available(),
                    view.items().stream().map(ScopeChangeLowPoolItemView::of).toList());
        }
    }
}
