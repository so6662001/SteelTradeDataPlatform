package com.sdp.app.biz.masterchange;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.change.ChangeJson;
import com.sdp.masterdata.change.ChangeOp;
import com.sdp.masterdata.change.ChangeOpKind;
import com.sdp.masterdata.change.MasterChange;
import com.sdp.masterdata.change.MasterChangeImpact;
import com.sdp.masterdata.change.MasterChangeService.DraftCommand;
import com.sdp.masterdata.change.MasterChangeService.SubmitCommand;
import com.sdp.masterdata.change.MasterChangeStatus;
import com.sdp.masterdata.change.NormBackfillBatch;
import com.sdp.masterdata.change.NormBackfillItem;
import com.sdp.masterdata.change.NormBackfillService;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * 主数据变更流程接口的请求和响应（契约 contracts/openapi/sdp-biz-api.yaml 里 MasterChange、NormBackfill 开头的结构）。
 *
 * <p>操作的内容在契约里是一个把 28 种操作的字段并在一起的结构（{@link MasterChangeOpBody}），每种操作只用其中几个，
 * 用哪几个见 backend/README.md“主数据变更流程”。标识一律按文字传（雪花标识超出了页面上数字的精度）；
 * 枚举一律小写，模块那边不分大小写。
 */
public final class MasterChangeModels {

    /** 业务库的会话时区。库里读出来的时间不带时区，接口输出时带上。 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String ID = "^[0-9]{1,19}$";
    private static final String CATEGORY_CODE = "^[A-Z][A-Z0-9_]{0,31}$";
    private static final int TEXT = 512;
    private static final int LIST = 500;
    /** 调整受理范围：模块里是“大类编码 → 是否受理”，契约里是一个清单。 */
    private static final String ACCEPTED_BY_CODE = "acceptedByCode";
    private static final String ACCEPTANCE = "acceptance";

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {
    };

    private MasterChangeModels() {
    }

    private static <E extends Enum<E>> E lower(Class<E> type, Enum<?> value) {
        return Enum.valueOf(type, value.name().toLowerCase(Locale.ROOT));
    }

    private static OffsetDateTime zoned(LocalDateTime time) {
        return time == null ? null : time.atZone(ZONE).toOffsetDateTime();
    }

    private static String id(Long value) {
        return value == null ? null : Long.toString(value);
    }

    /** 路径里的标识不是数字时，按“不存在”处理。 */
    static long id(String text, ErrorCode notFound) {
        if (text == null || !text.matches(ID)) {
            throw new BizException(notFound);
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw new BizException(notFound, notFound.message(), e);
        }
    }

    // ---------------------------------------------------------------- 枚举

    /** 契约的 MasterChangeStatus（SM-25 的七个状态）。 */
    public enum MasterChangeStatusCode {
        draft, assessing, in_review, pending_effective, effective, rejected, withdrawn;

        MasterChangeStatus status() {
            return MasterChangeStatus.valueOf(name().toUpperCase(Locale.ROOT));
        }
    }

    /** 契约的 MasterChangeObject。 */
    public enum MasterChangeObjectCode {
        category, product, compat, spec_value, dn_map, merge_group, band, theory_weight, material, mill, brand
    }

    /** 契约的 MasterChangeOpKind：28 种操作。 */
    public enum MasterChangeOpKindCode {
        category_create, category_update, category_acceptance, product_create, product_update, product_move,
        compat_save, std_value_add, candidate_drop, std_value_status, alias_add, alias_remove, dn_entry_add,
        dn_entry_remove, merge_group_save, merge_group_dissolve, band_publish, theory_weight_save, grade_create,
        grade_update, grade_aliases, mill_create, mill_update, brand_create, brand_matching, brand_update,
        brand_link, brand_unlink;

        /** 请求里只认这些小写的写法，不把数字当成第几个枚举值。 */
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        static MasterChangeOpKindCode fromJson(String code) {
            return valueOf(code);
        }

        ChangeOpKind kind() {
            return ChangeOpKind.valueOf(name().toUpperCase(Locale.ROOT));
        }
    }

