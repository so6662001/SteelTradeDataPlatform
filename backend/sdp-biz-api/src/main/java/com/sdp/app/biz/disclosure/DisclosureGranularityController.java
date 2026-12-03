package com.sdp.app.biz.disclosure;

import com.sdp.app.biz.disclosure.DisclosureModels.DisclosureGranularityAt;
import com.sdp.app.biz.disclosure.DisclosureModels.DisclosureGranularityChange;
import com.sdp.app.biz.disclosure.DisclosureModels.DisclosureGranularityInFlight;
import com.sdp.app.biz.disclosure.DisclosureModels.DisclosureGranularityItem;
import com.sdp.app.biz.disclosure.DisclosureModels.DisclosureGranularityList;
import com.sdp.app.biz.disclosure.DisclosureModels.DisclosureGranularityOptions;
import com.sdp.app.biz.disclosure.DisclosureModels.DisclosureGranularitySubmitRequest;
import com.sdp.app.biz.disclosure.DisclosureModels.DisclosureGranularityValue;
import com.sdp.app.biz.disclosure.DisclosureModels.DisclosureGranularityVersion;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.error.BizException;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.params.ParamChangeService;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.ParamViews.VersionView;
import com.sdp.params.SubmitCommand;
import com.sdp.params.disclosure.DisclosureCategory;
import com.sdp.params.disclosure.DisclosureCategoryLookup;
import com.sdp.params.disclosure.DisclosureDepths;
import com.sdp.params.disclosure.DisclosureGranularityChangeType;
import com.sdp.params.disclosure.DisclosureGranularityHistory;
import com.sdp.params.disclosure.DisclosureParamErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分品类披露粒度的页面接口（平台运营后台“防反推参数”页 PG-O11 的“分品类披露粒度”一块）：
 * 各大类现行的配置、历史版本、某个时刻生效的是哪一版、提交一个大类的变更。
 *
 * <p>修改走参数中心的双人复核（变更类型 {@link DisclosureGranularityChangeType#CODE}，对象键是大类编码）：
 * 这里的提交只是把五项取值拼成变更单的内容交给 {@link ParamChangeService}，权限、内容、生效时间、公告天数都由它和登记的
 * 变更类型强制；复核、驳回、撤回、生效前撤销、变更记录用参数中心的那一组接口，不另做一套。
 * 权限是权限矩阵的“防反推参数”一行：看要有查看权限，提交要有操作权限。
 */
@RestController
public class DisclosureGranularityController {

    private final DisclosureCategoryLookup categories;
    private final DisclosureGranularityReader reader;
    private final DisclosureGranularityHistory history;
    private final ParamChangeService changes;

    public DisclosureGranularityController(DisclosureCategoryLookup categories, DisclosureGranularityReader reader,
            DisclosureGranularityHistory history, ParamChangeService changes) {
        this.categories = categories;
        this.reader = reader;
        this.history = history;
        this.changes = changes;
    }

    /** 现行的配置直接读库，不走缓存：运营刚复核通过即生效的变更，回到列表就要看得到。 */
    @RequirePermission(feature = Feature.OP_PRIVACY_PARAMS, level = AccessLevel.READ)
    @GetMapping("/api/biz/disclosure/granularity")
    @Operation(operationId = "listDisclosureGranularity", summary = "分品类披露粒度：各大类现行的配置")
    public ApiResponse<DisclosureGranularityList> listDisclosureGranularity() {
        DisclosureGranularitySnapshot snapshot = reader.fresh();
        boolean mayOperate = Permissions.has(Feature.OP_PRIVACY_PARAMS, AccessLevel.OPERATE);
        List<DisclosureGranularityItem> items = new ArrayList<>();
        int revision = 0;
        for (DisclosureCategory category : categories.all()) {
            CategoryDisclosureGranularity current = snapshot.configured(category.code());
            DisclosureGranularity value = current.granularity();
            ChangeView inFlight = changes.object(DisclosureGranularityChangeType.CODE, category.code()).inFlight();
            revision += current.versionNo();
            items.add(new DisclosureGranularityItem(category.code(), category.name(), category.enabled(),
                    category.depth(), category.depth() == null ? null : DisclosureDepths.name(category.depth()),
                    DisclosureGranularityValue.of(value), value.describe(),
                    DisclosureGranularityValue.of(snapshot.effective(category.code())),
                    value.specLevel() == DisclosureSpecLevel.SPEC_BAND
                            && category.maxSpecDepth() >= DisclosureSpecLevel.SPEC_BAND.depth(),
                    current.versionNo(), current.initial(), DisclosureModels.toApi(current.effectiveFrom()),
                    DisclosureGranularityInFlight.of(inFlight),
                    mayOperate && category.enabled() && inFlight == null));
        }
        return ApiResponse.ok(new DisclosureGranularityList(items, DisclosureGranularityOptions.ALL,
                snapshot.globalRegion(), snapshot.globalTime(), PlatformParams.LOOSEN_ANNOUNCE_MIN_DAYS, revision));
    }

    @RequirePermission(feature = Feature.OP_PRIVACY_PARAMS, level = AccessLevel.READ)
    @GetMapping("/api/biz/disclosure/granularity/{categoryCode}/versions")
    @Operation(operationId = "listDisclosureGranularityVersions", summary = "分品类披露粒度：一个大类的历史版本")
    public ApiResponse<List<DisclosureGranularityVersion>> listDisclosureGranularityVersions(
            @PathVariable String categoryCode) {
        requireCategory(categoryCode);
        Map<Integer, String> changeNos = changeNos(categoryCode);
        return ApiResponse.ok(history.versions(categoryCode).stream()
                .map(version -> DisclosureGranularityVersion.of(version, changeNos.get(version.versionNo())))
                .toList());
    }

    @RequirePermission(feature = Feature.OP_PRIVACY_PARAMS, level = AccessLevel.READ)
    @GetMapping("/api/biz/disclosure/granularity/{categoryCode}/at")
    @Operation(operationId = "getDisclosureGranularityAt", summary = "分品类披露粒度：某个时刻生效的是哪一版")
    public ApiResponse<DisclosureGranularityAt> getDisclosureGranularityAt(@PathVariable String categoryCode,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime time) {
        requireCategory(categoryCode);
        CategoryDisclosureGranularity version = history.at(categoryCode, DisclosureModels.fromApi(time));
        return ApiResponse.ok(new DisclosureGranularityAt(categoryCode, time,
                DisclosureGranularityVersion.of(version, changeNos(categoryCode).get(version.versionNo()))));
    }

    @RequirePermission(feature = Feature.OP_PRIVACY_PARAMS, level = AccessLevel.OPERATE)
    @PostMapping("/api/biz/disclosure/granularity/{categoryCode}/changes")
    @Operation(operationId = "submitDisclosureGranularityChange", summary = "分品类披露粒度：提交一个大类的变更")
    public ApiResponse<DisclosureGranularityChange> submitDisclosureGranularityChange(
            @PathVariable String categoryCode, @Valid @RequestBody DisclosureGranularitySubmitRequest request) {
        requireCategory(categoryCode);
        ChangeView view = changes.submit(new SubmitCommand(DisclosureGranularityChangeType.CODE, categoryCode,
                request.value().toContent(), request.reason(), request.effectiveMode(),
                DisclosureModels.fromApi(request.effectiveAt()), request.announceDays(),
                request.announceOffReason(), request.announceOff()));
        return ApiResponse.ok(DisclosureGranularityChange.of(view));
    }

    private void requireCategory(String categoryCode) {
        if (categories.find(categoryCode).isEmpty()) {
            throw new BizException(DisclosureParamErrorCode.CATEGORY_NOT_FOUND);
        }
    }

    /** 版本号对应的申请编号，从参数中心的变更单里取；0 版没有。 */
    private Map<Integer, String> changeNos(String categoryCode) {
        Map<Integer, String> changeNos = new HashMap<>();
        for (VersionView version : changes.versions(DisclosureGranularityChangeType.CODE, categoryCode)) {
            if (version.change().versionNo() != null) {
                changeNos.put(version.change().versionNo(), version.change().changeNo());
            }
        }
        return changeNos;
    }
}
