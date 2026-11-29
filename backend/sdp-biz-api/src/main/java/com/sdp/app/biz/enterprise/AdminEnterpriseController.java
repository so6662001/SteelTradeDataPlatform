package com.sdp.app.biz.enterprise;

import com.sdp.app.biz.enterprise.AdminEnterpriseViews.BuyerDetail;
import com.sdp.app.biz.enterprise.AdminEnterpriseViews.BuyerListPage;
import com.sdp.app.biz.enterprise.AdminEnterpriseViews.EnterpriseDetail;
import com.sdp.app.biz.enterprise.AdminEnterpriseViews.EnterpriseListPage;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.DownstreamEnterpriseFilter;
import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.admin.EnterpriseAdminQueries;
import com.sdp.enterprise.status.SectorStatus;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 平台运营后台“企业管理”页（PG-O02）基础部分的接口：下游企业列表和详情、购买主体列表和详情
 * （契约 contracts/openapi/sdp-biz-api.yaml）。
 *
 * <p>四个接口都只读，都要“企业管理、名录管理”的查看权限（PRD 01 第 3.4 节）：只有平台运营和超级管理员进得来，
 * 上游、下游的人一律 1102，所以上游在这里看不到任何一家下游企业。看谁、以谁的名义看都取自登录态，
 * 请求里只有要看的那家企业（或购买主体）的标识和筛选条件。详情的查询留痕在
 * {@link EnterpriseAdminQueries} 里做，被操作企业填被查看的那一家。
 *
 * <p>状态管理（暂停、恢复）、关联企业的登记和复核是 T-M1-12 的范围，这里没有对应的接口。
 */
@RestController
public class AdminEnterpriseController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;

    private final EnterpriseAdminQueries queries;

    public AdminEnterpriseController(EnterpriseAdminQueries queries) {
        this.queries = queries;
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/enterprises")
    @Operation(operationId = "listAdminEnterprises", summary = "平台运营后台 · 下游企业列表")
    public ApiResponse<EnterpriseListPage> listEnterprises(
            @RequestParam(required = false) @Size(max = DownstreamEnterpriseFilter.MAX_KEYWORD_LENGTH) String keyword,
            @RequestParam(required = false) SectorStatus status,
            @RequestParam(required = false) EnterpriseSource source,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(EnterpriseQueries.MAX_PAGE_SIZE) Integer pageSize) {
        DownstreamEnterpriseFilter filter = new DownstreamEnterpriseFilter(keyword, status, source);
        return ApiResponse.ok(EnterpriseListPage.of(queries.pageEnterprises(filter, cursor, sizeOf(pageSize))));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/enterprises/{enterpriseId}")
    @Operation(operationId = "getAdminEnterprise", summary = "平台运营后台 · 下游企业详情")
    public ApiResponse<EnterpriseDetail> getEnterprise(@PathVariable String enterpriseId) {
        return ApiResponse.ok(EnterpriseDetail.of(queries.enterpriseDetail(idOf(enterpriseId, "enterpriseId"))));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/buyers")
    @Operation(operationId = "listAdminBuyers", summary = "平台运营后台 · 购买主体列表")
    public ApiResponse<BuyerListPage> listBuyers(
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(EnterpriseQueries.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(BuyerListPage.of(queries.pageBuyers(cursor, sizeOf(pageSize))));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/buyers/{buyerId}")
    @Operation(operationId = "getAdminBuyer", summary = "平台运营后台 · 购买主体详情")
    public ApiResponse<BuyerDetail> getBuyer(@PathVariable String buyerId) {
        return ApiResponse.ok(BuyerDetail.of(queries.buyerDetail(idOf(buyerId, "buyerId"))));
    }

    private static int sizeOf(Integer pageSize) {
        return pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
    }

    /**
     * 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝，不去查库。
     */
    private static long idOf(String text, String name) {
        if (text != null && text.length() <= 19 && text.chars().allMatch(c -> c >= '0' && c <= '9')) {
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
}