    /** 契约的 MasterChangeHistoryTreatment：历史数据怎么办。 */
    public enum MasterChangeHistoryCode {
        none, no_recalc, never_recalc, recalc_on_request, layer_open, backfill_batch
    }

    /** 契约的 NormBackfillBatchStatus。 */
    public enum NormBackfillBatchStatusCode {
        pending, running, published, check_failed
    }

    /** 契约的 NormBackfillFrequency。 */
    public enum NormBackfillFrequencyCode {
        ten_day, monthly, quarterly
    }

    // ---------------------------------------------------------------- 操作

    /** 契约的 MasterChangeOpAcceptance。 */
    public record MasterChangeOpAcceptance(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Pattern(regexp = CATEGORY_CODE) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Boolean accepted) {
    }

    /** 契约的 MasterChangeOpConversion。 */
    public record MasterChangeOpConversion(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotBlank @Size(max = 32) String uploadUnit,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull BigDecimal factor) {
    }

    /** 契约的 MasterChangeOpQuantity。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MasterChangeOpQuantity(
            @Size(max = 32) String unit,
            @Size(max = LIST) List<@Valid @NotNull MasterChangeOpConversion> conversions) {
    }

    /** 契约的 MasterChangeOpDim2。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MasterChangeOpDim2(@Size(max = 32) String type, @Size(max = 32) String basis) {
    }

    /** 契约的 MasterChangeOpCompatRule。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MasterChangeOpCompatRule(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotBlank @Size(max = 64) String materialCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotBlank @Size(max = 32) String verdict,
            @Size(max = TEXT) String specRange,
            @Size(max = 32) String handling) {
    }

    /** 契约的 MasterChangeOpBand。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MasterChangeOpBand(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotBlank @Size(max = 64) String name,
            BigDecimal lower,
            @Size(max = LIST) List<@NotBlank @Size(max = 64) String> members) {
    }

    /**
     * 契约的 MasterChangeOpBody：28 种操作的字段并在一起，每种操作只用其中几个。没有用到的不传，输出时也不带。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MasterChangeOpBody(
            @Pattern(regexp = ID) String categoryId,
            @Pattern(regexp = CATEGORY_CODE) String categoryCode,
            @Size(max = 64) String code,
            @Size(max = 128) String name,
            Boolean steel,
            @Size(max = 32) String measureType,
            Boolean accepted,
            @Min(1) @Max(9) Integer targetDepth,
            @Min(0) @Max(1_000_000) Integer sortNo,
            @Size(max = 32) String status,
            @Size(max = LIST) List<@Valid @NotNull MasterChangeOpAcceptance> acceptance,
            @Pattern(regexp = ID) String productId,
            @Pattern(regexp = ID) String referenceProductId,
            @Size(max = 32) String templateCode,
            @Size(max = 32) String quantityUnit,
            @Size(max = LIST) List<@Valid @NotNull MasterChangeOpConversion> conversions,
            @Valid MasterChangeOpQuantity quantity,
            @Valid MasterChangeOpDim2 dim2,
            @Min(1) @Max(9) Integer depth,
            @Pattern(regexp = ID) String targetCategoryId,
            @Pattern(regexp = CATEGORY_CODE) String targetCategoryCode,
            @Size(max = LIST) List<@Valid @NotNull MasterChangeOpCompatRule> rules,
            @Pattern(regexp = ID) String dimId,
            @Size(max = 64) String value,
            @Size(max = 64) String displayName,
            @Size(max = 128) String pendingText,
            @Min(0) Integer enterpriseCount,
            @Pattern(regexp = ID) String valueId,
            Boolean enabled,
            @Size(max = 128) String aliasText,
            @Pattern(regexp = ID) String enterpriseId,
            Boolean fromPending,
            @Pattern(regexp = ID) String aliasId,
            @Size(max = 32) String dnCode,
            @Size(max = 32) String kind,
            @Size(max = 128) String text,
            @Pattern(regexp = ID) String mapId,
            @Size(max = 32) String family,
            @Pattern(regexp = ID) String groupId,
            @Size(max = LIST) List<@NotBlank @Size(max = 64) String> members,
            @Size(max = 50) List<@Valid @NotNull MasterChangeOpBand> bands,
            @Size(max = 64) String modelCode,
            BigDecimal kgPerMeter,
            @Size(max = 64) String standard,
            @Pattern(regexp = ID) String gradeId,
            @Size(max = 64) String steelFamily,
            @Size(max = 64) String gbGrade,
            @Size(max = 64) String astmGrade,
            @Size(max = 64) String jisGrade,
            @Size(max = 64) String enGrade,
            @Size(max = LIST) List<@NotBlank @Size(max = 64) String> aliases,
            @Pattern(regexp = ID) String millId,
            @Size(max = 128) String groupName,
            @Pattern(regexp = ID) String brandId,
            @Size(max = LIST) List<@NotNull @Pattern(regexp = CATEGORY_CODE) String> categoryCodes,
            @Size(max = TEXT) String linkNote,
            @Pattern(regexp = ID) String ownerEnterpriseId,
            @Size(max = TEXT) String ownerBasis) {

        /** 变成模块要的“字段名 → 值”，没给的字段不带。 */
        Map<String, Object> toMap() {
            Map<String, Object> map = MAPPER.convertValue(this, MAP);
            if (acceptance != null) {
                Map<String, Boolean> acceptedByCode = new LinkedHashMap<>();
                acceptance.forEach(row -> acceptedByCode.put(row.categoryCode(), row.accepted()));
                map.remove(ACCEPTANCE);
                map.put(ACCEPTED_BY_CODE, acceptedByCode);
            }
            return map;
        }

