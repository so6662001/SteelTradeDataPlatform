package com.sdp.app.biz.category;

import com.sdp.app.biz.category.CategoryModels.CategoryChangeLogPage;
import com.sdp.app.biz.category.CategoryModels.CategoryProductDetail;
import com.sdp.app.biz.category.CategoryModels.CategoryTemplateList;
import com.sdp.app.biz.category.CategoryModels.CategoryTreeView;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.masterdata.category.CategoryAdminService;
import com.sdp.masterdata.category.CategoryErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营后台“全品类主数据工作台”里品类树的部分（PG-O07，契约 contracts/openapi/sdp-biz-api.yaml）。
 *
 * <p><b>只有查询，没有改数据的接口，也不要在这里加。</b>PG-O07 规定品类树的每一种改动都走
 * “保存草稿 → 影响评估 → 提交 → 另一人复核 → 到生效日期生效”（MD-29、状态机 SM-25），那是主数据变更流程（T-M1-05）的接口；
 * 它校验和生效时调主数据模块的 CategoryChangeService。在这里加一个“直接改”的接口等于绕过复核。
 *
 * <p>权限用 PRD 01 第 3.4 节矩阵“全品类主数据、地区与仓库”那一行：只读的角色和可操作的角色都能看。
 */
@RestController
public class CategoryAdminController {

    private final CategoryAdminService categories;

    public CategoryAdminController(CategoryAdminService categories) {
        this.categories = categories;
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/categories")
    @Operation(operationId = "listCategories", summary = "品类树")
    public ApiResponse<CategoryTreeView> listCategories() {
        return ApiResponse.ok(CategoryTreeView.of(categories.tree()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/category-products/{productId}")
    @Operation(operationId = "getCategoryProduct", summary = "品名详情")
    public ApiResponse<CategoryProductDetail> getCategoryProduct(@PathVariable String productId) {
        return ApiResponse.ok(CategoryProductDetail.of(categories.product(id(productId))));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/category-templates")
    @Operation(operationId = "listCategoryTemplates", summary = "统计维度模板")
    public ApiResponse<CategoryTemplateList> listCategoryTemplates() {
        return ApiResponse.ok(CategoryTemplateList.of(categories.templates()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/category-change-logs")
    @Operation(operationId = "listCategoryChangeLogs", summary = "品类树的变更日志")
    public ApiResponse<CategoryChangeLogPage> listCategoryChangeLogs(
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        return ApiResponse.ok(CategoryChangeLogPage.of(
                categories.changeLogs(cursor, pageSize == null ? 20 : pageSize)));
    }

    /** 路径里的品名标识：不是数字的按“品名不存在”，不把内部的解析错误露出去。 */
    private static long id(String text) {
        if (text == null || !text.matches("[0-9]{1,18}")) {
            throw new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND);
        }
        return Long.parseLong(text);
    }
}
