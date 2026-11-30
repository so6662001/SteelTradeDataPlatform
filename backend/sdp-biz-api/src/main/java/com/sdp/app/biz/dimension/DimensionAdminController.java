package com.sdp.app.biz.dimension;

import com.sdp.app.biz.dimension.DimensionModels.DimensionChangeLogPage;
import com.sdp.app.biz.dimension.DimensionModels.DimensionNormRulesView;
import com.sdp.app.biz.dimension.DimensionModels.DimensionProductView;
import com.sdp.app.biz.dimension.DimensionModels.DimensionTemplateList;
import com.sdp.app.biz.dimension.DimensionModels.DimensionTrialView;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.dimension.DimensionAdminService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营后台“全品类主数据工作台”里统计维度模板、分段字典、标准取值表、规格归一的部分
 * （PG-O07，契约 contracts/openapi/sdp-biz-api.yaml 里 Dimension 开头的结构）。
 *
 * <p><b>只有查询，没有改数据的接口，也不要在这里加。</b>PG-O07 规定这些内容的每一种改动都走
 * “保存草稿 → 影响评估 → 提交 → 另一人复核 → 到生效日期生效”（MD-29、状态机 SM-25），那是主数据变更流程（T-M1-05）的接口；
 * 它校验和生效时调主数据模块的 DimensionChangeService。在这里加一个“直接改”的接口等于绕过复核。
 * “试一试”只是按现在的规则算一遍，不改任何数据。
 *
 * <p>权限用 PRD 01 第 3.4 节矩阵“全品类主数据、地区与仓库”那一行：只读的角色和可操作的角色都能看。
 */
@RestController
public class DimensionAdminController {

    private final DimensionAdminService dimensions;

    public DimensionAdminController(DimensionAdminService dimensions) {
        this.dimensions = dimensions;
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/dimension-templates")
    @Operation(operationId = "listDimensionTemplates", summary = "五个统计维度模板的维度定义和披露层级路径")
    public ApiResponse<DimensionTemplateList> listDimensionTemplates() {
        return ApiResponse.ok(DimensionTemplateList.of(dimensions.templates()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/dimension-products/{productId}")
    @Operation(operationId = "getDimensionProduct", summary = "一个品名各维度的标准取值、别名、分段和理论重量")
    public ApiResponse<DimensionProductView> getDimensionProduct(@PathVariable String productId) {
        return ApiResponse.ok(DimensionProductView.of(dimensions.product(id(productId))));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/dimension-norm-rules")
    @Operation(operationId = "getDimensionNormRules", summary = "规格归一的规则")
    public ApiResponse<DimensionNormRulesView> getDimensionNormRules() {
        return ApiResponse.ok(DimensionNormRulesView.of(dimensions.normRules()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/dimension-trial")
    @Operation(operationId = "tryDimensionNorm", summary = "归一试算")
    public ApiResponse<DimensionTrialView> tryDimensionNorm(
            @RequestParam String productId,
            @RequestParam @NotBlank @Size(max = DimensionAdminService.MAX_TRIAL_LENGTH) String spec) {
        return ApiResponse.ok(DimensionTrialView.of(dimensions.trial(id(productId), spec)));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/dimension-change-logs")
    @Operation(operationId = "listDimensionChangeLogs", summary = "取值表、分段和归一规则的变更日志")
    public ApiResponse<DimensionChangeLogPage> listDimensionChangeLogs(
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        return ApiResponse.ok(DimensionChangeLogPage.of(
                dimensions.changeLogs(cursor, pageSize == null ? 20 : pageSize)));
    }

    /** 品名标识：不是数字的按“品名不存在”，不把内部的解析错误露出去。 */
    private static long id(String text) {
        if (text == null || !text.matches("[0-9]{1,18}")) {
            throw new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND);
        }
        return Long.parseLong(text);
    }
}
