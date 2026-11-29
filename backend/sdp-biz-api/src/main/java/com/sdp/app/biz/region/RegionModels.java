package com.sdp.app.biz.region;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.region.Region;
import com.sdp.masterdata.region.RegionAdminService;
import com.sdp.masterdata.region.RegionChangeLogEntry;
import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.RegionStatus;
import com.sdp.masterdata.region.RegionSyncBatch;
import com.sdp.masterdata.region.RegionSyncChange;
import com.sdp.masterdata.region.RegionSyncChangeType;
import com.sdp.masterdata.region.RegionSyncInput;
import com.sdp.masterdata.region.RegionSyncOrigin;
import com.sdp.masterdata.region.RegionSyncService;
import com.sdp.masterdata.region.RegionView;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 行政区划接口的请求和响应（契约 contracts/openapi/sdp-biz-api.yaml 里 Region 开头的结构）。
 * 契约里必有的字段标了 REQUIRED；可以是 null 的字段照样返回，值是 null。
 * 枚举的常量名就是契约里的取值（小写），这样查询参数和请求体里都只认这几个写法。
 */
public final class RegionModels {

    private RegionModels() {
    }

    /** 契约的 RegionLevel。 */
    public enum LevelCode {
        province(RegionLevel.PROVINCE), city(RegionLevel.CITY), district(RegionLevel.DISTRICT);

        private final RegionLevel level;

        LevelCode(RegionLevel level) {
            this.level = level;
        }

        /** 请求里只认这三个小写的写法，不把数字当成第几个枚举值。 */
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        static LevelCode fromJson(String code) {
            return valueOf(code);
        }

        RegionLevel level() {
            return level;
        }

        static LevelCode of(RegionLevel level) {
            return values()[level.ordinal()];
        }
    }

    /** 契约的 RegionStatus。 */
    public enum StatusCode {
        enabled, disabled;

        static StatusCode of(RegionStatus status) {
            return status == RegionStatus.ENABLED ? enabled : disabled;
        }
    }

    /** 契约的 RegionDisclosure：对上游披露到不到这一级。最细到地级（需求 3.7、PG-O08）。 */
    public enum DisclosureCode {
        disclosed, finest, hidden;

        static DisclosureCode of(RegionLevel level) {
            return switch (level) {
                case PROVINCE -> disclosed;
                case CITY -> finest;
                case DISTRICT -> hidden;
            };
        }
    }

    /** 契约的 RegionSyncChangeType。 */
    public enum ChangeTypeCode {
        added, renamed, moved, disabled, reenabled;

        static ChangeTypeCode of(RegionSyncChangeType type) {
            return values()[type.ordinal()];
        }
    }

    /** 契约的 RegionSyncOrigin。 */
    public enum OriginCode {
        seed,
        /** import 是 Java 的保留字，常量换个名字，接口里的写法不变。 */
        @JsonProperty("import")
        imported;

        static OriginCode of(RegionSyncOrigin origin) {
            return origin == RegionSyncOrigin.SEED ? seed : imported;
        }
    }

    /** 契约的 RegionChangeObject。 */
    public enum ChangeObjectCode {
        region, warehouse;

        static ChangeObjectCode of(RegionChangeLogEntry.ObjectType type) {
            return type == RegionChangeLogEntry.ObjectType.REGION ? region : warehouse;
        }
    }

    /** 契约的 RegionChangeAction。 */
    public enum ChangeActionCode {
        create, update, enable, disable, merge, sync;

        static ChangeActionCode of(RegionChangeLogEntry.Action action) {
            return values()[action.ordinal()];
        }
    }

