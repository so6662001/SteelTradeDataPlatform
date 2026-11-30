package com.sdp.app.biz.dimension;

import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.dimension.BandScheme;
import com.sdp.masterdata.dimension.DimDef;
import com.sdp.masterdata.dimension.DimensionAdminService;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry;
import com.sdp.masterdata.dimension.DnEntry;
import com.sdp.masterdata.dimension.MergeGroup;
import com.sdp.masterdata.dimension.NormalizedSpec;
import com.sdp.masterdata.dimension.ProductDimensions;
import com.sdp.masterdata.dimension.RollupLevel;
import com.sdp.masterdata.dimension.StdAlias;
import com.sdp.masterdata.dimension.StdValue;
import com.sdp.masterdata.dimension.TheoryWeight;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 统计维度、分段、取值表和规格归一接口的响应（契约 contracts/openapi/sdp-biz-api.yaml 里 Dimension 开头的结构）。
 * 契约里必有的字段标了 REQUIRED；可以是 null 的字段照样返回，值是 null。
 * 枚举的常量名就是契约里的取值（小写）。
 *
 * <p>类名都带 Dimension 前缀：生成接口文档时按类的短名字登记结构，和别的包里同名的类会互相顶掉。
 */
public final class DimensionModels {

    /** 业务库的会话时区。库里读出来的时间不带时区，接口输出时带上。 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private DimensionModels() {
    }

    private static <E extends Enum<E>> E lower(Class<E> type, Enum<?> value) {
        return Enum.valueOf(type, value.name().toLowerCase(Locale.ROOT));
    }

    /** 标识是 0 表示“没有”，输出 null。 */
    private static String idOrNull(long id) {
        return id == 0 ? null : Long.toString(id);
    }

    private static OffsetDateTime zoned(LocalDateTime time) {
        return time == null ? null : time.atZone(ZONE).toOffsetDateTime();
    }

    /** 契约的 DimensionDiscloseMode。 */
    public enum DimensionDiscloseCode {
        banded, actual
    }

    /** 契约的 DimensionValueSource。 */
    public enum DimensionValueSourceCode {
        spec_list, value_table, product_dim2, material_dict, mill_brand_dict
    }

    /** 契约的 DimensionSpecNorm。 */
    public enum DimensionSpecNormCode {
        exact, numeric, square_tube, nominal_dn, outer_diameter, none
    }

    /** 契约的 DimensionGrain。 */
    public enum DimensionGrainCode {
        value, band, all, none
    }

    /** 契约的 DimensionValueStatus。 */
    public enum DimensionValueStatusCode {
        candidate, enabled, disabled
    }

    /** 契约的 DimensionBandKind。 */
    public enum DimensionBandKindCode {
        cut, group, ratio
    }

    /** 契约的 DimensionDnEntryKind。 */
    public enum DimensionDnEntryKindCode {
        std_od, od, inch
    }

    /** 契约的 DimensionTrialKind。 */
    public enum DimensionTrialKindCode {
        matched, other, blank, unlisted
    }

    /** 契约的 DimensionChangeType。 */
    public enum DimensionChangeTypeCode {
        spec_add, value_add, candidate_add, candidate_drop, value_enable, value_disable, alias_add, alias_remove,
        dn_entry_add, dn_entry_remove, merge_group_save, merge_group_dissolve, tolerance_adjust, band_publish,
        theory_weight_save
    }

    /** 契约的 DimensionChangeObject。 */
    public enum DimensionChangeObjectCode {
        std_value, alias, dn_map, merge_group, tolerance, band_scheme, theory_weight
    }

    /** 契约的 DimensionHistoryHandling。 */
    public enum DimensionHistoryCode {
        backfill, recalc, keep, none
    }

