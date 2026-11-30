package com.sdp.app.biz.masterchange;

import com.sdp.app.biz.masterchange.MasterChangeModels.MasterChangeApproveRequest;
import com.sdp.app.biz.masterchange.MasterChangeModels.MasterChangeDetail;
import com.sdp.app.biz.masterchange.MasterChangeModels.MasterChangeDiscarded;
import com.sdp.app.biz.masterchange.MasterChangeModels.MasterChangeDraftRequest;
import com.sdp.app.biz.masterchange.MasterChangeModels.MasterChangePage;
import com.sdp.app.biz.masterchange.MasterChangeModels.MasterChangeRejectRequest;
import com.sdp.app.biz.masterchange.MasterChangeModels.MasterChangeStatusCode;
import com.sdp.app.biz.masterchange.MasterChangeModels.MasterChangeSubmitRequest;
import com.sdp.app.biz.masterchange.MasterChangeModels.MasterChangeUpdateRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.RequestContext;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.change.ChangeActor;
import com.sdp.masterdata.change.MasterChange;
import com.sdp.masterdata.change.MasterChangeErrorCode;
import com.sdp.masterdata.change.MasterChangeService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营后台“全品类主数据工作台”里的主数据变更流程（US-O10、US-O11，PG-O07，契约 contracts/openapi/sdp-biz-api.yaml）：
 * 建草稿、改草稿、影响评估、提交、复核、撤回，和变更记录的列表、详情。状态和转换照 PRD 04 的 SM-25。
 *
 * <p>权限用 PRD 01 第 3.4 节矩阵“全品类主数据、地区与仓库”那一行：只读的角色能看，可操作的角色能起草、提交、复核。
 * 谁是起草人、谁是复核人只从登录态取；“只有起草人能改自己的草稿”“复核人不能是提交人”由服务判断，不看请求里的任何字段。
 * 主数据是平台级的，这里没有按企业限定的数据范围。
 */
@RestController
public class MasterChangeController {

    private final MasterChangeService changes;
    private final CategoryDirectory categories;

    public MasterChangeController(MasterChangeService changes, CategoryDirectory categories) {
        this.changes = changes;
        this.categories = categories;
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/master-changes")
    @Operation(operationId = "listMasterChanges", summary = "主数据变更记录")
    public ApiResponse<MasterChangePage> listMasterChanges(
            @RequestParam(required = false) MasterChangeStatusCode status,
            @RequestParam(required = false) @Size(max = 1024) String cursor,
            @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
        KeysetPage<MasterChange> page = changes.page(status == null ? null : status.status(), cursor,
                pageSize == null ? 20 : pageSize);
        Map<String, CategoryFacts> facts = categories.lookup(page.items().stream().map(MasterChange::categoryCode)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        return ApiResponse.ok(MasterChangePage.of(page, nameIn(facts), user().userId()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes")
    @Operation(operationId = "createMasterChange", summary = "新建主数据变更（草稿）")
    public ApiResponse<MasterChangeDetail> createMasterChange(@Valid @RequestBody MasterChangeDraftRequest request) {
        return detail(changes.create(request.toCommand(), actor()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.READ)
    @GetMapping("/api/biz/admin/master-changes/{changeId}")
    @Operation(operationId = "getMasterChange", summary = "主数据变更详情")
    public ApiResponse<MasterChangeDetail> getMasterChange(@PathVariable String changeId) {
        return detail(changes.get(id(changeId)));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes/{changeId}")
    @Operation(operationId = "updateMasterChange", summary = "修改草稿")
    public ApiResponse<MasterChangeDetail> updateMasterChange(@PathVariable String changeId,
            @Valid @RequestBody MasterChangeUpdateRequest request) {
        return detail(changes.update(id(changeId), request.revision(), request.toCommand(), actor()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes/{changeId}/discard")
    @Operation(operationId = "discardMasterChange", summary = "放弃草稿")
    public ApiResponse<MasterChangeDiscarded> discardMasterChange(@PathVariable String changeId) {
        long id = id(changeId);
        changes.discard(id, actor());
        return ApiResponse.ok(new MasterChangeDiscarded(Long.toString(id)));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes/{changeId}/assess")
    @Operation(operationId = "assessMasterChange", summary = "查看影响评估")
    public ApiResponse<MasterChangeDetail> assessMasterChange(@PathVariable String changeId) {
        return detail(changes.assess(id(changeId), actor()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes/{changeId}/revise")
    @Operation(operationId = "reviseMasterChange", summary = "从影响评估返回修改")
    public ApiResponse<MasterChangeDetail> reviseMasterChange(@PathVariable String changeId) {
        return detail(changes.backToEdit(id(changeId), actor()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes/{changeId}/submit")
    @Operation(operationId = "submitMasterChange", summary = "提交复核")
    public ApiResponse<MasterChangeDetail> submitMasterChange(@PathVariable String changeId,
            @Valid @RequestBody MasterChangeSubmitRequest request) {
        return detail(changes.submit(id(changeId), request.toCommand(), actor()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes/{changeId}/approve")
    @Operation(operationId = "approveMasterChange", summary = "复核通过")
    public ApiResponse<MasterChangeDetail> approveMasterChange(@PathVariable String changeId,
            @Valid @RequestBody MasterChangeApproveRequest request) {
        return detail(changes.approve(id(changeId), request.comment(), actor()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes/{changeId}/reject")
    @Operation(operationId = "rejectMasterChange", summary = "复核驳回")
    public ApiResponse<MasterChangeDetail> rejectMasterChange(@PathVariable String changeId,
            @Valid @RequestBody MasterChangeRejectRequest request) {
        return detail(changes.reject(id(changeId), request.comment(), actor()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes/{changeId}/withdraw")
    @Operation(operationId = "withdrawMasterChange", summary = "撤回")
    public ApiResponse<MasterChangeDetail> withdrawMasterChange(@PathVariable String changeId) {
        return detail(changes.withdraw(id(changeId), actor()));
    }

    @RequirePermission(feature = Feature.OP_MASTER_DATA, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/admin/master-changes/{changeId}/reopen")
    @Operation(operationId = "reopenMasterChange", summary = "已驳回、已撤回的退回草稿")
    public ApiResponse<MasterChangeDetail> reopenMasterChange(@PathVariable String changeId) {
        return detail(changes.reopen(id(changeId), actor()));
    }

    private ApiResponse<MasterChangeDetail> detail(MasterChange change) {
        Map<String, CategoryFacts> facts = change.categoryCode() == null ? Map.of()
                : categories.lookup(List.of(change.categoryCode()));
        return ApiResponse.ok(MasterChangeDetail.of(change, changes.opsOf(change), changes.impactOf(change),
                nameIn(facts), user().userId()));
    }

    /** 大类的名称；这个编码的大类还没有（同一张单里新建的）时就用编码。 */
    private static Function<String, String> nameIn(Map<String, CategoryFacts> facts) {
        return code -> facts.containsKey(code) ? facts.get(code).name() : code;
    }

    private static CurrentUser user() {
        return RequestContext.requireUser();
    }

    private static ChangeActor actor() {
        CurrentUser user = user();
        return new ChangeActor(user.userId(), user.userName());
    }

    /** 变更的标识不是数字时，按“变更不存在”处理。 */
    private static long id(String changeId) {
        return MasterChangeModels.id(changeId, MasterChangeErrorCode.CHANGE_NOT_FOUND);
    }
}
