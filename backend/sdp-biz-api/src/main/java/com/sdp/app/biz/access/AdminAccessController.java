package com.sdp.app.biz.access;

import com.sdp.access.AccessAppOpsService;
import com.sdp.access.AccessAppView;
import com.sdp.app.biz.access.AdminAccessViews.AccessOpsAppItem;
import com.sdp.app.biz.access.AdminAccessViews.AccessOpsAppListView;
import com.sdp.app.biz.access.AdminAccessViews.AccessOpsReasonRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 平台运营后台“企业管理”页（PG-O02）企业详情里的“接入应用与密钥状态”（T-M2-01，契约 contracts/openapi/sdp-biz-api.yaml
 * 里 AccessOps 开头的结构）：看一家下游企业的应用和密钥状态，停用、重新启用。
 *
 * <p>PG-O02 只有这三件事，别的不做：平台不能替企业创建应用、轮换密钥、改白名单，也看不到密钥（US-O02、原型
 * “密钥明文仅企业可见，平台只能查看状态与停用”）。都要“企业管理、名录管理”的权限（PRD 01 第 3.4 节），
 * 看要查看权限，停用启用要操作权限；模块里的服务还会再检查一遍。谁在操作取自登录态，
 * 被操作的企业和应用在路径上。规则、留痕都在 sdp-access 的 AccessAppOpsService 里，这里只做转换。
 */
@RestController
public class AdminAccessController {

    private final AccessAppOpsService apps;

    public AdminAccessController(AccessAppOpsService apps) {
        this.apps = apps;
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/enterprises/{enterpriseId}/access-apps")
    @Operation(operationId = "listEnterpriseAccessApps", summary = "平台运营后台 · 下游企业的接入应用与密钥状态")
    public ApiResponse<AccessOpsAppListView> listApps(@PathVariable String enterpriseId) {
        return ApiResponse.ok(new AccessOpsAppListView(apps.listOf(idOf(enterpriseId, "enterpriseId")).stream()
                .map(this::itemOf).toList()));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/enterprises/{enterpriseId}/access-apps/{appId}/disable")
    @Operation(operationId = "disableEnterpriseAccessApp", summary = "平台运营后台 · 停用企业的应用")
    public ApiResponse<AccessOpsAppItem> disableApp(@PathVariable String enterpriseId, @PathVariable String appId,
            @Valid @RequestBody AccessOpsReasonRequest request) {
        return ApiResponse.ok(itemOf(apps.disable(idOf(enterpriseId, "enterpriseId"), idOf(appId, "appId"),
                request.reason())));
    }

    @RequirePermission(feature = Feature.OP_ENTERPRISES, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/enterprises/{enterpriseId}/access-apps/{appId}/enable")
    @Operation(operationId = "enableEnterpriseAccessApp", summary = "平台运营后台 · 重新启用企业的应用")
    public ApiResponse<AccessOpsAppItem> enableApp(@PathVariable String enterpriseId, @PathVariable String appId,
            @Valid @RequestBody AccessOpsReasonRequest request) {
        return ApiResponse.ok(itemOf(apps.enable(idOf(enterpriseId, "enterpriseId"), idOf(appId, "appId"),
                request.reason())));
    }

    private AccessOpsAppItem itemOf(AccessAppView view) {
        return AccessOpsAppItem.of(view, apps.secretStateOf(view));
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
