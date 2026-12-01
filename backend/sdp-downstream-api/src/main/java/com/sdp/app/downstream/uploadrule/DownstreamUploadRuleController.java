package com.sdp.app.downstream.uploadrule;

import com.sdp.access.AccessTime;
import com.sdp.access.rule.UploadRuleDataType;
import com.sdp.access.rule.UploadRuleService;
import com.sdp.access.rule.UploadRuleValueLookup;
import com.sdp.access.rule.UploadRuleVersion;
import com.sdp.app.downstream.uploadrule.DownstreamUploadRuleViews.DimensionsView;
import com.sdp.app.downstream.uploadrule.DownstreamUploadRuleViews.DraftRequest;
import com.sdp.app.downstream.uploadrule.DownstreamUploadRuleViews.OverviewView;
import com.sdp.app.downstream.uploadrule.DownstreamUploadRuleViews.SaveRequest;
import com.sdp.app.downstream.uploadrule.DownstreamUploadRuleViews.TrialRequest;
import com.sdp.app.downstream.uploadrule.DownstreamUploadRuleViews.TrialView;
import com.sdp.app.downstream.uploadrule.DownstreamUploadRuleViews.VersionItem;
import com.sdp.app.downstream.uploadrule.DownstreamUploadRuleViews.VersionPageView;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下游经销端“上传条件规则”页（PG-D04）的接口（T-M2-04，契约 contracts/openapi/sdp-downstream-api.yaml 里
 * UploadRule 开头的操作）：看一种数据类型的规则现在的样子、能用哪些条件、改草稿、试算、保存成新版本、
 * 看版本历史和一个版本、取消待生效的版本、回滚到历史版本。页面本身是 T-M2-22 的。
 *
 * <p>九个接口都只看、只动登录的人自己所在的企业：请求里没有企业标识，企业和操作人都取自登录态；
 * 路径上的版本标识不是本企业的按“版本不存在”处理。权限照 PRD 01 第 3.4 节的“上传条件规则”：
 * 企业管理员、数据管理员能操作，接口对接员只能看，只读成员进不来。同样的检查在模块的服务里还有一遍，
 * 规则、状态机（SM-09）、留痕都在 sdp-access 的 com.sdp.access.rule 里，这里只做转换。
 */
@RestController
public class DownstreamUploadRuleController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_CURSOR_LENGTH = 1024;

    private final UploadRuleService rules;
    private final UploadRuleValueLookup valueLookup;

    public DownstreamUploadRuleController(UploadRuleService rules, UploadRuleValueLookup valueLookup) {
        this.rules = rules;
        this.valueLookup = valueLookup;
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_RULES, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-rules")
    @Operation(operationId = "getDownstreamUploadRule", summary = "下游经销端 · 一种数据类型的上传条件规则现在的样子")
    public ApiResponse<OverviewView> overview(@RequestParam UploadRuleDataType dataType) {
        return ApiResponse.ok(OverviewView.of(rules.overview(dataType)));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_RULES, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-rules/dimensions")
    @Operation(operationId = "listDownstreamUploadRuleDimensions", summary = "下游经销端 · 一种数据类型的规则能用哪些条件")
    public ApiResponse<DimensionsView> dimensions(@RequestParam UploadRuleDataType dataType) {
        // 拿一组空的取值去问：只看这个维度核对得了核对不了，不查库
        return ApiResponse.ok(DimensionsView.of(rules.dimensions(dataType),
                dim -> dim.inMasterData() && valueLookup.known(dim, List.of()).isPresent()));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_RULES, level = AccessLevel.OPERATE)
    @PutMapping("/api/downstream/upload-rules/draft")
    @Operation(operationId = "putDownstreamUploadRuleDraft", summary = "下游经销端 · 保存草稿（整份换掉）")
    public ApiResponse<VersionItem> putDraft(@Valid @RequestBody DraftRequest request) {
        return ApiResponse.ok(viewOf(rules.putDraft(request.dataType(), request.toConditions())));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_RULES, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-rules/draft/trial")
    @Operation(operationId = "trialDownstreamUploadRuleDraft", summary = "下游经销端 · 试算草稿")
    public ApiResponse<TrialView> trial(@Valid @RequestBody TrialRequest request) {
        return ApiResponse.ok(TrialView.of(rules.trial(request.dataType())));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_RULES, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-rules/draft/save")
    @Operation(operationId = "saveDownstreamUploadRuleDraft", summary = "下游经销端 · 把草稿保存成新版本")
    public ApiResponse<VersionItem> save(@Valid @RequestBody SaveRequest request) {
        LocalDateTime at = request.effectiveAt() == null ? null
                : request.effectiveAt().atZoneSameInstant(AccessTime.ZONE).toLocalDateTime();
        return ApiResponse.ok(viewOf(rules.save(request.dataType(), request.timing(), at, request.note())));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_RULES, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-rules/versions")
    @Operation(operationId = "listDownstreamUploadRuleVersions", summary = "下游经销端 · 版本历史")
    public ApiResponse<VersionPageView> versions(@RequestParam UploadRuleDataType dataType,
            @RequestParam(required = false) @Size(max = MAX_CURSOR_LENGTH) String cursor,
            @RequestParam(required = false) @Min(1) @Max(UploadRuleService.MAX_PAGE_SIZE) Integer pageSize) {
        return ApiResponse.ok(VersionPageView.of(
                rules.page(dataType, cursor, pageSize == null ? DEFAULT_PAGE_SIZE : pageSize)));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_RULES, level = AccessLevel.READ)
    @GetMapping("/api/downstream/upload-rules/versions/{versionId}")
    @Operation(operationId = "getDownstreamUploadRuleVersion", summary = "下游经销端 · 一个版本的内容")
    public ApiResponse<VersionItem> version(@PathVariable String versionId) {
        return ApiResponse.ok(VersionItem.of(rules.version(idOf(versionId))));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_RULES, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-rules/versions/{versionId}/cancel")
    @Operation(operationId = "cancelDownstreamUploadRuleVersion", summary = "下游经销端 · 取消待生效的版本")
    public ApiResponse<VersionItem> cancel(@PathVariable String versionId) {
        return ApiResponse.ok(viewOf(rules.cancel(idOf(versionId))));
    }

    @RequirePermission(feature = Feature.DN_UPLOAD_RULES, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/upload-rules/versions/{versionId}/rollback")
    @Operation(operationId = "rollbackDownstreamUploadRuleVersion", summary = "下游经销端 · 回滚到一个历史版本")
    public ApiResponse<VersionItem> rollback(@PathVariable String versionId) {
        return ApiResponse.ok(viewOf(rules.rollback(idOf(versionId))));
    }

    /** 改完以后再读一遍：状态、能不能取消、能不能回滚按这一刻算，和列表里看到的是同一个算法。 */
    private VersionItem viewOf(UploadRuleVersion written) {
        return VersionItem.of(rules.version(written.versionId()));
    }

    /**
     * 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝，不去查库。
     */
    private static long idOf(String text) {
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
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：versionId");
    }
}
