package com.sdp.app.biz.region;

import com.sdp.app.biz.region.WarehouseModels.CreateRequest;
import com.sdp.app.biz.region.WarehouseModels.MergePreview;
import com.sdp.app.biz.region.WarehouseModels.MergeRequest;
import com.sdp.app.biz.region.WarehouseModels.StatusCode;
import com.sdp.app.biz.region.WarehouseModels.Summary;
import com.sdp.app.biz.region.WarehouseModels.UpdateRequest;
import com.sdp.app.biz.region.WarehouseModels.WarehouseItem;
import com.sdp.app.biz.region.WarehouseModels.WarehousePage;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.masterdata.region.RegionErrorCode;
import com.sdp.masterdata.region.WarehouseAdminService;
import com.sdp.masterdata.region.WarehouseCommands;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营后台“地区与仓库”里标准仓库的部分（US-O12、PG-O08，契约 contracts/openapi/sdp-biz-api.yaml）。
 *
 * <p>权限用 PRD 01 第 3.4 节矩阵“全品类主数据、地区与仓库”那一行：只读的角色能看，可操作的角色能新增、修改、合并。
 * 标准仓库是平台级的，不属于哪一家企业，所以这里没有按企业限定的数据范围；操作的人只从登录态取。
 * 保存即生效并留痕，没有复核这一步。
 */
@RestController
public class WarehouseAdminController {

    private final WarehouseAdminService warehouses;

    public WarehouseAdminController(WarehouseAdminService warehouses) {
        this.warehouses = warehouses;
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/warehouse-summary")
    @Operation(operationId = "getWarehouseSummary", summary = "标准仓库概况")
    public ApiResponse<Summary> getWarehouseSummary() {
        return ApiResponse.ok(Summary.of(warehouses.summary()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/warehouses")
    @Operation(operationId = "listWarehouses", summary = "标准仓库列表")
    public ApiResponse<WarehousePage> listWarehouses(
            @RequestParam(required = false) @Pattern(regexp = "^[0-9]{6}$") String regionCode,
            @RequestParam(required = false) @Size(max = 32) String keyword,
            @RequestParam(required = false) StatusCode status,
            @RequestParam(required = false) Boolean suspectedOnly,
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        return ApiResponse.ok(WarehousePage.of(warehouses.list(new WarehouseCommands.Query(regionCode, keyword,
                status == null ? null : status.status(), Boolean.TRUE.equals(suspectedOnly), cursor,
                RegionAdminController.size(pageSize)))));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/warehouses")
    @Operation(operationId = "createWarehouse", summary = "新增标准仓库")
    public ApiResponse<WarehouseItem> createWarehouse(@Valid @RequestBody CreateRequest request) {
        return ApiResponse.ok(WarehouseItem.of(warehouses.create(request.toCommand())));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/warehouses/{warehouseId}")
    @Operation(operationId = "getWarehouse", summary = "标准仓库详情")
    public ApiResponse<WarehouseItem> getWarehouse(@PathVariable String warehouseId) {
        return ApiResponse.ok(WarehouseItem.of(warehouses.get(id(warehouseId))));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/warehouses/{warehouseId}")
    @Operation(operationId = "updateWarehouse", summary = "修改标准仓库（含启用、停用）")
    public ApiResponse<WarehouseItem> updateWarehouse(@PathVariable String warehouseId,
            @Valid @RequestBody UpdateRequest request) {
        return ApiResponse.ok(WarehouseItem.of(warehouses.update(id(warehouseId), request.toCommand())));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @GetMapping("/api/biz/admin/warehouses/{warehouseId}/merge-preview")
    @Operation(operationId = "previewWarehouseMerge", summary = "合并标准仓库：影响评估")
    public ApiResponse<MergePreview> previewWarehouseMerge(@PathVariable String warehouseId,
            @RequestParam String targetId) {
        return ApiResponse.ok(MergePreview.of(warehouses.previewMerge(id(warehouseId), id(targetId))));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/warehouses/{warehouseId}/merge")
    @Operation(operationId = "mergeWarehouse", summary = "合并标准仓库")
    public ApiResponse<WarehouseItem> mergeWarehouse(@PathVariable String warehouseId,
            @Valid @RequestBody MergeRequest request) {
        return ApiResponse.ok(WarehouseItem.of(warehouses.merge(id(warehouseId), id(request.targetId()))));
    }

    /** 仓库的标识不是数字时，按“仓库不存在”处理。 */
    private static long id(String warehouseId) {
        return ApiTimes.id(warehouseId, RegionErrorCode.WAREHOUSE_NOT_FOUND);
    }
}
