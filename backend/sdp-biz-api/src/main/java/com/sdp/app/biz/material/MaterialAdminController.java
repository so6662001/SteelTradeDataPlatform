package com.sdp.app.biz.material;

import com.sdp.app.biz.material.MaterialModels.MaterialChangeLogPage;
import com.sdp.app.biz.material.MaterialModels.MaterialGradeList;
import com.sdp.app.biz.material.MaterialModels.MaterialGradePage;
import com.sdp.app.biz.material.MaterialModels.MillBrandPage;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.material.MaterialAdminService;
import com.sdp.masterdata.mill.BrandOwnerNameLookup;
import com.sdp.masterdata.mill.BrandView;
import com.sdp.masterdata.mill.MillAdminService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营后台“全品类主数据工作台”里材质牌号与别名、生产厂家与品牌的部分（PG-O07，契约 contracts/openapi/sdp-biz-api.yaml）。
 *
 * <p><b>只有查询，没有改数据的接口，也不要在这里加。</b>PG-O07 规定主数据的每一种改动都走
 * “保存草稿 → 影响评估 → 提交 → 另一人复核 → 到生效日期生效”（MD-29、状态机 SM-25），那是主数据变更流程（T-M1-05）的接口；
 * 它校验和生效时调主数据模块的 MaterialChangeService、MillChangeService。品牌和企业的关联错了是披露事故（MD-31），
 * 在这里加一个“直接改”的接口等于绕过复核。
 *
 * <p>权限用 PRD 01 第 3.4 节矩阵“全品类主数据、地区与仓库”那一行：只读的角色和可操作的角色都能看。
 */
@RestController
public class MaterialAdminController {

    private static final int DEFAULT_PAGE_SIZE = 20;

    private final MaterialAdminService materials;
    private final MillAdminService mills;
    private final ObjectProvider<BrandOwnerNameLookup> ownerNames;

    public MaterialAdminController(MaterialAdminService materials, MillAdminService mills,
            ObjectProvider<BrandOwnerNameLookup> ownerNames) {
        this.materials = materials;
        this.mills = mills;
        this.ownerNames = ownerNames;
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/material-grades")
    @Operation(operationId = "listMaterialGrades", summary = "材质牌号与别名：全部牌号")
    public ApiResponse<MaterialGradePage> listMaterialGrades(
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        return ApiResponse.ok(MaterialGradePage.of(materials.grades(cursor, size(pageSize))));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/category-products/{productId}/material-grades")
    @Operation(operationId = "listProductMaterialGrades", summary = "材质牌号与别名：一个品名用到的牌号")
    public ApiResponse<MaterialGradeList> listProductMaterialGrades(@PathVariable String productId) {
        return ApiResponse.ok(MaterialGradeList.of(materials.gradesOfProduct(productId(productId))));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/mill-brands")
    @Operation(operationId = "listMillBrands", summary = "生产厂家与品牌：品牌列表")
    public ApiResponse<MillBrandPage> listMillBrands(
            @RequestParam(required = false) @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,31}$") String categoryCode,
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        KeysetPage<BrandView> page = mills.brands(categoryCode, cursor, size(pageSize));
        List<Long> owners = page.items().stream().map(view -> view.brand().ownerEnterpriseId())
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, String> names = owners.isEmpty() ? Map.of()
                : ownerNames.getIfAvailable(BrandOwnerNameLookup::none).namesOf(owners);
        return ApiResponse.ok(MillBrandPage.of(page, names));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/material-change-logs")
    @Operation(operationId = "listMaterialChangeLogs", summary = "材质牌号、生产厂家与品牌的变更日志")
    public ApiResponse<MaterialChangeLogPage> listMaterialChangeLogs(
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        return ApiResponse.ok(MaterialChangeLogPage.of(materials.changeLogs(cursor, size(pageSize))));
    }

    private static int size(Integer pageSize) {
        return pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
    }

    /** 路径里的品名标识：不是数字的按“品名不存在”，不把内部的解析错误露出去。 */
    private static long productId(String text) {
        if (text == null || !text.matches("[0-9]{1,18}")) {
            throw new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND);
        }
        return Long.parseLong(text);
    }
}
