package com.sdp.app.downstream.uploadrule;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.access.AccessTime;
import com.sdp.access.rule.UploadRuleCondition;
import com.sdp.access.rule.UploadRuleConditions;
import com.sdp.access.rule.UploadRuleDataType;
import com.sdp.access.rule.UploadRuleDim;
import com.sdp.access.rule.UploadRuleErrorCode;
import com.sdp.access.rule.UploadRuleMode;
import com.sdp.access.rule.UploadRuleOp;
import com.sdp.access.rule.UploadRuleService;
import com.sdp.access.rule.UploadRuleService.Dimensions;
import com.sdp.access.rule.UploadRuleService.Overview;
import com.sdp.access.rule.UploadRuleService.VersionView;
import com.sdp.access.rule.UploadRuleStatus;
import com.sdp.access.rule.UploadRuleTrial;
import com.sdp.access.rule.UploadRuleTrialSource;
import com.sdp.access.rule.UploadRuleVersion;
import com.sdp.common.error.BizException;
import com.sdp.common.paging.KeysetPage;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 下游经销端“上传条件规则”页的接口收的和返回的内容（契约里 UploadRule 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。枚举直接用模块里的：
 * 模块里加了取值而契约没跟上，契约一致性测试会失败。
 *
 * <p>请求里的字段只要求“有”（没有报 2002）；条件写得对不对由模块按业务规则拒绝（3969），页面拿到的是具体哪一条哪里不对。
 * 修改人只给姓名和角色，不给用户标识；企业标识哪里都不出现。
 */
final class DownstreamUploadRuleViews {

    private DownstreamUploadRuleViews() {
    }

