package com.sdp.app.biz.masterchange;

import com.sdp.app.biz.masterchange.MasterChangeModels.NormBackfillBatchPage;
import com.sdp.app.biz.masterchange.MasterChangeModels.NormBackfillItemPage;
import com.sdp.app.biz.masterchange.MasterChangeModels.NormBackfillOverview;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.masterdata.change.MasterChangeErrorCode;
import com.sdp.masterdata.change.NormBackfillService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营后台“全品类主数据工作台”里的归一回补批次（US-O29、MD-42，契约 contracts/openapi/sdp-biz-api.yaml）：
 * 下一个回补生效日和参数、历次批次、一个批次的待回补项和结果。
 *
 * <p>只有查询。待回补项只由规格归一类的主数据变更在复核通过时生成；批次只在回补生效日由调度任务执行（T-M4-10）。
 * 这里没有、以后也不加手工提前回补、单项强制回补的入口（MD-42）。
 */
@RestController
public class NormBackfillController {

    private final NormBackfillService backfill;

    public NormBackfillController(NormBackfillService backfill) {
        this.backfill = backfill;
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/norm-backfill")
    @Operation(operationId = "getNormBackfillOverview", summary = "归一回补概况")
    public ApiResponse<NormBackfillOverview> getNormBackfillOverview() {
        return ApiResponse.ok(NormBackfillOverview.of(backfill.overview()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/norm-backfill/batches")
    @Operation(operationId = "listNormBackfillBatches", summary = "历次归一回补批次")
    public ApiResponse<NormBackfillBatchPage> listNormBackfillBatches(
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        return ApiResponse.ok(NormBackfillBatchPage.of(backfill.batches(cursor, pageSize == null ? 20 : pageSize)));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/norm-backfill/batches/{batchId}/items")
    @Operation(operationId = "listNormBackfillItems", summary = "一个批次的待回补项和结果")
    public ApiResponse<NormBackfillItemPage> listNormBackfillItems(@PathVariable String batchId,
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        long id = MasterChangeModels.id(batchId, MasterChangeErrorCode.BACKFILL_BATCH_NOT_FOUND);
        return ApiResponse.ok(NormBackfillItemPage.of(backfill.items(id, cursor, pageSize == null ? 50 : pageSize)));
    }
}