    /** 契约的 Region。 */
    public record RegionItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String regionCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String fullName,
            @Schema(requiredMode = RequiredMode.REQUIRED) LevelCode level,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String parentCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) StatusCode status) {

        static RegionItem of(RegionView view) {
            Region region = view.region();
            return new RegionItem(region.code(), region.name(), view.fullName(), LevelCode.of(region.level()),
                    region.parentCode(), StatusCode.of(region.status()));
        }
    }

    /** 契约的 RegionList。 */
    public record RegionList(@Schema(requiredMode = RequiredMode.REQUIRED) List<RegionItem> items) {
    }

    /** 契约的 RegionDetail。 */
    public record RegionDetail(
            @Schema(requiredMode = RequiredMode.REQUIRED) String regionCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String fullName,
            @Schema(requiredMode = RequiredMode.REQUIRED) LevelCode level,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String parentCode,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String parentName,
            @Schema(requiredMode = RequiredMode.REQUIRED) StatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String successorCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureCode disclosure,
            @Schema(requiredMode = RequiredMode.REQUIRED) int warehouseCount,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer enterpriseCount) {

        static RegionDetail of(RegionAdminService.Detail detail) {
            Region region = detail.view().region();
            // 在这个地区有仓库的企业数要等企业的仓库映射（T-M2-09）做出来以后才有
            return new RegionDetail(region.code(), region.name(), detail.view().fullName(),
                    LevelCode.of(region.level()), region.parentCode(), detail.parentName(),
                    StatusCode.of(region.status()), region.successorCode(), DisclosureCode.of(region.level()),
                    detail.warehouseCount(), null);
        }
    }

    /** 契约的 RegionSummary。 */
    public record RegionSummary(
            @Schema(requiredMode = RequiredMode.REQUIRED) int provinceCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int cityCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int districtCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) String version,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceNote,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean verified,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime syncedAt) {

        static RegionSummary of(RegionAdminService.Summary summary) {
            Map<RegionLevel, Integer> counts = summary.enabledByLevel();
            RegionSyncBatch latest = summary.latest();
            return new RegionSummary(counts.get(RegionLevel.PROVINCE), counts.get(RegionLevel.CITY),
                    counts.get(RegionLevel.DISTRICT), latest.version(), latest.sourceNote(),
                    latest.origin() == RegionSyncOrigin.IMPORT, ApiTimes.offset(latest.appliedAt()));
        }
    }

    /** 契约的 RegionSyncEntry。代码的写法、层级和上级对不对由比对的规则去查，报得出是哪个代码。 */
    public record SyncEntry(@NotNull String regionCode, @NotBlank @Size(max = 64) String name,
                            @NotNull LevelCode level, String parentCode) {
    }

    /** 契约的 RegionSyncRetire。 */
    public record SyncRetire(@NotNull String regionCode, String successorCode) {
    }

    /** 契约的 RegionSyncRequest。 */
    public record SyncRequest(
            @NotBlank @Size(max = 32) String version,
            @NotBlank @Size(max = 200) String sourceNote,
            @NotNull Boolean full,
            @NotNull @Size(max = RegionSyncInput.MAX_ENTRIES) List<@Valid @NotNull SyncEntry> items,
            @Size(max = RegionSyncInput.MAX_RETIRED) List<@Valid @NotNull SyncRetire> retired,
            String baseSyncId) {

        RegionSyncInput toInput() {
            List<RegionSyncInput.Entry> entries = items.stream().map(item -> new RegionSyncInput.Entry(
                    item.regionCode(), item.name(), item.level().level(), item.parentCode())).toList();
            List<RegionSyncInput.Retire> retires = retired == null ? List.of() : retired.stream()
                    .map(item -> new RegionSyncInput.Retire(item.regionCode(), item.successorCode())).toList();
            return new RegionSyncInput(version, sourceNote, full, entries, retires);
        }
    }

    /** 契约的 RegionSyncChange。 */
    public record SyncChange(
            @Schema(requiredMode = RequiredMode.REQUIRED) String regionCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) ChangeTypeCode changeType,
            @Schema(requiredMode = RequiredMode.REQUIRED) LevelCode level,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String oldName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String newName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String oldParentCode,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String newParentCode,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String successorCode,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer warehouseCount) {

        /**
         * @param warehouseCount 这个地区里的标准仓库数；只有比对的时候给，已经生效的批次里是 null
         */
        static SyncChange of(RegionSyncChange change, Integer warehouseCount) {
            return new SyncChange(change.regionCode(), ChangeTypeCode.of(change.type()),
                    LevelCode.of(change.level()), change.oldName(), change.newName(), change.oldParentCode(),
                    change.newParentCode(), change.successorCode(), warehouseCount);
        }
    }

    /** 契约的 RegionSyncDiff。 */
    public record SyncDiff(
            @Schema(requiredMode = RequiredMode.REQUIRED) String baseSyncId,
            @Schema(requiredMode = RequiredMode.REQUIRED) int addedCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int renamedCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int movedCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int disabledCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int reenabledCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int changeCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<SyncChange> changes,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean truncated) {

        static SyncDiff of(RegionSyncService.Preview preview) {
            List<RegionSyncChange> all = preview.plan().changes();
            List<SyncChange> shown = all.stream().limit(RegionSyncService.MAX_PREVIEW_CHANGES)
                    // 新增的代码里还不可能有仓库，不给数字
                    .map(change -> SyncChange.of(change, change.type() == RegionSyncChangeType.ADDED ? null
                            : preview.warehouseCounts().getOrDefault(change.regionCode(), 0)))
                    .toList();
            return new SyncDiff(Long.toString(preview.baseSyncId()),
                    preview.plan().count(RegionSyncChangeType.ADDED), preview.plan().count(RegionSyncChangeType.RENAMED),
                    preview.plan().count(RegionSyncChangeType.MOVED), preview.plan().count(RegionSyncChangeType.DISABLED),
                    preview.plan().count(RegionSyncChangeType.REENABLED), all.size(), shown,
                    all.size() > shown.size());
        }
    }

    /** 契约的 RegionSyncBatch。 */
    public record SyncBatch(
            @Schema(requiredMode = RequiredMode.REQUIRED) String syncId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String version,
            @Schema(requiredMode = RequiredMode.REQUIRED) OriginCode origin,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceNote,
            @Schema(requiredMode = RequiredMode.REQUIRED) int addedCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int renamedCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int movedCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int disabledCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int reenabledCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) String operatorName,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime appliedAt) {

        static SyncBatch of(RegionSyncBatch batch) {
            return new SyncBatch(Long.toString(batch.syncId()), batch.version(), OriginCode.of(batch.origin()),
                    batch.sourceNote(), batch.addedCount(), batch.renamedCount(), batch.movedCount(),
                    batch.disabledCount(), batch.reenabledCount(), batch.operatorName(),
                    ApiTimes.offset(batch.appliedAt()));
        }
    }

    /** 契约的 RegionSyncBatchPage。 */
    public record SyncBatchPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<SyncBatch> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static SyncBatchPage of(KeysetPage<RegionSyncBatch> page) {
            return new SyncBatchPage(page.items().stream().map(SyncBatch::of).toList(), page.nextCursor());
        }
    }

    /** 契约的 RegionSyncChangePage。 */
    public record SyncChangePage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<SyncChange> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static SyncChangePage of(KeysetPage<RegionSyncChange> page) {
            return new SyncChangePage(page.items().stream().map(change -> SyncChange.of(change, null)).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 RegionChangeLog。 */
    public record ChangeLog(
            @Schema(requiredMode = RequiredMode.REQUIRED) String logId,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime occurredAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) String operatorName,
            @Schema(requiredMode = RequiredMode.REQUIRED) ChangeObjectCode objectType,
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectName,
            @Schema(requiredMode = RequiredMode.REQUIRED) ChangeActionCode action,
            @Schema(requiredMode = RequiredMode.REQUIRED) String content,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String impact) {

        static ChangeLog of(RegionChangeLogEntry entry) {
            return new ChangeLog(Long.toString(entry.logId()), ApiTimes.offset(entry.occurredAt()),
                    entry.operatorName(), ChangeObjectCode.of(entry.objectType()), entry.objectId(),
                    entry.objectName(), ChangeActionCode.of(entry.action()), entry.content(), entry.impact());
        }
    }

    /** 契约的 RegionChangeLogPage。 */
    public record ChangeLogPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ChangeLog> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static ChangeLogPage of(KeysetPage<RegionChangeLogEntry> page) {
            return new ChangeLogPage(page.items().stream().map(ChangeLog::of).toList(), page.nextCursor());
        }
    }
}