    /** 契约的 UploadRuleCondition。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ConditionItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleMode mode,
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleDim dim,
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleOp op,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> values,
            List<String> labels,
            @Schema(requiredMode = RequiredMode.REQUIRED) String text) {

        static ConditionItem of(UploadRuleCondition each) {
            return new ConditionItem(each.mode(), each.dim(), each.op(), each.values(),
                    each.labels().isEmpty() ? null : each.labels(), UploadRuleConditions.sentence(each));
        }

        static List<ConditionItem> of(List<UploadRuleCondition> conditions) {
            return conditions.stream().map(ConditionItem::of).toList();
        }
    }

    /** 契约的 UploadRuleConditionInput。 */
    record ConditionInput(@NotNull UploadRuleMode mode, @NotNull UploadRuleDim dim, @NotNull UploadRuleOp op,
                          @NotNull List<String> values, List<String> labels) {

        /** 取值里的 null 在这里拦下（模块的条件对象不收 null），别的都交给模块去校验。 */
        UploadRuleCondition toCondition() {
            if (values.stream().anyMatch(Predicate.isEqual(null))) {
                throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID,
                        "上传条件不对：“" + dim.label() + "”的取值不能为空");
            }
            List<String> names = labels == null ? List.of()
                    : labels.stream().map(label -> label == null ? "" : label).toList();
            return new UploadRuleCondition(mode, dim, op, values, names);
        }
    }

    /** 契约的 UploadRuleDraftRequest。条件多了、写得不对由模块拒绝。 */
    record DraftRequest(@NotNull UploadRuleDataType dataType, @NotNull List<@NotNull @Valid ConditionInput> conditions) {

        List<UploadRuleCondition> toConditions() {
            return conditions.stream().map(ConditionInput::toCondition).toList();
        }
    }

    /** 契约的 UploadRuleTrialRequest。 */
    record TrialRequest(@NotNull UploadRuleDataType dataType) {
    }

    /** 契约的 UploadRuleSaveRequest。 */
    record SaveRequest(@NotNull UploadRuleDataType dataType, @NotNull UploadRuleService.Timing timing,
                       OffsetDateTime effectiveAt, @Size(max = UploadRuleService.MAX_NOTE_LENGTH) String note) {
    }

    /** 契约的 UploadRuleVersion。草稿不给版本号：取消待生效变回来的草稿，原来的版本号不再用。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record VersionItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String versionId,
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleDataType dataType,
            Integer versionNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ConditionItem> conditions,
            @Schema(requiredMode = RequiredMode.REQUIRED) String text,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean trialed,
            Integer rollbackOfVersionNo,
            String changeSummary,
            String changeNote,
            OffsetDateTime effectiveAt,
            String editedByName,
            String editedByRole,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime editedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean cancellable,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canRollback) {

        static VersionItem of(VersionView view) {
            UploadRuleVersion version = view.version();
            boolean draft = view.status() == UploadRuleStatus.DRAFT;
            return new VersionItem(String.valueOf(version.versionId()), version.dataType(),
                    draft ? null : version.versionNo(), view.status(), ConditionItem.of(version.conditions()),
                    UploadRuleConditions.describeAll(version.conditions()), version.trialed(),
                    version.rollbackOfVersionNo(), draft ? null : version.changeSummary(),
                    draft ? null : version.changeNote(), AccessTime.offset(version.effectiveAt()),
                    version.editedByName(), version.editedByRole(), AccessTime.offset(version.editedAt()),
                    view.cancellable(), view.canRollback());
        }

        static VersionItem orNull(VersionView view) {
            return view == null ? null : of(view);
        }
    }

    /** 契约的 UploadRuleOverview。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record OverviewView(
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleDataType dataType,
            VersionItem effective,
            VersionItem pending,
            VersionItem draft,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ConditionItem> draftAdded,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ConditionItem> draftRemoved) {

        static OverviewView of(Overview overview) {
            return new OverviewView(overview.dataType(), VersionItem.orNull(overview.effective()),
                    VersionItem.orNull(overview.pending()), VersionItem.orNull(overview.draft()),
                    ConditionItem.of(overview.draftAdded()), ConditionItem.of(overview.draftRemoved()));
        }
    }

    /** 契约的 UploadRuleDimensionOption。 */
    record DimensionOption(
            @Schema(requiredMode = RequiredMode.REQUIRED) String value,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label) {
    }

    /** 契约的 UploadRuleDimension。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record DimensionItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleDim dim,
            @Schema(requiredMode = RequiredMode.REQUIRED) String apiName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label,
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleDim.Kind kind,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<UploadRuleMode> modes,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<UploadRuleOp> ops,
            String unit,
            String template,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean erpOnlyInDailySummary,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean checked,
            List<DimensionOption> options) {

        static DimensionItem of(UploadRuleDim dim, UploadRuleDataType dataType, boolean checked) {
            List<DimensionOption> options = new ArrayList<>();
            UploadRuleConditions.fixedOptions(dim)
                    .forEach((value, label) -> options.add(new DimensionOption(value, label)));
            return new DimensionItem(dim, dim.apiName(), dim.label(), dim.kind(), dim.modes(), dim.ops(), dim.unit(),
                    dim.template(), dataType == UploadRuleDataType.SALES && dim.erpOnlyInDailySummary(), checked,
                    options.isEmpty() ? null : options);
        }
    }

    /** 契约的 UploadRuleDimensions。 */
    record DimensionsView(
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleDataType dataType,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean nonSteelOnly,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxConditions,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxValues,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxValueLength,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionItem> items) {

        /** @param checked 一个维度的取值平台核对不核对 */
        static DimensionsView of(Dimensions dimensions, Predicate<UploadRuleDim> checked) {
            return new DimensionsView(dimensions.dataType(), dimensions.nonSteelOnly(),
                    UploadRuleConditions.MAX_CONDITIONS, UploadRuleConditions.MAX_VALUES,
                    UploadRuleConditions.MAX_VALUE_LENGTH,
                    dimensions.dims().stream()
                            .map(dim -> DimensionItem.of(dim, dimensions.dataType(), checked.test(dim))).toList());
        }
    }

    /** 契约的 UploadRuleTrialUnavailableReason。模块里是字符串，这里只认下面这些。 */
    enum TrialUnavailableReason {
        NO_DATA_SOURCE;

        static TrialUnavailableReason of(String reason) {
            return reason == null ? null : valueOf(reason);
        }
    }

    /** 契约的 UploadRuleTrialSteelItem。 */
    record TrialSteelItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String productName,
            @Schema(requiredMode = RequiredMode.REQUIRED) long uploadedRows,
            @Schema(requiredMode = RequiredMode.REQUIRED) BigDecimal uploadedTons,
            @Schema(requiredMode = RequiredMode.REQUIRED) long droppedRows,
            @Schema(requiredMode = RequiredMode.REQUIRED) BigDecimal droppedTons) {

        static TrialSteelItem of(UploadRuleTrialSource.SteelItem each) {
            return new TrialSteelItem(each.categoryName(), each.productName(), each.uploadedRows(),
                    each.uploadedTons(), each.droppedRows(), each.droppedTons());
        }
    }

    /** 契约的 UploadRuleTrialQuantityItem。 */
    record TrialQuantityItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String productName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String unit,
            @Schema(requiredMode = RequiredMode.REQUIRED) long uploadedRows,
            @Schema(requiredMode = RequiredMode.REQUIRED) BigDecimal uploadedQuantity,
            @Schema(requiredMode = RequiredMode.REQUIRED) long droppedRows,
            @Schema(requiredMode = RequiredMode.REQUIRED) BigDecimal droppedQuantity) {

        static TrialQuantityItem of(UploadRuleTrialSource.QuantityItem each) {
            return new TrialQuantityItem(each.categoryName(), each.productName(), each.unit(), each.uploadedRows(),
                    each.uploadedQuantity(), each.droppedRows(), each.droppedQuantity());
        }
    }

    /** 契约的 UploadRuleTrialImpact。算不了的时候没有 steel、nonSteel：不拿空列表、0 冒充算出来的结果。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record TrialImpactView(
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean available,
            TrialUnavailableReason unavailableReason,
            @Schema(requiredMode = RequiredMode.REQUIRED) int lookbackDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate from,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate to,
            List<TrialSteelItem> steel,
            List<TrialQuantityItem> nonSteel) {

        static TrialImpactView of(UploadRuleTrial.ImpactPart part) {
            boolean computed = part.available() && part.numbers() != null;
            return new TrialImpactView(computed, TrialUnavailableReason.of(part.unavailableReason()),
                    part.lookbackDays(), part.from(), part.to(),
                    computed ? part.numbers().steel().stream().map(TrialSteelItem::of).toList() : null,
                    computed ? part.numbers().nonSteel().stream().map(TrialQuantityItem::of).toList() : null);
        }
    }

    /** 契约的 UploadRuleTrialNoData。算不了或者不显示的时候没有五个天数。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record TrialNoDataView(
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean hidden,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean available,
            TrialUnavailableReason unavailableReason,
            @Schema(requiredMode = RequiredMode.REQUIRED) int windowDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate from,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate to,
            Integer salesDays,
            Integer inventoryDays,
            Integer bothDays,
            Integer dueDays,
            Integer bothDueDays) {

        static TrialNoDataView of(UploadRuleTrial.NoDataPart part) {
            UploadRuleTrialSource.NoDataDays days = part.available() ? part.numbers() : null;
            return new TrialNoDataView(part.hidden(), days != null, TrialUnavailableReason.of(part.unavailableReason()),
                    part.windowDays(), part.from(), part.to(), days == null ? null : days.salesDays(),
                    days == null ? null : days.inventoryDays(), days == null ? null : days.bothDays(),
                    days == null ? null : days.dueDays(), days == null ? null : days.bothDueDays());
        }
    }

    /** 契约的 UploadRuleTrial。 */
    record TrialView(
            @Schema(requiredMode = RequiredMode.REQUIRED) UploadRuleDataType dataType,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ConditionItem> conditions,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ConditionItem> added,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ConditionItem> removed,
            @Schema(requiredMode = RequiredMode.REQUIRED) TrialImpactView impact,
            @Schema(requiredMode = RequiredMode.REQUIRED) TrialNoDataView noData,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime trialedAt) {

        static TrialView of(UploadRuleTrial trial) {
            return new TrialView(trial.dataType(), ConditionItem.of(trial.conditions()),
                    ConditionItem.of(trial.added()), ConditionItem.of(trial.removed()),
                    TrialImpactView.of(trial.impact()), TrialNoDataView.of(trial.noData()),
                    AccessTime.offset(trial.trialedAt()));
        }
    }

    /** 契约的 UploadRuleVersionPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record VersionPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<VersionItem> items,
            String nextCursor) {

        static VersionPageView of(KeysetPage<VersionView> page) {
            return new VersionPageView(page.items().stream().map(VersionItem::of).toList(), page.nextCursor());
        }
    }
}
