package com.sdp.app.downstream.listing;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.listing.DelistReason;
import com.sdp.enterprise.listing.Listing;
import com.sdp.enterprise.listing.ListingActor;
import com.sdp.enterprise.listing.ListingAreas;
import com.sdp.enterprise.listing.ListingChange;
import com.sdp.enterprise.listing.ListingChangeType;
import com.sdp.enterprise.listing.ListingCoverage;
import com.sdp.enterprise.listing.ListingMode;
import com.sdp.enterprise.listing.ListingProfile;
import com.sdp.enterprise.listing.ListingRegionLookup.Level;
import com.sdp.enterprise.listing.ListingRegionLookup.RegionFacts;
import com.sdp.enterprise.listing.ListingRules;
import com.sdp.enterprise.listing.ListingService;
import com.sdp.enterprise.listing.ListingStatus;
import com.sdp.enterprise.listing.ListingView;
import com.sdp.enterprise.listing.NonSteelBand;
import com.sdp.enterprise.listing.ProfileState;
import com.sdp.enterprise.listing.ProfileSubmission;
import com.sdp.enterprise.listing.SteelScaleBand;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 下游经销端上架接口的请求和返回（契约里 Listing 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。给企业看的内容里没有审核人，
 * 变更记录里运营人员不显示姓名，匿名编号只有打码以后的样子。枚举直接用模块里的：
 * 模块里加了取值而契约没跟上，契约一致性测试会失败。
 */
final class DownstreamListingViews {

    /** 请求里的名单最多收多少个标识；超过名单上限的由模块报 3775，这里只是不让请求体无限大。 */
    private static final int MAX_TARGET_INPUT = 1000;

    private DownstreamListingViews() {
    }

    private static OffsetDateTime time(LocalDateTime value) {
        return value == null ? null : EnterpriseTime.withOffset(value);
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

    /** 契约的 ListingMine：本企业的上架情况。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingMineView(
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingMode mode,
            ListingMode requestedMode,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canApply,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canChange,
            String anonymousCode,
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

        static ListingMineView of(ListingView view, boolean canApply) {
            Listing listing = view.listing();
            return new ListingMineView(listing.status(), listing.mode(), listing.requestedMode(), canApply,
                    listing.listed(), view.anonymousMask(),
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

    /** 契约的 ListingCategoryOption。 */
    record ListingCategoryOptionView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel) {
    }

    /** 契约的 ListingSteelScaleBandOption。 */
    record ListingSteelScaleBandOptionView(
            @Schema(requiredMode = RequiredMode.REQUIRED) SteelScaleBand band,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label) {
    }

    /** 契约的 ListingCoverageOption。 */
    record ListingCoverageOptionView(
            @Schema(requiredMode = RequiredMode.REQUIRED) ListingCoverage coverage,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label) {
    }