    /** 契约的 DimensionDef。 */
    public record DimensionDefItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String dimId,
            @Schema(requiredMode = RequiredMode.REQUIRED) int seq,
            @Schema(requiredMode = RequiredMode.REQUIRED) String dimCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String unit,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionDiscloseCode discloseMode,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionValueSourceCode valueSource,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionSpecNormCode specNorm,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer roundScale,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String otherLabel,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String blankLabel) {

        static DimensionDefItem of(DimensionTemplate.Dim dim, DimDef def) {
            return new DimensionDefItem(Long.toString(dim.dimId()), dim.seq(), dim.dimCode(), dim.name(), dim.unit(),
                    idOrNull(def.productId()), lower(DimensionDiscloseCode.class, def.discloseMode()),
                    lower(DimensionValueSourceCode.class, def.valueSource()),
                    lower(DimensionSpecNormCode.class, def.specNorm()), def.roundScale(), def.otherLabel(),
                    def.blankLabel());
        }
    }

    /** 契约的 DimensionRollupLevel。 */
    public record DimensionRollupItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) int levelNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) int branchNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionGrainCode dim1Grain,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionGrainCode dim2Grain) {

        static DimensionRollupItem of(RollupLevel level) {
            return new DimensionRollupItem(level.levelNo(), level.branchNo(), level.label(),
                    lower(DimensionGrainCode.class, level.dim1Grain()),
                    lower(DimensionGrainCode.class, level.dim2Grain()));
        }
    }

    /** 契约的 DimensionTemplate。 */
    public record DimensionTemplateView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String templateCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionDefItem> dims,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionRollupItem> rollup) {

        static DimensionTemplateView of(DimensionAdminService.TemplateDimensions dimensions) {
            Map<Long, DimensionTemplate.Dim> dims = dimensions.template().dims().stream()
                    .collect(Collectors.toMap(DimensionTemplate.Dim::dimId, Function.identity()));
            // 按维度的先后；同一个维度里模板默认的（品名是 0）在前
            List<DimensionDefItem> items = dimensions.defs().stream()
                    .filter(def -> dims.containsKey(def.dimId()))
                    .sorted(Comparator.comparingInt((DimDef def) -> dims.get(def.dimId()).seq())
                            .thenComparingLong(DimDef::productId))
                    .map(def -> DimensionDefItem.of(dims.get(def.dimId()), def))
                    .toList();
            return new DimensionTemplateView(dimensions.template().code(), dimensions.template().name(), items,
                    dimensions.rollup().stream().map(DimensionRollupItem::of).toList());
        }
    }

    /** 契约的 DimensionTemplateList。 */
    public record DimensionTemplateList(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionTemplateView> templates) {

        static DimensionTemplateList of(List<DimensionAdminService.TemplateDimensions> templates) {
            return new DimensionTemplateList(templates.stream().map(DimensionTemplateView::of).toList());
        }
    }

    /** 契约的 DimensionStdValue。 */
    public record DimensionStdValueItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String valueId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String code,
            @Schema(requiredMode = RequiredMode.REQUIRED) String displayName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal numValue,
            @Schema(requiredMode = RequiredMode.REQUIRED) int sortNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionValueStatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String bandName) {

        static DimensionStdValueItem of(StdValue value, BandScheme scheme) {
            String band = scheme == null ? null
                    : scheme.bandOfSpec(value.code()).map(BandScheme.Band::name).orElse(null);
            return new DimensionStdValueItem(Long.toString(value.valueId()), value.code(), value.displayName(),
                    value.numValue(), value.sortNo(), lower(DimensionValueStatusCode.class, value.status()), band);
        }
    }

    /** 契约的 DimensionAlias。 */
    public record DimensionAliasItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String aliasId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String aliasText,
            @Schema(requiredMode = RequiredMode.REQUIRED) String valueId,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String enterpriseId) {

        static DimensionAliasItem of(StdAlias alias) {
            return new DimensionAliasItem(Long.toString(alias.aliasId()), alias.aliasText(),
                    Long.toString(alias.valueId()), idOrNull(alias.enterpriseId()));
        }
    }

    /** 契约的 DimensionBand。 */
    public record DimensionBandItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String bandId,
            @Schema(requiredMode = RequiredMode.REQUIRED) int seq,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal lower,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal upper,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> members) {

        static DimensionBandItem of(BandScheme.Band band) {
            return new DimensionBandItem(Long.toString(band.bandId()), band.seq(), band.name(), band.lower(),
                    band.upper(), band.members());
        }
    }

    /** 契约的 DimensionProductDim。没有分段的维度：三个 band 开头的字段是 null，bands 是空的。 */
    public record DimensionProductDim(
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionDefItem def,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionStdValueItem> values,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionAliasItem> aliases,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) DimensionBandKindCode bandKind,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer bandVersionNo,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String bandEffectiveDate,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionBandItem> bands) {

        static DimensionProductDim of(ProductDimensions.DimView view) {
            BandScheme scheme = view.scheme().orElse(null);
            return new DimensionProductDim(DimensionDefItem.of(view.dim(), view.def()),
                    view.values().stream().map(value -> DimensionStdValueItem.of(value, scheme)).toList(),
                    view.aliases().stream().map(DimensionAliasItem::of).toList(),
                    scheme == null ? null : lower(DimensionBandKindCode.class, scheme.kind()),
                    scheme == null ? null : scheme.versionNo(),
                    scheme == null ? null : scheme.effectiveDate().toString(),
                    scheme == null ? List.of() : scheme.bands().stream().map(DimensionBandItem::of).toList());
        }
    }

    /** 契约的 DimensionMergeGroup。 */
    public record DimensionMergeGroupItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String groupId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionSpecNormCode family,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> members) {

        static DimensionMergeGroupItem of(MergeGroup group) {
            return new DimensionMergeGroupItem(Long.toString(group.groupId()), group.name(),
                    lower(DimensionSpecNormCode.class, group.family()), group.members());
        }
    }

    /** 契约的 DimensionTheoryWeight。 */
    public record DimensionTheoryWeightItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String weightId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String modelCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) BigDecimal kgPerMeter,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String standard) {

        static DimensionTheoryWeightItem of(TheoryWeight weight) {
            return new DimensionTheoryWeightItem(Long.toString(weight.weightId()), weight.modelCode(),
                    weight.kgPerMeter(), weight.standard());
        }
    }

    /** 契约的 DimensionProduct。 */
    public record DimensionProductView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String productName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String templateCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String templateName,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionProductDim> dims,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionMergeGroupItem> mergeGroups,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionTheoryWeightItem> theoryWeights) {

        static DimensionProductView of(ProductDimensions product) {
            return new DimensionProductView(Long.toString(product.productId()), product.info().product().name(),
                    product.info().template().code(), product.info().template().name(),
                    product.dims().stream().map(DimensionProductDim::of).toList(),
                    product.mergeGroups().stream().map(DimensionMergeGroupItem::of).toList(),
                    product.theoryWeights().stream().map(DimensionTheoryWeightItem::of).toList());
        }
    }

    /** 契约的 DimensionDnEntry。 */
    public record DimensionDnEntryItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String mapId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String dnCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionDnEntryKindCode kind,
            @Schema(requiredMode = RequiredMode.REQUIRED) String text,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal numValue) {

        static DimensionDnEntryItem of(DnEntry entry) {
            return new DimensionDnEntryItem(Long.toString(entry.mapId()), entry.dnCode(),
                    lower(DimensionDnEntryKindCode.class, entry.kind()), entry.text(), entry.numValue());
        }
    }

    /** 契约的 DimensionNormFamily。 */
    public record DimensionNormFamilyItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String dimId,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionSpecNormCode specNorm) {

        static DimensionNormFamilyItem of(DimDef def) {
            return new DimensionNormFamilyItem(Long.toString(def.productId()), Long.toString(def.dimId()),
                    lower(DimensionSpecNormCode.class, def.specNorm()));
        }
    }

    /** 契约的 DimensionNormRules。 */
    public record DimensionNormRulesView(
            @Schema(requiredMode = RequiredMode.REQUIRED) BigDecimal toleranceMm,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionDnEntryItem> dnEntries,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionMergeGroupItem> mergeGroups,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionNormFamilyItem> families) {

        static DimensionNormRulesView of(DimensionAdminService.NormRules rules) {
            return new DimensionNormRulesView(rules.tolerance(),
                    rules.dnEntries().stream().map(DimensionDnEntryItem::of).toList(),
                    rules.mergeGroups().stream().map(DimensionMergeGroupItem::of).toList(),
                    rules.families().stream().map(DimensionNormFamilyItem::of).toList());
        }
    }

    /** 契约的 DimensionTrialValue。 */
    public record DimensionTrialValue(
            @Schema(requiredMode = RequiredMode.REQUIRED) int seq,
            @Schema(requiredMode = RequiredMode.REQUIRED) String dimId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String dimName,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionTrialKindCode kind,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String valueId,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String code,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String bandName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String hint) {

        static DimensionTrialValue of(int seq, NormalizedSpec.DimValue value) {
            return new DimensionTrialValue(seq, Long.toString(value.dimId()), value.dimName(),
                    lower(DimensionTrialKindCode.class, value.kind()),
                    value.valueId() == null ? null : Long.toString(value.valueId()), value.code(), value.label(),
                    value.bandName(), value.hint());
        }
    }

    /** 契约的 DimensionTrial。 */
    public record DimensionTrialView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String text,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean pending,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String pendingReason,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionTrialValue> dims,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String specCode,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String mergeGroup,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal stdOuterDiameter,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String extra,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> steps) {

        static DimensionTrialView of(NormalizedSpec spec) {
            List<DimensionTrialValue> dims = new ArrayList<>();
            if (spec.dim1() != null) {
                dims.add(DimensionTrialValue.of(1, spec.dim1()));
            }
            if (spec.dim2() != null) {
                dims.add(DimensionTrialValue.of(2, spec.dim2()));
            }
            return new DimensionTrialView(Long.toString(spec.productId()), spec.text(), spec.pending(),
                    spec.pendingReason(), dims, spec.specCode(), spec.mergeGroup(), spec.stdOuterDiameter(),
                    spec.extra(), spec.steps());
        }
    }

    /** 契约的 DimensionChangeLog。 */
    public record DimensionChangeLog(
            @Schema(requiredMode = RequiredMode.REQUIRED) String logId,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime occurredAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}, format = "date-time")
            OffsetDateTime reviewedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) String operatorName,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionChangeTypeCode changeType,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean fromPending,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionChangeObjectCode objectType,
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String dimId,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String rawText,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String targetCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) DimensionHistoryCode historyHandling,
            @Schema(requiredMode = RequiredMode.REQUIRED) String content,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String impact,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String changeRef) {

        static DimensionChangeLog of(DimensionChangeLogEntry entry) {
            return new DimensionChangeLog(Long.toString(entry.logId()), zoned(entry.occurredAt()),
                    zoned(entry.reviewedAt()), entry.operatorName(),
                    lower(DimensionChangeTypeCode.class, entry.changeType()), entry.fromPending(),
                    lower(DimensionChangeObjectCode.class, entry.objectType()), entry.objectId(), entry.objectName(),
                    idOrNull(entry.productId()), idOrNull(entry.dimId()), idOrNull(entry.enterpriseId()),
                    entry.rawText(), entry.targetCode(), lower(DimensionHistoryCode.class, entry.historyHandling()),
                    entry.content(), entry.impact(), entry.changeRef());
        }
    }

    /** 契约的 DimensionChangeLogPage。 */
    public record DimensionChangeLogPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DimensionChangeLog> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static DimensionChangeLogPage of(KeysetPage<DimensionChangeLogEntry> page) {
            return new DimensionChangeLogPage(page.items().stream().map(DimensionChangeLog::of).toList(),
                    page.nextCursor());
        }
    }
}
