package com.sdp.app.biz.region;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.sdp.masterdata.region.Warehouse;
import com.sdp.masterdata.region.WarehouseCommands;
import com.sdp.masterdata.region.WarehouseStatus;
import com.sdp.masterdata.region.WarehouseView;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 标准仓库接口的请求和响应（契约 contracts/openapi/sdp-biz-api.yaml 里 Warehouse 开头的结构）。
 * 写法同 {@link RegionModels}。
 *
 * <p>企业数、映射条数、映射率这几个数要等企业的仓库映射（T-M2-09）做出来以后才有，现在一律返回 null，
 * 不返回 0：0 会被当成“没有企业在用”。
 */
public final class WarehouseModels {

    private static final String REGION_CODE = "^[0-9]{6}$";

    private WarehouseModels() {
    }

    /** 契约的 WarehouseStatus。 */
    public enum StatusCode {
        enabled(WarehouseStatus.ENABLED), disabled(WarehouseStatus.DISABLED), merged(WarehouseStatus.MERGED);

        private final WarehouseStatus status;

        StatusCode(WarehouseStatus status) {
            this.status = status;
        }

        WarehouseStatus status() {
            return status;
        }

        static StatusCode of(WarehouseStatus status) {
            return values()[status.ordinal()];
        }
    }

    /** 契约的 WarehouseEditableStatus：新增、修改时只能选启用或停用，已合并只能由合并得到。 */
    public enum EditableStatusCode {
        enabled(WarehouseStatus.ENABLED), disabled(WarehouseStatus.DISABLED);

        private final WarehouseStatus status;

        EditableStatusCode(WarehouseStatus status) {
            this.status = status;
        }

        /** 请求里只认这两个小写的写法，不把数字当成第几个枚举值。 */
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        static EditableStatusCode fromJson(String code) {
            return valueOf(code);
        }

        WarehouseStatus status() {
            return status;
        }
    }

    /** 契约的 Warehouse。 */
    public record WarehouseItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String warehouseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String warehouseCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String address,
            @Schema(requiredMode = RequiredMode.REQUIRED) String provinceCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String provinceName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String cityCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String cityName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String districtCode,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String districtName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String regionName,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> aliases,
            @Schema(requiredMode = RequiredMode.REQUIRED) int aliasCount,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer enterpriseCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) StatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean suspectedDuplicate,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String duplicateOfId,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String mergedIntoId,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime updatedAt) {

        static WarehouseItem of(WarehouseView view) {
            Warehouse row = view.warehouse();
            return new WarehouseItem(Long.toString(row.warehouseId()), row.warehouseCode(), row.name(),
                    row.address(), row.provinceCode(), view.province() == null ? "" : view.province().name(),
                    row.cityCode(), view.cityName(), row.districtCode(),
                    view.district() == null ? null : view.district().name(), view.regionName(), view.aliases(),
                    view.aliases().size(), null, StatusCode.of(row.status()), row.dupOfId() != null,
                    row.dupOfId() == null ? null : Long.toString(row.dupOfId()),
                    row.mergedIntoId() == null ? null : Long.toString(row.mergedIntoId()),
                    ApiTimes.offset(row.updatedAt()));
        }
    }

    /** 契约的 WarehousePage。 */
    public record WarehousePage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<WarehouseItem> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean keywordTruncated) {

        static WarehousePage of(WarehouseCommands.Page page) {
            return new WarehousePage(page.items().stream().map(WarehouseItem::of).toList(), page.nextCursor(),
                    page.keywordTruncated());
        }
    }

    /** 契约的 WarehouseCreateRequest。 */
    public record CreateRequest(
            @NotBlank @Size(max = WarehouseCommands.MAX_NAME_LENGTH) String name,
            @NotNull @Pattern(regexp = REGION_CODE) String cityCode,
            @Pattern(regexp = REGION_CODE) String districtCode,
            @Size(max = WarehouseCommands.MAX_ADDRESS_LENGTH) String address,
            @Size(max = WarehouseCommands.MAX_ALIASES)
            List<@NotBlank @Size(max = WarehouseCommands.MAX_NAME_LENGTH) String> aliases,
            EditableStatusCode status) {

        WarehouseCommands.Create toCommand() {
            return new WarehouseCommands.Create(name, cityCode, districtCode, address, aliases,
                    status == null ? null : status.status());
        }
    }

    /** 契约的 WarehouseUpdateRequest。所在地区不在里面：建好以后不能改。 */
    public record UpdateRequest(
            @NotBlank @Size(max = WarehouseCommands.MAX_NAME_LENGTH) String name,
            @NotNull @Size(max = WarehouseCommands.MAX_ADDRESS_LENGTH) String address,
            @NotNull @Size(max = WarehouseCommands.MAX_ALIASES)
            List<@NotBlank @Size(max = WarehouseCommands.MAX_NAME_LENGTH) String> aliases,
            @NotNull EditableStatusCode status) {

        WarehouseCommands.Update toCommand() {
            return new WarehouseCommands.Update(name, address, aliases, status.status());
        }
    }

    /** 契约的 WarehouseMergeRequest。 */
    public record MergeRequest(@NotBlank String targetId) {
    }

    /** 契约的 WarehouseMergePreview。 */
    public record MergePreview(
            @Schema(requiredMode = RequiredMode.REQUIRED) WarehouseItem source,
            @Schema(requiredMode = RequiredMode.REQUIRED) WarehouseItem target,
            @Schema(requiredMode = RequiredMode.REQUIRED) int aliasMoveCount,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer enterpriseCount,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer mappingCount,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer historyRowCount) {

        static MergePreview of(WarehouseCommands.MergePreview preview) {
            return new MergePreview(WarehouseItem.of(preview.source()), WarehouseItem.of(preview.target()),
                    preview.aliasMoveCount(), null, null, null);
        }
    }

    /** 契约的 WarehouseSummary。 */
    public record Summary(
            @Schema(requiredMode = RequiredMode.REQUIRED) int total,
            @Schema(requiredMode = RequiredMode.REQUIRED) int enabledCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int suspectedCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int disabledCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int mergedCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int aliasCount,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal mappingRate,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer pendingMappingCount) {

        static Summary of(WarehouseCommands.Summary summary) {
            return new Summary(summary.enabled() + summary.disabled(), summary.enabled(), summary.suspected(),
                    summary.disabled(), summary.merged(), summary.aliasCount(), null, null);
        }
    }
}
