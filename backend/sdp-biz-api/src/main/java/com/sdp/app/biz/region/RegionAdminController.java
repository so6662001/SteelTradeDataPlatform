package com.sdp.app.biz.region;

import com.sdp.app.biz.region.RegionModels.ChangeLogPage;
import com.sdp.app.biz.region.RegionModels.RegionDetail;
import com.sdp.app.biz.region.RegionModels.RegionItem;
import com.sdp.app.biz.region.RegionModels.RegionList;
import com.sdp.app.biz.region.RegionModels.RegionSummary;
import com.sdp.app.biz.region.RegionModels.SyncBatch;
import com.sdp.app.biz.region.RegionModels.SyncBatchPage;
import com.sdp.app.biz.region.RegionModels.SyncChangePage;
import com.sdp.app.biz.region.RegionModels.SyncDiff;
import com.sdp.app.biz.region.RegionModels.SyncRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.masterdata.region.RegionAdminService;
import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.RegionSyncService;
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
 * 运营后台“地区与仓库”里行政区划的部分（PG-O08，契约 contracts/openapi/sdp-biz-api.yaml）。
 *
 * <p>行政区划不提供逐条的新增、修改、删除：代码是国家标准定的，只能拿官方清单来同步（比对、确认、生效）。
 * 权限用 PRD 01 第 3.4 节矩阵“全品类主数据、地区与仓库”那一行：只读的角色能看，可操作的角色能同步。
 * 比对虽然不改数据，也只给可操作的角色：它是生效的前一步，只读的角色用不上。
 */
@RestController
public class RegionAdminController {

    private static final String REGION_CODE = "^[0-9]{6}$";

    private final RegionAdminService regions;
    private final RegionSyncService sync;

    public RegionAdminController(RegionAdminService regions, RegionSyncService sync) {
        this.regions = regions;
        this.sync = sync;
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/regions")
    @Operation(operationId = "listRegions", summary = "行政区划列表")
    public ApiResponse<RegionList> listRegions(
            @RequestParam(required = false) @Pattern(regexp = REGION_CODE) String parentCode,
            @RequestParam(required = false) @Size(max = 32) String keyword,
            @RequestParam(required = false) @Min(1) @Max(3) Integer maxLevel) {
        return ApiResponse.ok(new RegionList(regions.list(parentCode, keyword,
                maxLevel == null ? null : RegionLevel.of(maxLevel)).stream().map(RegionItem::of).toList()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/regions/{regionCode}")
    @Operation(operationId = "getRegion", summary = "行政区划详情")
    public ApiResponse<RegionDetail> getRegion(@PathVariable String regionCode) {
        return ApiResponse.ok(RegionDetail.of(regions.detail(regionCode)));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/region-summary")
    @Operation(operationId = "getRegionSummary", summary = "行政区划概况")
    public ApiResponse<RegionSummary> getRegionSummary() {
        return ApiResponse.ok(RegionSummary.of(regions.summary()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/region-sync/preview")
    @Operation(operationId = "previewRegionSync", summary = "同步行政区划：比对")
    public ApiResponse<SyncDiff> previewRegionSync(@Valid @RequestBody SyncRequest request) {
        return ApiResponse.ok(SyncDiff.of(sync.preview(request.toInput())));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/region-sync/apply")
    @Operation(operationId = "applyRegionSync", summary = "同步行政区划：生效")
    public ApiResponse<SyncBatch> applyRegionSync(@Valid @RequestBody SyncRequest request) {
        if (request.baseSyncId() == null || request.baseSyncId().isBlank()) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING,
                    CommonErrorCode.REQUIRED_FIELD_MISSING.message() + "：baseSyncId");
        }
        long baseSyncId = ApiTimes.id(request.baseSyncId(), CommonErrorCode.INVALID_FIELD_FORMAT);
        return ApiResponse.ok(SyncBatch.of(sync.apply(request.toInput(), baseSyncId)));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/region-syncs")
    @Operation(operationId = "listRegionSyncs", summary = "行政区划同步批次")
    public ApiResponse<SyncBatchPage> listRegionSyncs(
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        return ApiResponse.ok(SyncBatchPage.of(sync.batches(cursor, size(pageSize))));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/region-syncs/{syncId}/changes")
    @Operation(operationId = "listRegionSyncChanges", summary = "一个同步批次里逐条的变化")
    public ApiResponse<SyncChangePage> listRegionSyncChanges(@PathVariable String syncId,
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        return ApiResponse.ok(SyncChangePage.of(sync.changes(
                ApiTimes.id(syncId, CommonErrorCode.INVALID_FIELD_FORMAT), cursor, size(pageSize))));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/region-change-logs")
    @Operation(operationId = "listRegionChangeLogs", summary = "地区与标准仓库的变更日志")
    public ApiResponse<ChangeLogPage> listRegionChangeLogs(
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        return ApiResponse.ok(ChangeLogPage.of(regions.changeLogs(cursor, size(pageSize))));
    }

    static int size(Integer pageSize) {
        return pageSize == null ? 20 : pageSize;
    }
}
