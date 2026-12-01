package com.sdp.app.upstream.scope;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.scope.ScopeChange;
import com.sdp.enterprise.scope.ScopeChangeOrigin;
import com.sdp.enterprise.scope.ScopeChangeStatus;
import com.sdp.enterprise.scope.ScopeChangeType;
import com.sdp.enterprise.scope.ScopeChangeViews.AddCategory;
import com.sdp.enterprise.scope.ScopeChangeViews.AddMaterial;
import com.sdp.enterprise.scope.ScopeChangeViews.CategoryView;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeView;
import com.sdp.enterprise.scope.ScopeChangeViews.ImpactPreview;
import com.sdp.enterprise.scope.ScopeImpact;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 资格品类变更接口的请求和返回（契约 sdp-upstream-api.yaml 里 ScopeChange 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。给企业看的内容里没有复核人的姓名、
 * 购买主体这些运营侧的内容；运营发起的变更单不带发起人的姓名。枚举直接用模块里的：模块里加了取值而契约没跟上，
 * 契约一致性测试会失败。
 */
final class UpstreamScopeChangeViews {

    static final int MAX_CATEGORIES = 30;
    private static final int MAX_PRODUCTS = 60;
    private static final int MAX_MATERIALS = 100;
    private static final int MAX_CODE_LENGTH = 64;
    private static final int MAX_REASON_LENGTH = 500;
    private static final int MAX_ID_LENGTH = 19;

    private UpstreamScopeChangeViews() {
    }

    private static OffsetDateTime time(LocalDateTime value) {
        return value == null ? null : EnterpriseTime.withOffset(value);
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

    /** 契约的 ScopeChangeView。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ScopeChangeItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeType type,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeOrigin origin,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeChangeStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeCategoryView> categories,
            String reason,
            ScopeChangeImpactView impact,
            LocalDate effectiveDate,
            String applicationNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
            String submittedByName,
            OffsetDateTime reviewedAt,
            String reviewNote,
            OffsetDateTime executedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean withdrawable) {

        static ScopeChangeItemView of(ChangeView view) {
            ScopeChange change = view.change();
            return new ScopeChangeItemView(Long.toString(change.changeId()), change.changeNo(), change.type(),
                    change.origin(), change.status(),
                    view.categories().stream().map(ScopeChangeCategoryView::of).toList(), change.reason(),
                    ScopeChangeImpactView.of(view.impact()), change.effectiveDate(), change.applicationNo(),
                    time(change.submittedAt()),
                    change.origin() == ScopeChangeOrigin.MILL ? change.submittedByName() : null,
                    time(change.reviewedAt()), change.reviewNote(), time(change.executedAt()), view.withdrawable());
        }
    }

    /** 契约的 ScopeChangeMine。 */
    record ScopeChangeMineView(@Schema(requiredMode = RequiredMode.REQUIRED) List<ScopeChangeItemView> items) {

        static ScopeChangeMineView of(List<ChangeView> views) {
            return new ScopeChangeMineView(views.stream().map(ScopeChangeItemView::of).toList());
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

    /** 契约的 ScopeChangeReduceRequest。企业、提交人、时间不在请求里：都取登录态和服务器。 */
    record ScopeChangeReduceRequest(
            @NotEmpty @Size(max = MAX_CATEGORIES)
            List<@NotBlank @Size(max = MAX_CODE_LENGTH) String> categoryCodes,
            @Size(max = MAX_REASON_LENGTH) String reason,
            @NotNull Boolean impactConfirmed) {
    }

    /** 契约的 ScopeChangeAddCategory。 */
    record ScopeChangeAddCategoryRequest(
            @NotBlank @Size(max = MAX_CODE_LENGTH) String categoryCode,
            @NotEmpty @Size(max = MAX_PRODUCTS)
            List<@NotBlank @Size(max = MAX_ID_LENGTH) String> productIds) {
    }

    /** 契约的 ScopeChangeAddMaterial。 */
    record ScopeChangeAddMaterialRequest(
            @NotBlank @Size(max = MAX_ID_LENGTH) String materialId,
            @NotBlank @Size(max = MAX_ID_LENGTH) String itemId,
            @NotBlank @Size(max = MAX_CODE_LENGTH) String categoryCode) {
    }

    /** 契约的 ScopeChangeAddRequest。 */
    record ScopeChangeAddRequest(
            @NotEmpty @Size(max = MAX_CATEGORIES) List<@NotNull @Valid ScopeChangeAddCategoryRequest> categories,
            @NotNull @Size(max = MAX_MATERIALS) List<@NotNull @Valid ScopeChangeAddMaterialRequest> materials,
            @Size(max = MAX_REASON_LENGTH) String reason,
            @NotNull Boolean committed) {

        List<AddCategory> toCategories() {
            return categories.stream().map(category -> new AddCategory(category.categoryCode(),
                    category.productIds().stream().map(id -> idOf(id, "productIds")).toList())).toList();
        }

        List<AddMaterial> toMaterials() {
            return materials.stream().map(material -> new AddMaterial(idOf(material.materialId(), "materialId"),
                    idOf(material.itemId(), "itemId"), material.categoryCode())).toList();
        }
    }
}
