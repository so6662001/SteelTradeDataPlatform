package com.sdp.app.downstream.uploadsetting;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.setting.UploadGrain;
import com.sdp.access.setting.UploadGrainService.Overview;
import com.sdp.access.setting.UploadGrainService.SourceGrain;
import com.sdp.access.setting.UploadGrainSwitch;
import com.sdp.access.setting.UploadGrainSwitchStatus;
import com.sdp.common.paging.KeysetPage;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 下游经销端“上传设置”页的粒度接口收的和返回的内容（契约里 UploadSetting 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。枚举直接用模块里的：
 * 模块里加了取值而契约没跟上，契约一致性测试会失败。
 *
 * <p>请求里的字段只要求“有”（没有报 2002）；写得对不对由模块按业务规则拒绝（3940 至 3949），页面拿到的是具体哪里不对。
 * 提交人、撤销人只给姓名，不给用户标识。
 */
final class DownstreamUploadSettingViews {

    private DownstreamUploadSettingViews() {
    }

    /** 契约的 UploadSettingGrainSwitch。cancellable 按“今天”算，今天是哪一天由调用方给。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record GrainSwitchItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String switchId,
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessEnv env,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceSystem,
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadGrain fromGrain,
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadGrain toGrain,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate effectiveDate,
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadGrainSwitchStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean cancellable,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
            String submittedByName,
            OffsetDateTime cancelledAt,
            String cancelledByName) {

        static GrainSwitchItem of(UploadGrainSwitch each, LocalDate today) {
            return new GrainSwitchItem(String.valueOf(each.switchId()), each.env(), each.sourceSystem(),
                    each.fromGrain(), each.toGrain(), each.effectiveDate(), each.status(), each.cancellable(today),
                    AccessTime.offset(each.submittedAt()), each.submittedByName(),
                    AccessTime.offset(each.cancelledAt()), each.cancelledByName());
        }
    }

    /** 契约的 UploadSettingGrainSource。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record GrainSourceItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceSystem,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceSystemName,
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadGrain grain,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate grainEffectiveFrom,
            GrainSwitchItem pendingSwitch,
            @Schema(requiredMode = RequiredMode.REQUIRED) int switchesThisMonth,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canSwitch) {

        static GrainSourceItem of(SourceGrain source, LocalDate today) {
            return new GrainSourceItem(source.sourceSystem(), source.sourceSystemName(), source.grain(),
                    source.grainEffectiveFrom(),
                    source.pendingSwitch() == null ? null : GrainSwitchItem.of(source.pendingSwitch(), today),
                    source.switchesThisMonth(), source.canSwitch());
        }
    }

    /** 契约的 UploadSettingGrainList。 */
    record GrainListView(
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessEnv env,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate earliestEffectiveDate,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxSwitchesPerMonth,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<GrainSourceItem> items) {

        static GrainListView of(Overview overview) {
            return new GrainListView(overview.env(), overview.earliestEffectiveDate(),
                    overview.maxSwitchesPerMonth(),
                    overview.sources().stream().map(source -> GrainSourceItem.of(source, overview.today())).toList());
        }
    }

    /** 契约的 UploadSettingGrainSwitchRequest。 */
    record GrainSwitchRequest(@NotNull AccessEnv env, @NotNull String sourceSystem, @NotNull UploadGrain toGrain,
            @NotNull LocalDate effectiveDate) {
    }

    /** 契约的 UploadSettingGrainSwitchPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record GrainSwitchPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<GrainSwitchItem> items,
            String nextCursor) {

        static GrainSwitchPageView of(KeysetPage<UploadGrainSwitch> page, LocalDate today) {
            return new GrainSwitchPageView(page.items().stream().map(each -> GrainSwitchItem.of(each, today)).toList(),
                    page.nextCursor());
        }
    }
}
