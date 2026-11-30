package com.sdp.app.downstream.listing;

import com.sdp.app.downstream.listing.DownstreamListingViews.ListingApplyRequest;
import com.sdp.app.downstream.listing.DownstreamListingViews.ListingChangePageView;
import com.sdp.app.downstream.listing.DownstreamListingViews.ListingMineView;
import com.sdp.app.downstream.listing.DownstreamListingViews.ListingModeRequest;
import com.sdp.app.downstream.listing.DownstreamListingViews.ListingOptionsView;
import com.sdp.app.downstream.listing.DownstreamListingViews.ListingProfileRequest;
import com.sdp.app.downstream.listing.DownstreamListingViews.ListingRegionOptionListView;
import com.sdp.app.downstream.listing.DownstreamListingViews.ListingTargetOptionPageView;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.enterprise.listing.ListingService;
import com.sdp.enterprise.listing.ListingView;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下游经销端的上架方式、企业画像、经营大类（PG-D08 可见性与画像；契约 contracts/openapi/sdp-downstream-api.yaml）。
 *
 * <p>八个接口都只看、只动登录的人自己所在的企业：请求里没有企业标识，企业和操作人都取自登录态。
 * 权限照 PRD 01 第 3.3 节“上架方式、企业画像、经营大类”一行：企业管理员能改，数据管理员只能看，别的角色进不来。
 * 同样的检查在 {@link ListingService} 里还有一遍，规则、状态机（SM-05）、留痕、通知都在那里。
 */
@RestController
@Validated
public class DownstreamListingController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;

    private final ListingService listings;

    public DownstreamListingController(ListingService listings) {
        this.listings = listings;
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.READ)
    @GetMapping("/api/downstream/listing")
    @Operation(operationId = "getDownstreamListing", summary = "下游经销端 · 本企业的上架状态、上架方式和画像")
    public ApiResponse<ListingMineView> getListing() {
        return ApiResponse.ok(mine(listings.mine()));
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.READ)
    @GetMapping("/api/downstream/listing/options")
    @Operation(operationId = "getDownstreamListingOptions", summary = "下游经销端 · 填写画像时的可选项")
    public ApiResponse<ListingOptionsView> getOptions() {
        return ApiResponse.ok(ListingOptionsView.of(listings.options()));
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.READ)
    @GetMapping("/api/downstream/listing/regions")
    @Operation(operationId = "listDownstreamListingRegions", summary = "下游经销端 · 所在地的省、市")
    public ApiResponse<ListingRegionOptionListView> listRegions(
            @RequestParam(required = false) @Size(max = 12) String provinceCode) {
        return ApiResponse.ok(ListingRegionOptionListView.of(listings.regionOptions(provinceCode)));
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.READ)
    @GetMapping("/api/downstream/listing/target-options")
    @Operation(operationId = "listDownstreamListingTargetOptions", summary = "下游经销端 · 可以指定的厂家")
    public ApiResponse<ListingTargetOptionPageView> listTargetOptions(
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(ListingService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ListingTargetOptionPageView.of(listings.targetOptions(cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/listing/apply")
    @Operation(operationId = "applyDownstreamListing", summary = "下游经销端 · 申请上架")
    public ApiResponse<ListingMineView> apply(@Valid @RequestBody ListingApplyRequest request) {
        return ApiResponse.ok(mine(listings.apply(request.mode(), request.targets(),
                request.profile().toSubmission(), request.acknowledged(), request.confirmed())));
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/listing/mode")
    @Operation(operationId = "changeDownstreamListingMode", summary = "下游经销端 · 变更上架方式")
    public ApiResponse<ListingMineView> changeMode(@Valid @RequestBody ListingModeRequest request) {
        return ApiResponse.ok(mine(listings.changeMode(request.mode(), request.targets(), request.acknowledged())));
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/listing/profile")
    @Operation(operationId = "confirmDownstreamListingProfile", summary = "下游经销端 · 修改并确认企业画像")
    public ApiResponse<ListingMineView> confirmProfile(@Valid @RequestBody ListingProfileRequest request) {
        return ApiResponse.ok(mine(listings.confirmProfile(request.profile().toSubmission(), request.confirmed())));
    }

    @RequirePermission(feature = Feature.DN_LISTING_PROFILE, level = AccessLevel.READ)
    @GetMapping("/api/downstream/listing/changes")
    @Operation(operationId = "listDownstreamListingChanges", summary = "下游经销端 · 上架方式和画像的变更记录")
    public ApiResponse<ListingChangePageView> listChanges(
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(ListingService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ListingChangePageView.of(listings.changes(cursor,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    private ListingMineView mine(ListingView view) {
        return ListingMineView.of(view, listings.canApply(view.listing()));
    }
}
