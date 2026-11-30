package com.sdp.app.biz.listing;

import com.sdp.app.biz.listing.AdminListingViews.ListingAdminDetailView;
import com.sdp.app.biz.listing.AdminListingViews.ListingAdminPageView;
import com.sdp.app.biz.listing.AdminListingViews.ListingAnonymousCodePageView;
import com.sdp.app.biz.listing.AdminListingViews.ListingChangePageView;
import com.sdp.app.biz.listing.AdminListingViews.ListingCheckPageView;
import com.sdp.app.biz.listing.AdminListingViews.ListingCheckView;
import com.sdp.app.biz.listing.AdminListingViews.ListingDelistRequest;
import com.sdp.app.biz.listing.AdminListingViews.ListingExplainRequest;
import com.sdp.app.biz.listing.AdminListingViews.ListingRemindRequest;
import com.sdp.app.biz.listing.AdminListingViews.ListingReviewRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.listing.CheckStatus;
import com.sdp.enterprise.listing.DeclarationCheckService;
import com.sdp.enterprise.listing.ListingReviewService;
import com.sdp.enterprise.listing.ListingStatus;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 平台运营后台的上架审核、运营下架、匿名编号对应关系（PG-O04 企业管理、PG-O02 的“待审核”里上架一类）和
 * 经营大类申报核对（PG-O05 非钢材下游管理的“申报核对”页签）；契约 contracts/openapi/sdp-biz-api.yaml。
 *
 * <p>权限照 PRD 01 第 3.4 节：上架的六个接口用“企业管理、名录管理”一行（运营专员、超级管理员），
 * 申报核对的三个接口用“非钢材下游管理”一行（看要查看权限，提醒、记录说明要操作权限）。上游、下游的人一律 1102。
 * 同样的检查在 {@link ListingReviewService}、{@link DeclarationCheckService} 里还有一遍，
 * 规则、状态机（SM-05）、留痕、通知都在那里。谁在操作取自登录态，请求里只有企业的标识和操作的内容。
 */
@RestController
public class AdminListingController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;

    private final ListingReviewService reviews;
    private final DeclarationCheckService checks;

    public AdminListingController(ListingReviewService reviews, DeclarationCheckService checks) {
        this.reviews = reviews;
        this.checks = checks;
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/listings")
    @Operation(operationId = "listAdminListings", summary = "平台运营后台 · 下游企业上架情况列表")
    public ApiResponse<ListingAdminPageView> listListings(
            @RequestParam(required = false) ListingStatus status,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(ListingReviewService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ListingAdminPageView.of(reviews.page(status, cursor, sizeOf(pageSize))));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/listings/{enterpriseId}")
    @Operation(operationId = "getAdminListing", summary = "平台运营后台 · 一家下游企业的上架情况和画像")
    public ApiResponse<ListingAdminDetailView> getListing(@PathVariable String enterpriseId) {
        return ApiResponse.ok(ListingAdminDetailView.of(reviews.detail(idOf(enterpriseId))));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/listings/{enterpriseId}/review")
    @Operation(operationId = "reviewAdminListing", summary = "平台运营后台 · 审核上架申请")
    public ApiResponse<ListingAdminDetailView> reviewListing(@PathVariable String enterpriseId,
            @Valid @RequestBody ListingReviewRequest request) {
        return ApiResponse.ok(ListingAdminDetailView.of(reviews.review(idOf(enterpriseId), request.conclusion(),
                request.note())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/listings/{enterpriseId}/delist")
    @Operation(operationId = "delistAdminListing", summary = "平台运营后台 · 下架一家企业")
    public ApiResponse<ListingAdminDetailView> delistListing(@PathVariable String enterpriseId,
            @Valid @RequestBody ListingDelistRequest request) {
        return ApiResponse.ok(ListingAdminDetailView.of(reviews.delist(idOf(enterpriseId), request.reason())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/listings/{enterpriseId}/changes")
    @Operation(operationId = "listAdminListingChanges", summary = "平台运营后台 · 一家企业上架方式和画像的变更记录")
    public ApiResponse<ListingChangePageView> listChanges(@PathVariable String enterpriseId,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(ListingReviewService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ListingChangePageView.of(reviews.changes(idOf(enterpriseId), cursor,
                sizeOf(pageSize))));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/listings/{enterpriseId}/anonymous-codes")
    @Operation(operationId = "listAdminListingAnonymousCodes", summary = "平台运营后台 · 一家企业的匿名编号对应关系")
    public ApiResponse<ListingAnonymousCodePageView> listAnonymousCodes(@PathVariable String enterpriseId,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(ListingReviewService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ListingAnonymousCodePageView.of(reviews.anonymousCodes(idOf(enterpriseId), cursor,
                sizeOf(pageSize))));
    }

    @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/declaration-checks")
    @Operation(operationId = "listAdminDeclarationChecks", summary = "平台运营后台 · 经营大类申报核对清单")
    public ApiResponse<ListingCheckPageView> listChecks(
            @RequestParam(required = false) CheckStatus status,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(DeclarationCheckService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(ListingCheckPageView.of(checks.page(status, cursor, sizeOf(pageSize))));
    }

    @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/declaration-checks/{enterpriseId}/remind")
    @Operation(operationId = "remindAdminDeclarationCheck", summary = "平台运营后台 · 提醒企业核对经营大类申报")
    public ApiResponse<ListingCheckView> remindCheck(@PathVariable String enterpriseId,
            @Valid @RequestBody ListingRemindRequest request) {
        return ApiResponse.ok(ListingCheckView.of(checks.remind(idOf(enterpriseId), request.channels(),
                request.message())));
    }

    @RequirePermission(feature = Feature.OP_NS_DOWNSTREAM, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/declaration-checks/{enterpriseId}/explain")
    @Operation(operationId = "explainAdminDeclarationCheck", summary = "平台运营后台 · 记录企业对申报不符的说明")
    public ApiResponse<ListingCheckView> explainCheck(@PathVariable String enterpriseId,
            @Valid @RequestBody ListingExplainRequest request) {
        return ApiResponse.ok(ListingCheckView.of(checks.explain(idOf(enterpriseId), request.outcome(),
                request.note())));
    }

    private static int sizeOf(Integer pageSize) {
        return pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
    }

    /**
     * 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝，不去查库。
     */
    private static long idOf(String text) {
        if (text != null && !text.isEmpty() && text.length() <= 19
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
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：enterpriseId");
    }
}
