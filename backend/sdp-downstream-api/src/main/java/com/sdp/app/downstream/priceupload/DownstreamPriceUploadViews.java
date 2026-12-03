package com.sdp.app.downstream.priceupload;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.access.AccessTime;
import com.sdp.access.price.PriceDefaults;
import com.sdp.access.price.PricePurgeRequest;
import com.sdp.access.price.PriceScope;
import com.sdp.access.price.PriceUploadChange;
import com.sdp.access.price.PriceUploadService.CloseResult;
import com.sdp.access.price.PriceUploadService.View;
import com.sdp.access.price.PriceUploadSetting;
import com.sdp.access.price.PriceUploadStatus;
import com.sdp.common.paging.KeysetPage;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 下游经销端“价格上传”的接口收的和返回的内容（契约里 PriceUpload、PricePurge 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。状态、清除范围、清除状态、变更类型、价格条件、计重方式
 * 直接用模块里的枚举：模块里加了取值而契约没跟上，契约一致性测试会失败。操作人只给姓名，不给用户标识。
 * 返回里没有任何价格数据，也没有清了多少行。
 */
final class DownstreamPriceUploadViews {

    private DownstreamPriceUploadViews() {
    }

    /** 契约的 PriceUploadUsage：页面选的披露用途。 */
    enum Usage {
        SHARE(PriceUploadStatus.ON_SHARE),
        SELF(PriceUploadStatus.ON_SELF);

        private final PriceUploadStatus status;

        Usage(PriceUploadStatus status) {
            this.status = status;
        }

        PriceUploadStatus status() {
            return status;
        }

        static Usage of(PriceUploadStatus status) {
            return switch (status) {
                case ON_SHARE -> SHARE;
                case ON_SELF -> SELF;
                case OFF -> null;
            };
        }
    }

    /**
     * 契约的 PriceUploadScope。四个数组都要写（不限写空数组）；个数、每个取值的写法由模块核对（3975），
     * 这里只挡住大得离谱的请求。
     */
    record ScopeBody(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Size(max = PriceScope.MAX_CATEGORIES)
            List<@NotNull @Size(max = PriceScope.MAX_VALUE_LENGTH) String> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Size(max = PriceScope.MAX_VALUES)
            List<@NotNull @Size(max = PriceScope.MAX_VALUE_LENGTH) String> products,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Size(max = PriceScope.MAX_VALUES)
            List<@NotNull @Size(max = PriceScope.MAX_VALUE_LENGTH) String> mills,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Size(max = PriceScope.MAX_VALUES)
            List<@NotNull @Size(max = PriceScope.MAX_VALUE_LENGTH) String> warehouses) {

        static ScopeBody of(PriceScope scope) {
            return new ScopeBody(scope.categories(), scope.products(), scope.mills(), scope.warehouses());
        }

        PriceScope toScope() {
            return PriceScope.normalized(categories, products, mills, warehouses);
        }
    }

    /** 契约的 PriceUploadDefaults。 */
    record DefaultsBody(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Boolean taxIncluded,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull PriceDefaults.Term priceTerm,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull PriceDefaults.WeightMode weightMode) {

        static DefaultsBody of(PriceDefaults defaults) {
            return new DefaultsBody(defaults.taxIncluded(), defaults.term(), defaults.weightMode());
        }

        PriceDefaults toDefaults() {
            return new PriceDefaults(taxIncluded, priceTerm, weightMode);
        }
    }

    /** 契约的 PriceUploadView。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SettingView(
            @Schema(requiredMode = RequiredMode.REQUIRED) PriceUploadStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean enabled,
            Usage usage,
            @Schema(requiredMode = RequiredMode.REQUIRED) ScopeBody scope,
            @Schema(requiredMode = RequiredMode.REQUIRED) DefaultsBody defaults,
            OffsetDateTime termsConfirmedAt,
            OffsetDateTime openedAt,
            String openedByName,
            OffsetDateTime closedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean applicable,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean selfUsageAvailable,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canOperate) {

        static SettingView of(View view) {
            PriceUploadSetting setting = view.setting();
            return new SettingView(setting.status(), setting.status().enabled(), Usage.of(setting.status()),
                    ScopeBody.of(setting.scope()), DefaultsBody.of(setting.defaults()),
                    AccessTime.offset(setting.termsConfirmedAt()), AccessTime.offset(setting.openedAt()),
                    setting.openedByName(), AccessTime.offset(setting.closedAt()), view.applicable(),
                    view.selfUsageAvailable(), view.canOperate());
        }
    }

    /** 契约的 PriceUploadOpenRequest。条款没有确认由模块拒绝（3972），这里只要求写了这一项。 */
    record OpenRequest(@NotNull Boolean termsConfirmed, @NotNull Usage usage, @Valid ScopeBody scope,
            @Valid DefaultsBody defaults) {
    }

    /** 契约的 PriceUploadCloseRequest。 */
    record CloseRequest(Boolean purgeUploaded) {
    }

    /** 契约的 PriceUploadUsageRequest。 */
    record UsageRequest(@NotNull Usage usage) {
    }

    /** 契约的 PricePurgeSubmitRequest。范围和日期配不配由模块核对（3978）。 */
    record PurgeSubmitRequest(@NotNull PricePurgeRequest.Range range, LocalDate beforeDate) {
    }

    /** 契约的 PricePurge。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record PurgeView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String requestId,
            @Schema(requiredMode = RequiredMode.REQUIRED) PricePurgeRequest.Range range,
            LocalDate beforeDate,
            @Schema(requiredMode = RequiredMode.REQUIRED) PricePurgeRequest.Status status,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime requestedAt,
            String requestedByName,
            OffsetDateTime dispatchedAt,
            OffsetDateTime completedAt) {

        static PurgeView of(PricePurgeRequest request) {
            return new PurgeView(String.valueOf(request.requestId()), request.range(), request.beforeDate(),
                    request.status(), AccessTime.offset(request.requestedAt()), request.requestedByName(),
                    AccessTime.offset(request.dispatchedAt()), AccessTime.offset(request.completedAt()));
        }
    }

    /** 契约的 PricePurgePage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record PurgePageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<PurgeView> items,
            String nextCursor) {

        static PurgePageView of(KeysetPage<PricePurgeRequest> page) {
            return new PurgePageView(page.items().stream().map(PurgeView::of).toList(), page.nextCursor());
        }
    }

    /** 契约的 PriceUploadCloseResult。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CloseView(
            @Schema(requiredMode = RequiredMode.REQUIRED) SettingView setting,
            PurgeView purge) {

        static CloseView of(CloseResult result) {
            return new CloseView(SettingView.of(result.view()),
                    result.purge() == null ? null : PurgeView.of(result.purge().request()));
        }
    }

    /** 契约的 PriceUploadChange。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ChangeView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) PriceUploadChange.Type type,
            @Schema(requiredMode = RequiredMode.REQUIRED) String summary,
            ScopeBody scope,
            DefaultsBody defaults,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime changedAt,
            String operatorName) {

        static ChangeView of(PriceUploadChange change) {
            return new ChangeView(String.valueOf(change.changeId()), change.type(), change.summary(),
                    change.scope().map(ScopeBody::of).orElse(null),
                    change.defaults().map(DefaultsBody::of).orElse(null), AccessTime.offset(change.createdAt()),
                    change.changedByName());
        }
    }

    /** 契约的 PriceUploadChangePage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ChangePageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ChangeView> items,
            String nextCursor) {

        static ChangePageView of(KeysetPage<PriceUploadChange> page) {
            return new ChangePageView(page.items().stream().map(ChangeView::of).toList(), page.nextCursor());
        }
    }
}
