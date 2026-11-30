package com.sdp.app.biz.listing;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.listing.CategoryShare;
import com.sdp.enterprise.listing.CheckStatus;
import com.sdp.enterprise.listing.DeclarationCheck;
import com.sdp.enterprise.listing.DeclarationCheckService;
import com.sdp.enterprise.listing.DelistReason;
import com.sdp.enterprise.listing.ExplainOutcome;
import com.sdp.enterprise.listing.Listing;
import com.sdp.enterprise.listing.ListingActor;
import com.sdp.enterprise.listing.ListingChange;
import com.sdp.enterprise.listing.ListingChangeType;
import com.sdp.enterprise.listing.ListingCoverage;
import com.sdp.enterprise.listing.ListingMode;
import com.sdp.enterprise.listing.ListingProfile;
import com.sdp.enterprise.listing.ListingReviewService;
import com.sdp.enterprise.listing.ListingStatus;
import com.sdp.enterprise.listing.ListingView;
import com.sdp.enterprise.listing.NonSteelBand;
import com.sdp.enterprise.listing.ProfileState;
import com.sdp.enterprise.listing.RemindChannel;
import com.sdp.enterprise.listing.ReviewConclusion;
import com.sdp.enterprise.listing.SteelScaleBand;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 平台运营后台上架审核、申报核对接口的请求和返回（契约里 Listing 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。画像、名单、变更记录的结构和下游经销端的一样
 * （两个应用互不依赖，所以各有一份）；运营看的变更记录里操作人的姓名都显示。匿名编号只给序号部分，实名和编号的对应
 * 只在这个后台里看得到。枚举直接用模块里的：模块里加了取值而契约没跟上，契约一致性测试会失败。
 */
final class AdminListingViews {

    private AdminListingViews() {
    }

    private static OffsetDateTime time(LocalDateTime value) {
        return value == null ? null : EnterpriseTime.withOffset(value);
    }

    private static String nameOr(String name, long enterpriseId) {
        return name == null ? "企业" + enterpriseId : name;
    }