        static MasterChangeOpBody of(Map<String, Object> body) {
            Map<String, Object> map = new LinkedHashMap<>(body);
            if (map.remove(ACCEPTED_BY_CODE) instanceof Map<?, ?> acceptedByCode) {
                List<Map<String, Object>> acceptance = new ArrayList<>();
                acceptedByCode.forEach((code, accepted) -> acceptance.add(Map.of("categoryCode", String.valueOf(code),
                        "accepted", Boolean.parseBoolean(String.valueOf(accepted)))));
                map.put(ACCEPTANCE, acceptance);
            }
            return MAPPER.convertValue(map, MasterChangeOpBody.class);
        }
    }

    /** 契约的 MasterChangeOp。 */
    public record MasterChangeOp(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull MasterChangeOpKindCode kind,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Valid MasterChangeOpBody body) {

        ChangeOp toOp() {
            return new ChangeOp(kind.kind(), body.toMap());
        }

        static MasterChangeOp of(ChangeOp op) {
            return new MasterChangeOp(lower(MasterChangeOpKindCode.class, op.kind()), MasterChangeOpBody.of(op.body()));
        }
    }

    // ---------------------------------------------------------------- 请求

    /** 契约的 MasterChangeDraftRequest。 */
    public record MasterChangeDraftRequest(
            @Pattern(regexp = CATEGORY_CODE) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotBlank @Size(max = 128) String target,
            @Size(max = TEXT) String content,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotEmpty @Size(max = ChangeJson.MAX_OPS)
            List<@Valid @NotNull MasterChangeOp> ops) {

        DraftCommand toCommand() {
            return new DraftCommand(categoryCode, target, content, ops.stream().map(MasterChangeOp::toOp).toList());
        }
    }

    /** 契约的 MasterChangeUpdateRequest。 */
    public record MasterChangeUpdateRequest(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Min(1) Integer revision,
            @Pattern(regexp = CATEGORY_CODE) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotBlank @Size(max = 128) String target,
            @Size(max = TEXT) String content,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotEmpty @Size(max = ChangeJson.MAX_OPS)
            List<@Valid @NotNull MasterChangeOp> ops) {

        DraftCommand toCommand() {
            return new DraftCommand(categoryCode, target, content, ops.stream().map(MasterChangeOp::toOp).toList());
        }
    }

    /** 契约的 MasterChangeSubmitRequest。 */
    public record MasterChangeSubmitRequest(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotBlank @Size(max = 500) String reason,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull LocalDate effectiveDate,
            Boolean recalcRequested,
            Boolean impactAcked) {

        SubmitCommand toCommand() {
            return new SubmitCommand(reason, effectiveDate, Boolean.TRUE.equals(recalcRequested),
                    Boolean.TRUE.equals(impactAcked));
        }
    }

    /** 契约的 MasterChangeApproveRequest。 */
    public record MasterChangeApproveRequest(@Size(max = 500) String comment) {
    }

    /** 契约的 MasterChangeRejectRequest。 */
    public record MasterChangeRejectRequest(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotBlank @Size(max = 500) String comment) {
    }

    // ---------------------------------------------------------------- 变更单

    /** 契约的 MasterChangeSummary：列表里的一行。 */
    public record MasterChangeSummary(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) MasterChangeObjectCode objectType,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String target,
            @Schema(requiredMode = RequiredMode.REQUIRED) String content,
            @Schema(requiredMode = RequiredMode.REQUIRED) MasterChangeStatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean permissionChange,
            @Schema(requiredMode = RequiredMode.REQUIRED) String submitterName,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean mine,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime createdAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) OffsetDateTime submittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) LocalDate effectiveDate,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String reviewerName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) OffsetDateTime activatedAt) {

        static MasterChangeSummary of(MasterChange change, Function<String, String> categoryName, long currentUserId) {
            return new MasterChangeSummary(Long.toString(change.changeId()), change.changeNo(),
                    lower(MasterChangeObjectCode.class, change.objectType()), change.categoryCode(),
                    change.categoryCode() == null ? null : categoryName.apply(change.categoryCode()), change.target(),
                    change.content(), lower(MasterChangeStatusCode.class, change.status()), change.permissionChange(),
                    change.submitterName(), change.submitterId() == currentUserId, zoned(change.createdAt()),
                    zoned(change.submittedAt()), change.effectiveDate(), change.reviewerName(),
                    zoned(change.activatedAt()));
        }
    }

    /** 契约的 MasterChangePage。 */
    public record MasterChangePage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<MasterChangeSummary> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static MasterChangePage of(KeysetPage<MasterChange> page, Function<String, String> categoryName,
                long currentUserId) {
            return new MasterChangePage(page.items().stream()
                    .map(change -> MasterChangeSummary.of(change, categoryName, currentUserId)).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 MasterChangeDetail。 */
    public record MasterChangeDetail(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) MasterChangeObjectCode objectType,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String target,
            @Schema(requiredMode = RequiredMode.REQUIRED) String content,
            @Schema(requiredMode = RequiredMode.REQUIRED) MasterChangeStatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean permissionChange,
            @Schema(requiredMode = RequiredMode.REQUIRED) int revision,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<MasterChangeOp> ops,
            @JsonInclude(JsonInclude.Include.NON_NULL) MasterChangeImpactView impact,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) OffsetDateTime assessedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String reason,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) LocalDate effectiveDate,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean recalcRequested,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean impactAcked,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer noticeDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) String submitterName,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean mine,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime createdAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) OffsetDateTime submittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String reviewerName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) OffsetDateTime reviewedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String reviewComment,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) OffsetDateTime withdrawnAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) OffsetDateTime activatedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String applyError) {

        static MasterChangeDetail of(MasterChange change, List<ChangeOp> ops, MasterChangeImpact impact,
                Function<String, String> categoryName, long currentUserId) {
            return new MasterChangeDetail(Long.toString(change.changeId()), change.changeNo(),
                    lower(MasterChangeObjectCode.class, change.objectType()), change.categoryCode(),
                    change.categoryCode() == null ? null : categoryName.apply(change.categoryCode()), change.target(),
                    change.content(), lower(MasterChangeStatusCode.class, change.status()), change.permissionChange(),
                    change.revision(), ops.stream().map(MasterChangeOp::of).toList(),
                    impact == null ? null : MasterChangeImpactView.of(impact), zoned(change.assessedAt()),
                    change.reason(), change.effectiveDate(), change.recalcRequested(), change.impactAcked(),
                    change.noticeDays(), change.submitterName(), change.submitterId() == currentUserId,
                    zoned(change.createdAt()), zoned(change.submittedAt()), change.reviewerName(),
                    zoned(change.reviewedAt()), change.reviewComment(), zoned(change.withdrawnAt()),
                    zoned(change.activatedAt()), change.applyError());
        }
    }

    /** 契约的 MasterChangeDiscarded。 */
    public record MasterChangeDiscarded(@Schema(requiredMode = RequiredMode.REQUIRED) String changeId) {
    }

    // ---------------------------------------------------------------- 影响评估

    /** 契约的 MasterChangeImpactRow。 */
    public record MasterChangeImpactRow(
            @Schema(requiredMode = RequiredMode.REQUIRED) String item,
            @Schema(requiredMode = RequiredMode.REQUIRED) String before,
            @Schema(requiredMode = RequiredMode.REQUIRED) String after,
            @Schema(requiredMode = RequiredMode.REQUIRED) String note) {
    }

    /** 契约的 MasterChangeImpactHistory。 */
    public record MasterChangeImpactHistory(
            @Schema(requiredMode = RequiredMode.REQUIRED) MasterChangeHistoryCode treatment,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label,
            @Schema(requiredMode = RequiredMode.REQUIRED) String detail) {
    }

    /** 契约的 MasterChangeImpactObject。 */
    public record MasterChangeImpactObject(
            @Schema(requiredMode = RequiredMode.REQUIRED) String object,
            @Schema(requiredMode = RequiredMode.REQUIRED) int count,
            @Schema(requiredMode = RequiredMode.REQUIRED) String unit,
            @Schema(requiredMode = RequiredMode.REQUIRED) String change) {
    }

    /** 契约的 MasterChangeImpactMill。 */
    public record MasterChangeImpactMill(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> ownProducts,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> before,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> after,
            @Schema(requiredMode = RequiredMode.REQUIRED) String note,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean loss) {
    }

    /** 契约的 MasterChangeImpactPermission。 */
    public record MasterChangeImpactPermission(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<MasterChangeImpactObject> objects,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<MasterChangeImpactMill> mills,
            @Schema(requiredMode = RequiredMode.REQUIRED) String summary,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> losses,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> categoryCodes,
            @Schema(requiredMode = RequiredMode.REQUIRED) int noticeDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate earliestEffectiveDate) {
    }

    /** 契约的 MasterChangeImpactBackfill。 */
    public record MasterChangeImpactBackfill(
            @Schema(requiredMode = RequiredMode.REQUIRED) int opIndex,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeType,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String productName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeText,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String targetSpec) {
    }

    /** 契约的 MasterChangeImpact。 */
    public record MasterChangeImpactView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<MasterChangeImpactRow> rows,
            @Schema(requiredMode = RequiredMode.REQUIRED) MasterChangeImpactHistory history,
            @Schema(requiredMode = RequiredMode.REQUIRED) String downstream,
            @Schema(requiredMode = RequiredMode.REQUIRED) String version,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> warnings,
            @JsonInclude(JsonInclude.Include.NON_NULL) MasterChangeImpactPermission permission,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<MasterChangeImpactBackfill> backfill) {

        static MasterChangeImpactView of(MasterChangeImpact impact) {
            MasterChangeImpact.Permission p = impact.permission();
            return new MasterChangeImpactView(
                    impact.rows().stream().map(row -> new MasterChangeImpactRow(row.item(), text(row.before()),
                            text(row.after()), text(row.note()))).toList(),
                    new MasterChangeImpactHistory(lower(MasterChangeHistoryCode.class, impact.history().treatment()),
                            impact.history().treatment().label(), text(impact.history().detail())),
                    text(impact.downstream()), text(impact.version()), impact.warnings(),
                    p == null ? null : new MasterChangeImpactPermission(
                            p.objects().stream().map(o -> new MasterChangeImpactObject(o.object(), o.count(), o.unit(),
                                    text(o.change()))).toList(),
                            p.mills().stream().map(m -> new MasterChangeImpactMill(Long.toString(m.enterpriseId()),
                                    m.name(), m.ownProducts(), m.before(), m.after(), text(m.note()), m.loss())).toList(),
                            text(p.summary()), p.losses(), p.categoryCodes(), p.noticeDays(),
                            p.earliestEffectiveDate()),
                    impact.backfill().stream().map(b -> new MasterChangeImpactBackfill(b.opIndex(),
                            b.changeType().toLowerCase(Locale.ROOT), b.productId() == 0 ? null : id(b.productId()),
                            b.productName(), b.changeText(), b.targetSpec())).toList());
        }

        private static String text(String value) {
            return value == null ? "" : value;
        }
    }

    // ---------------------------------------------------------------- 归一回补批次

    /** 契约的 NormBackfillBatch。 */
    public record NormBackfillBatchView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String batchId,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate effectiveDate,
            @Schema(requiredMode = RequiredMode.REQUIRED) NormBackfillBatchStatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) OffsetDateTime startedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) OffsetDateTime finishedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String note) {

        static NormBackfillBatchView of(NormBackfillBatch batch) {
            return new NormBackfillBatchView(Long.toString(batch.batchId()), batch.effectiveDate(),
                    lower(NormBackfillBatchStatusCode.class, batch.status()), zoned(batch.startedAt()),
                    zoned(batch.finishedAt()), batch.note());
        }
    }

    /** 契约的 NormBackfillBatchPage。 */
    public record NormBackfillBatchPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<NormBackfillBatchView> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static NormBackfillBatchPage of(KeysetPage<NormBackfillBatch> page) {
            return new NormBackfillBatchPage(page.items().stream().map(NormBackfillBatchView::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 NormBackfillOverview。 */
    public record NormBackfillOverview(
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate nextEffectiveDate,
            @Schema(requiredMode = RequiredMode.REQUIRED) NormBackfillFrequencyCode frequency,
            @Schema(requiredMode = RequiredMode.REQUIRED) int minBackfillBatch,
            @Schema(requiredMode = RequiredMode.REQUIRED) int k,
            @JsonInclude(JsonInclude.Include.NON_NULL) NormBackfillBatchView batch,
            @Schema(requiredMode = RequiredMode.REQUIRED) int itemCount) {

        static NormBackfillOverview of(NormBackfillService.Overview overview) {
            return new NormBackfillOverview(overview.nextEffectiveDate(),
                    NormBackfillFrequencyCode.valueOf(overview.frequency().toLowerCase(Locale.ROOT)),
                    overview.minBackfillBatch(), overview.k(),
                    overview.batch().map(NormBackfillBatchView::of).orElse(null), overview.itemCount());
        }
    }

    /**
     * 契约的 NormBackfillItem。涉及企业数、影响行数和回补结果要等批次执行（T-M4-10）才有，之前是 null，
     * 不返回 0：0 会被当成“没有企业涉及”。
     */
    public record NormBackfillItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String itemId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String batchId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeType,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String productName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeText,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String targetSpec,
            @Schema(requiredMode = RequiredMode.REQUIRED) String handlerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String reviewerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime reviewedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate changeEffectiveDate,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean changeActivated,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String carriedFromBatchId,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer enterpriseCount,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Long rowCount,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String doneNote,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String missNote) {

        static NormBackfillItemView of(NormBackfillItem item) {
            return new NormBackfillItemView(Long.toString(item.itemId()), Long.toString(item.batchId()),
                    Long.toString(item.changeId()), item.changeNo(), item.changeType().toLowerCase(Locale.ROOT),
                    item.productId() == 0 ? null : Long.toString(item.productId()), item.productName(),
                    item.changeText(), item.targetSpec(), item.handlerName(), item.reviewerName(),
                    zoned(item.reviewedAt()), item.changeEffectiveDate(), item.dimLogId() != null,
                    id(item.carriedFromBatchId()), item.enterpriseCount(), item.rowCount(), item.doneNote(),
                    item.missNote());
        }
    }

    /** 契约的 NormBackfillItemPage。 */
    public record NormBackfillItemPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<NormBackfillItemView> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static NormBackfillItemPage of(KeysetPage<NormBackfillItem> page) {
            return new NormBackfillItemPage(page.items().stream().map(NormBackfillItemView::of).toList(),
                    page.nextCursor());
        }
    }
}