    /** 契约的 ListingOptions。 */
    record ListingOptionsView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingCategoryOptionView> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingSteelScaleBandOptionView> steelScaleBands,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingNonSteelBandView> nonSteelScaleBands,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingCoverageOptionView> coverages,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingBrandView> brands,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxTargets) {

        static ListingOptionsView of(ListingService.Options options) {
            return new ListingOptionsView(
                    options.categories().stream().map(category -> new ListingCategoryOptionView(
                            category.categoryCode(), category.name(), category.steel())).toList(),
                    Arrays.stream(SteelScaleBand.values())
                            .map(band -> new ListingSteelScaleBandOptionView(band, band.label())).toList(),
                    options.bands().stream().map(band -> ListingNonSteelBandView.of(band, true)).toList(),
                    Arrays.stream(ListingCoverage.values())
                            .map(coverage -> new ListingCoverageOptionView(coverage, coverage.label())).toList(),
                    options.brands().stream().map(brand -> new ListingBrandView(brand.brandCode(), brand.name()))
                            .toList(),
                    ListingRules.MAX_TARGETS);
        }
    }

    /** 契约的 ListingRegionOption。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingRegionOptionView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String regionCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            String area) {
    }

    /** 契约的 ListingRegionOptionList。 */
    record ListingRegionOptionListView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingRegionOptionView> items) {

        static ListingRegionOptionListView of(List<RegionFacts> regions) {
            return new ListingRegionOptionListView(regions.stream().map(region -> new ListingRegionOptionView(
                    region.code(), region.name(),
                    region.level() == Level.PROVINCE ? ListingAreas.areaOf(region.code()) : null)).toList());
        }
    }

    /** 契约的 ListingTargetOption。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingTargetOptionView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            Boolean categoryOverlap) {
    }

    /** 契约的 ListingTargetOptionPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ListingTargetOptionPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ListingTargetOptionView> items,
            String nextCursor) {

        static ListingTargetOptionPageView of(KeysetPage<ListingService.TargetOption> page) {
            return new ListingTargetOptionPageView(page.items().stream().map(option -> new ListingTargetOptionView(
                    Long.toString(option.buyer().buyerId()), option.buyer().name(), option.overlap())).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 ListingChange。给企业看的记录里只有企业自己的人显示姓名。 */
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
                    time(change.occurredAt()), time(change.effectiveAt()), change.actorType(),
                    change.actorType() == ListingActor.ENTERPRISE ? change.actorName() : null);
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

    /** 契约的 ListingDeclaredCategory。 */
    record ListingDeclaredCategoryRequest(
            @NotBlank @Size(max = 32) String categoryCode,
            @NotNull Boolean main) {
    }

    /** 契约的 ListingNonSteelBandInput。 */
    record ListingNonSteelBandRequest(
            @NotNull @Min(0) Integer lowerWan,
            @Min(1) Integer upperWan) {
    }

    /**
     * 契约的 ListingProfileInput。大类、所在地、品牌存不存在，主营是不是正好一个，规模档和大类对不对得上，在模块里核对。
     */
    record ListingProfileRequestBody(
            @NotBlank @Size(max = 12) String cityCode,
            @NotEmpty @Size(max = 50) List<@NotNull @Valid ListingDeclaredCategoryRequest> categories,
            @Size(max = 200) List<@NotBlank @Size(max = 64) String> brandCodes,
            SteelScaleBand steelScaleBand,
            @Valid ListingNonSteelBandRequest nonSteelScaleBand,
            @NotNull ListingCoverage coverage) {

        ProfileSubmission toSubmission() {
            NonSteelBand band = null;
            if (nonSteelScaleBand != null) {
                if (nonSteelScaleBand.upperWan() != null
                        && nonSteelScaleBand.upperWan() <= nonSteelScaleBand.lowerWan()) {
                    throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                            CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：nonSteelScaleBand");
                }
                band = new NonSteelBand(nonSteelScaleBand.lowerWan(), nonSteelScaleBand.upperWan());
            }
            return new ProfileSubmission(cityCode,
                    categories.stream().map(category -> new DeclaredCategory(category.categoryCode(), category.main()))
                            .toList(),
                    brandCodes, steelScaleBand, band, coverage);
        }
    }

    /** 契约的 ListingApplyRequest。企业、申请人不在请求里，取登录态。 */
    record ListingApplyRequest(
            @NotNull ListingMode mode,
            @Size(max = MAX_TARGET_INPUT) List<@NotBlank String> targetBuyerIds,
            @NotNull @Valid ListingProfileRequestBody profile,
            @NotNull Boolean acknowledged,
            @NotNull Boolean confirmed) {

        List<Long> targets() {
            return buyerIds(targetBuyerIds);
        }
    }

    /** 契约的 ListingModeRequest。 */
    record ListingModeRequest(
            @NotNull ListingMode mode,
            @Size(max = MAX_TARGET_INPUT) List<@NotBlank String> targetBuyerIds,
            @NotNull Boolean acknowledged) {

        List<Long> targets() {
            return buyerIds(targetBuyerIds);
        }
    }

    /** 契约的 ListingProfileRequest。 */
    record ListingProfileRequest(
            @NotNull @Valid ListingProfileRequestBody profile,
            @NotNull Boolean confirmed) {
    }

    /**
     * 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝，不去查库。
     * 没有给名单时返回 null，由模块按上架方式判断该不该给。
     */
    private static List<Long> buyerIds(List<String> texts) {
        if (texts == null) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        for (String text : texts) {
            if (text == null || text.length() > 19 || text.isEmpty()
                    || !text.chars().allMatch(c -> c >= '0' && c <= '9')) {
                throw invalidBuyerId();
            }
            try {
                long id = Long.parseLong(text);
                if (id <= 0) {
                    throw invalidBuyerId();
                }
                ids.add(id);
            } catch (NumberFormatException e) {
                throw invalidBuyerId();
            }
        }
        return ids;
    }

    private static BizException invalidBuyerId() {
        return new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：targetBuyerIds");
    }
}