    /** 契约的 ListingCategory。 */
    record ListingCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean main) {
    }

    /** 契约的 ListingRetiringCategory。 */
    record ListingRetiringCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime effectiveTo) {
    }

    /** 契约的 ListingNonSteelBand。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingNonSteelBandView(
            @Schema(requiredMode = RequiredMode.REQUIRED) int lowerWan,
            Integer upperWan,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean current) {

        static ListingNonSteelBandView of(NonSteelBand band, boolean current) {
            return band == null ? null
                    : new ListingNonSteelBandView(band.lowerWan(), band.upperWan(), band.label(), current);
        }
    }

    /** 契约的 ListingRegion。 */
    record ListingRegionView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String provinceCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String provinceName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String cityCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String cityName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String area) {
    }

    /** 契约的 ListingBrand。 */
    record ListingBrandView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String brandCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name) {
    }

    /** 契约的 ListingProfile。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingProfileView(
            @Schema(requiredMode = RequiredMode.REQUIRED) int version,
            @Schema(requiredMode = RequiredMode.REQUIRED) ProfileState state,
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingRegionView region,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingCategoryView> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingBrandView> brands,
            SteelScaleBand steelScaleBand,
            ListingNonSteelBandView nonSteelScaleBand,
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingCoverage coverage,
            Boolean providesPrice,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime confirmedAt) {

        static ListingProfileView of(ListingView.ProfileView view) {
            if (view == null) {
                return null;
            }
            ListingProfile profile = view.profile();
            ListingView.RegionView region = view.region();
            return new ListingProfileView(profile.version(), profile.state(),
                    new ListingRegionView(region.provinceCode(), region.provinceName(), region.cityCode(),
                            region.cityName(), region.area()),
                    view.categories().stream().map(category -> new ListingCategoryView(category.categoryCode(),
                            category.name(), category.steel(), category.main())).toList(),
                    view.brands().stream().map(brand -> new ListingBrandView(brand.brandCode(), brand.name()))
                            .toList(),
                    profile.steelScaleBand(),
                    ListingNonSteelBandView.of(view.nonSteelBand(), view.nonSteelBandCurrent()), profile.coverage(),
                    profile.providesPrice(), time(profile.confirmedAt()));
        }
    }

    /** 契约的 ListingTarget。 */
    record ListingTargetView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name) {
    }

    /** 契约的 ListingChange。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingChangeView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingChangeType changeType,
            @Schema(requiredMode = RequiredMode.REQUIRED) String summary,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime occurredAt,
            OffsetDateTime effectiveAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingActor actorType,
            String actorName) {

        static ListingChangeView of(ListingChange change) {
            return new ListingChangeView(Long.toString(change.changeId()), change.type(), change.summary(),
                    time(change.occurredAt()), time(change.effectiveAt()), change.actorType(), change.actorName());
        }
    }

    /** 契约的 ListingChangePage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingChangePageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingChangeView> items,
            String nextCursor) {

        static ListingChangePageView of(KeysetPage<ListingChange> page) {
            return new ListingChangePageView(page.items().stream().map(ListingChangeView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 ListingAdminItem：列表里的一家企业。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingAdminItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingMode mode,
            ListingMode requestedMode,
            ListingRegionView region,
            String mainCategoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime statusChangedAt,
            OffsetDateTime appliedAt) {

        static ListingAdminItemView of(ListingReviewService.Item item) {
            Listing listing = item.listing();
            ListingView.ProfileView profile = item.profile();
            ListingRegionView region = null;
            String mainCategoryName = null;
            if (profile != null) {
                ListingView.RegionView found = profile.region();
                region = new ListingRegionView(found.provinceCode(), found.provinceName(), found.cityCode(),
                        found.cityName(), found.area());
                mainCategoryName = profile.categories().stream().filter(ListingView.CategoryView::main)
                        .map(ListingView.CategoryView::name).findFirst().orElse(null);
            }
            return new ListingAdminItemView(Long.toString(listing.enterpriseId()),
                    nameOr(item.enterpriseName(), listing.enterpriseId()), listing.status(), listing.mode(),
                    listing.requestedMode(), region, mainCategoryName, time(listing.statusChangedAt()),
                    time(listing.appliedAt()));
        }
    }

    /** 契约的 ListingAdminPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingAdminPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingAdminItemView> items,
            String nextCursor) {

        static ListingAdminPageView of(KeysetPage<ListingReviewService.Item> page) {
            return new ListingAdminPageView(page.items().stream().map(ListingAdminItemView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 ListingAdminDetail。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingAdminDetailView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingMode mode,
            ListingMode requestedMode,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime statusChangedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canReview,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canDelist,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingTargetView> targets,
            ListingProfileView profile,
            ListingProfileView pendingProfile,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingRetiringCategoryView> retiringCategories,
            OffsetDateTime appliedAt,
            OffsetDateTime reviewedAt,
            String reviewNote,
            OffsetDateTime listedAt,
            OffsetDateTime delistedAt,
            DelistReason delistReason,
            String delistNote) {

        static ListingAdminDetailView of(ListingReviewService.Detail detail) {
            ListingView view = detail.view();
            Listing listing = view.listing();
            return new ListingAdminDetailView(Long.toString(listing.enterpriseId()),
                    nameOr(detail.enterpriseName(), listing.enterpriseId()), listing.status(), listing.mode(),
                    listing.requestedMode(), time(listing.statusChangedAt()), detail.canReview(), detail.canDelist(),
                    view.targets().stream()
                            .map(buyer -> new ListingTargetView(Long.toString(buyer.buyerId()), buyer.name())).toList(),
                    ListingProfileView.of(view.profile()), ListingProfileView.of(view.pendingProfile()),
                    view.retiring().stream().map(retiring -> new ListingRetiringCategoryView(retiring.categoryCode(),
                            retiring.name(), time(retiring.effectiveTo()))).toList(),
                    time(listing.appliedAt()), time(listing.reviewedAt()), listing.reviewNote(),
                    time(listing.listedAt()), time(listing.delistedAt()), listing.delistReason(),
                    listing.delistNote());
        }
    }

    /** 契约的 ListingReviewRequest。不通过没有写原因由模块报 3782。 */
    record ListingReviewRequest(
            @NotNull ReviewConclusion conclusion,
            @Size(max = 500) String note) {
    }

    /** 契约的 ListingDelistRequest。 */
    record ListingDelistRequest(
            @NotNull @Size(max = 500) String reason) {
    }

    /** 契约的 ListingAnonymousCode。 */
    record ListingAnonymousCodeView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String code) {
    }

    /** 契约的 ListingAnonymousCodePage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingAnonymousCodePageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingAnonymousCodeView> items,
            String nextCursor) {

        static ListingAnonymousCodePageView of(KeysetPage<ListingReviewService.CodeItem> page) {
            return new ListingAnonymousCodePageView(page.items().stream().map(item -> new ListingAnonymousCodeView(
                    Long.toString(item.buyerId()), item.buyerName() == null ? "购买主体" + item.buyerId()
                            : item.buyerName(), item.codeSuffix())).toList(), page.nextCursor());
        }
    }

    /** 契约的 ListingCheckCategory。 */
    record ListingCheckCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean noData) {
    }

    /** 契约的 ListingCheckShare。 */
    record ListingCheckShareView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) BigDecimal sharePercent,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean declared) {
    }

    /** 契约的 ListingCheck：一家企业的申报核对结果和跟进情况。 */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    record ListingCheckView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            String cityName,
            @Schema(requiredMode = RequiredMode.REQUIRED) int months,
            @Schema(requiredMode = RequiredMode.REQUIRED) @JsonInclude(JsonInclude.Include.ALWAYS)
            List<ListingCheckCategoryView> declared,
            @Schema(requiredMode = RequiredMode.REQUIRED) @JsonInclude(JsonInclude.Include.ALWAYS)
            List<ListingCheckShareView> distribution,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean undeclaredUploaded,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean declaredNoData,
            @Schema(requiredMode = RequiredMode.REQUIRED) CheckStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) int remindCount,
            OffsetDateTime lastRemindedAt,
            List<RemindChannel> lastRemindChannels,
            String note,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime checkedAt) {

        static ListingCheckView of(DeclarationCheckService.Item item) {
            DeclarationCheck check = item.check();
            Map<String, String> names = item.categoryNames();
            return new ListingCheckView(Long.toString(check.enterpriseId()),
                    nameOr(item.enterpriseName(), check.enterpriseId()), item.cityName(), check.months(),
                    check.declaredCodes().stream().map(code -> new ListingCheckCategoryView(code,
                            names.getOrDefault(code, code), check.noDataCodes().contains(code))).toList(),
                    check.distribution().stream().map(share -> shareOf(share, names, check)).toList(),
                    check.undeclaredUploaded(), check.declaredNoData(), check.status(), check.remindCount(),
                    time(check.lastRemindedAt()), check.lastRemindChannels(), check.note(), time(check.checkedAt()));
        }

        private static ListingCheckShareView shareOf(CategoryShare share, Map<String, String> names,
                DeclarationCheck check) {
            return new ListingCheckShareView(share.categoryCode(),
                    names.getOrDefault(share.categoryCode(), share.categoryCode()), share.percent(),
                    check.declaredCodes().contains(share.categoryCode()));
        }
    }

    /** 契约的 ListingCheckPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingCheckPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingCheckView> items,
            String nextCursor) {

        static ListingCheckPageView of(KeysetPage<DeclarationCheckService.Item> page) {
            return new ListingCheckPageView(page.items().stream().map(ListingCheckView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 ListingRemindRequest。提醒方式至少一种，可以多选。 */
    record ListingRemindRequest(
            @NotEmpty @Size(max = 3) List<@NotNull RemindChannel> channels,
            @Size(max = 500) String message) {
    }

    /** 契约的 ListingExplainRequest。 */
    record ListingExplainRequest(
            @NotNull ExplainOutcome outcome,
            @NotNull @Size(max = 500) String note) {
    }
}
