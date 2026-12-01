package com.sdp.masterdata.dict;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictItems.BandItem;
import com.sdp.masterdata.dict.DictItems.BandSchemeItem;
import com.sdp.masterdata.dict.DictItems.BrandAliasItem;
import com.sdp.masterdata.dict.DictItems.CategoryItem;
import com.sdp.masterdata.dict.DictItems.DimValuesItem;
import com.sdp.masterdata.dict.DictItems.DnMapItem;
import com.sdp.masterdata.dict.DictItems.MaterialItem;
import com.sdp.masterdata.dict.DictItems.MergeGroupItem;
import com.sdp.masterdata.dict.DictItems.MillItem;
import com.sdp.masterdata.dict.DictItems.ProductRef;
import com.sdp.masterdata.dict.DictItems.ProductTemplateItem;
import com.sdp.masterdata.dict.DictItems.RegionItem;
import com.sdp.masterdata.dict.DictItems.StdValueItem;
import com.sdp.masterdata.dict.DictItems.TemplateDimItem;
import com.sdp.masterdata.dict.DictItems.TheoryWeightItem;
import com.sdp.masterdata.dict.DictItems.UnitConversionItem;
import com.sdp.masterdata.dict.DictItems.UnitItem;
import com.sdp.masterdata.dict.DictRows.BandMemberRow;
import com.sdp.masterdata.dict.DictRows.BandRow;
import com.sdp.masterdata.dict.DictRows.BandSchemeRow;
import com.sdp.masterdata.dict.DictRows.BrandAliasRow;
import com.sdp.masterdata.dict.DictRows.BrandCategoryRow;
import com.sdp.masterdata.dict.DictRows.BrandRow;
import com.sdp.masterdata.dict.DictRows.CategoryRow;
import com.sdp.masterdata.dict.DictRows.DimDefRow;
import com.sdp.masterdata.dict.DictRows.DnRow;
import com.sdp.masterdata.dict.DictRows.GradeAliasRow;
import com.sdp.masterdata.dict.DictRows.GradeRow;
import com.sdp.masterdata.dict.DictRows.MergeRow;
import com.sdp.masterdata.dict.DictRows.MillRow;
import com.sdp.masterdata.dict.DictRows.ProductRow;
import com.sdp.masterdata.dict.DictRows.RegionRow;
import com.sdp.masterdata.dict.DictRows.StdAliasRow;
import com.sdp.masterdata.dict.DictRows.StdValueRow;
import com.sdp.masterdata.dict.DictRows.TemplateDimRow;
import com.sdp.masterdata.dict.DictRows.TemplateRow;
import com.sdp.masterdata.dict.DictRows.UnitConvRow;
import com.sdp.masterdata.dict.DictRows.WeightRow;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 把各张表的行装配成一种字典的条目。只在程序里拼，不在 SQL 里关联。条目的先后是确定的（按排序号、再按标识），
 * 同样的数据装配出来的文字一模一样。
 */
public final class DictContentBuilder {

    private static final String ACTUAL = "ACTUAL";
    private static final String BANDED = "BANDED";

    private DictContentBuilder() {
    }

    public static List<?> build(DictType type, DictSource source) {
        return switch (type) {
            case CATEGORY -> categories(source);
            case MATERIAL -> materials(source);
            case MILL -> mills(source);
            case REGION -> regions(source);
            case ENUM -> DictEnums.items();
            case DIMENSION_TEMPLATES -> templates(source);
            case BANDS -> bands(source);
            case UNITS -> units(source);
            case DIMENSION_VALUES -> dimensionValues(source);
        };
    }

    // ------------------------------------------------------------ 品类

    /** 只下发 ERP 现在能报的：启用的、在受理范围内的大类，里面启用的品名（包括“其他品名”归口）。 */
    static List<CategoryItem> categories(DictSource source) {
        Map<Long, List<ProductRow>> byCategory = source.products().stream().filter(ProductRow::enabled)
                .sorted(Comparator.comparingInt(ProductRow::sortNo).thenComparingLong(ProductRow::productId))
                .collect(Collectors.groupingBy(ProductRow::categoryId, LinkedHashMap::new, Collectors.toList()));
        return source.categories().stream().filter(c -> c.enabled() && c.accepted())
                .sorted(Comparator.comparingInt(CategoryRow::sortNo).thenComparingLong(CategoryRow::categoryId))
                .map(c -> new CategoryItem(c.code(), c.name(),
                        byCategory.getOrDefault(c.categoryId(), List.of()).stream()
                                .map(p -> new ProductRef(code(p.productId()), p.name())).toList()))
                .toList();
    }

    // ------------------------------------------------------------ 材质

    static List<MaterialItem> materials(DictSource source) {
        Map<Long, List<String>> aliases = source.gradeAliases().stream()
                .sorted(Comparator.comparingLong(GradeAliasRow::aliasId))
                .collect(Collectors.groupingBy(GradeAliasRow::gradeId, LinkedHashMap::new,
                        Collectors.mapping(GradeAliasRow::alias, Collectors.toList())));
        return source.enabledGrades().stream().sorted(Comparator.comparing(GradeRow::code))
                .map(g -> new MaterialItem(g.code(), g.steelFamily(), g.standard(),
                        List.copyOf(aliases.getOrDefault(g.gradeId(), List.of()))))
                .toList();
    }

    // ------------------------------------------------------------ 生产厂家与品牌

    static List<MillItem> mills(DictSource source) {
        Map<Long, MillRow> mills = source.mills().stream()
                .collect(Collectors.toMap(MillRow::millId, Function.identity()));
        Map<Long, List<String>> categories = source.brandCategories().stream()
                .sorted(Comparator.comparing(BrandCategoryRow::categoryCode))
                .collect(Collectors.groupingBy(BrandCategoryRow::brandId, LinkedHashMap::new,
                        Collectors.mapping(BrandCategoryRow::categoryCode, Collectors.toList())));
        Map<Long, List<BrandAliasItem>> aliases = source.brandAliases().stream()
                .sorted(Comparator.comparing(BrandAliasRow::categoryCode).thenComparingLong(BrandAliasRow::aliasId))
                .collect(Collectors.groupingBy(BrandAliasRow::brandId, LinkedHashMap::new,
                        Collectors.mapping(a -> new BrandAliasItem(a.categoryCode(), a.alias()),
                                Collectors.toList())));
        return source.enabledBrands().stream().sorted(Comparator.comparingLong(BrandRow::brandId)).map(b -> {
            MillRow mill = b.millId() == null ? null : mills.get(b.millId());
            return new MillItem(code(b.brandId()), b.name(), b.standardValue(),
                    mill == null ? null : code(mill.millId()), mill == null ? null : mill.name(),
                    mill == null ? null : mill.groupName(),
                    List.copyOf(categories.getOrDefault(b.brandId(), List.of())),
                    List.copyOf(aliases.getOrDefault(b.brandId(), List.of())));
        }).toList();
    }

    // ------------------------------------------------------------ 地区

    static List<RegionItem> regions(DictSource source) {
        return source.enabledRegions().stream().sorted(Comparator.comparing(RegionRow::code))
                .map(r -> new RegionItem(r.code(), r.name(), r.level(),
                        r.parentCode() == null || r.parentCode().isBlank() ? null : r.parentCode()))
                .toList();
    }

    // ------------------------------------------------------------ 统计维度模板

    /**
     * 按品名给。这里不看大类启用没有、在不在受理范围内：那些变了只涨品类字典的版本号，ERP 拿品类字典里有的品名来这里找。
     */
    static List<ProductTemplateItem> templates(DictSource source) {
        Map<Long, CategoryRow> categories = source.categories().stream()
                .collect(Collectors.toMap(CategoryRow::categoryId, Function.identity()));
        Map<Long, TemplateRow> templates = source.templates().stream()
                .collect(Collectors.toMap(TemplateRow::templateId, Function.identity()));
        Map<Long, List<TemplateDimRow>> dims = source.templateDims().stream()
                .sorted(Comparator.comparingInt(TemplateDimRow::seq))
                .collect(Collectors.groupingBy(TemplateDimRow::templateId, LinkedHashMap::new, Collectors.toList()));
        DimDefs defs = new DimDefs(source.dimDefs());
        List<ProductTemplateItem> items = new ArrayList<>();
        for (ProductRow p : sortedProducts(source)) {
            TemplateRow template = templates.get(p.templateId());
            CategoryRow category = categories.get(p.categoryId());
            if (template == null || category == null) {
                continue;
            }
            List<TemplateDimItem> dimItems = dims.getOrDefault(p.templateId(), List.of()).stream()
                    .map(d -> new TemplateDimItem(d.seq(), d.code(), d.name(), d.apiField(), d.valueKind(), d.unit(),
                            d.required(), defs.discloseMode(d.dimId(), p.productId())))
                    .toList();
            items.add(new ProductTemplateItem(code(p.productId()), p.name(), template.code(), template.name(),
                    category.measureType(), dimItems, secondDim(p.dim2Type()), p.kgBasis()));
        }
        return List.copyOf(items);
    }

    /** 库里的写法（KG、NEG_TOLERANCE）换成原型“接口文档”页的键值。 */
    static String secondDim(String dim2Type) {
        if (dim2Type == null) {
            return null;
        }
        return switch (dim2Type) {
            case "KG" -> "KG_BAND";
            case "NEG_TOLERANCE" -> "NEG_BAND";
            default -> throw new IllegalStateException("不认识的第二维度 " + dim2Type);
        };
    }

    // ------------------------------------------------------------ 分段字典

    /**
     * 现行的各套分段。不分段、按实际取值披露的维度（管材、板材，需求 V0.12）即使库里有分段也不下发。
     * 条目里只有品名的标识：品名改名、停用不涨这一种字典的版本号。
     */
    static List<BandSchemeItem> bands(DictSource source) {
        Map<Long, TemplateDimRow> dims = source.templateDims().stream()
                .collect(Collectors.toMap(TemplateDimRow::dimId, Function.identity()));
        DimDefs defs = new DimDefs(source.dimDefs());
        List<BandSchemeRow> schemes = source.activeBandSchemes().stream()
                .filter(s -> dims.containsKey(s.dimId()))
                .filter(s -> !ACTUAL.equals(defs.discloseMode(s.dimId(), s.productId())))
                .sorted(Comparator.comparingLong(BandSchemeRow::productId)
                        .thenComparingInt((BandSchemeRow s) -> dims.get(s.dimId()).seq())
                        .thenComparingLong(BandSchemeRow::schemeId))
                .toList();
        if (schemes.isEmpty()) {
            return List.of();
        }
        List<Long> schemeIds = schemes.stream().map(BandSchemeRow::schemeId).toList();
        Map<Long, List<BandRow>> bands = source.bandsOf(schemeIds).stream()
                .sorted(Comparator.comparingInt(BandRow::seq))
                .collect(Collectors.groupingBy(BandRow::schemeId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, List<String>> members = source.bandMembersOf(schemeIds).stream()
                .sorted(Comparator.comparing(BandMemberRow::specCode))
                .collect(Collectors.groupingBy(BandMemberRow::bandId, LinkedHashMap::new,
                        Collectors.mapping(BandMemberRow::specCode, Collectors.toList())));
        return schemes.stream().map(s -> {
            TemplateDimRow dim = dims.get(s.dimId());
            List<BandItem> items = bands.getOrDefault(s.schemeId(), List.of()).stream()
                    .map(b -> new BandItem(b.seq(), b.name(), plain(b.lower()), plain(b.upper()),
                            List.copyOf(members.getOrDefault(b.bandId(), List.of()))))
                    .toList();
            return new BandSchemeItem(code(s.productId()), dim.code(), dim.apiField(), s.kind(), s.versionNo(),
                    s.effectiveDate().toString(), items);
        }).toList();
    }

    // ------------------------------------------------------------ 数量单位

    /**
     * 按品名的标识排，不按大类排：品名改归别的大类只涨品类字典的版本号，这里的内容连先后都不能跟着变。
     */
    static List<UnitItem> units(DictSource source) {
        Map<Long, List<UnitConversionItem>> conversions = source.unitConversions().stream()
                .sorted(Comparator.comparing(UnitConvRow::uploadUnit))
                .collect(Collectors.groupingBy(UnitConvRow::productId, LinkedHashMap::new,
                        Collectors.mapping(c -> new UnitConversionItem(c.uploadUnit(), plain(c.factor())),
                                Collectors.toList())));
        return source.products().stream().filter(ProductRow::enabled)
                .sorted(Comparator.comparingLong(ProductRow::productId)).filter(p -> p.quantityUnit() != null)
                .map(p -> new UnitItem(code(p.productId()), p.name(), p.quantityUnit(),
                        List.copyOf(conversions.getOrDefault(p.productId(), List.of()))))
                .toList();
    }

    // ------------------------------------------------------------ 标准取值

    static List<DimValuesItem> dimensionValues(DictSource source) {
        Map<Long, TemplateDimRow> dims = source.templateDims().stream()
                .collect(Collectors.toMap(TemplateDimRow::dimId, Function.identity()));
        DimDefs defs = new DimDefs(source.dimDefs());
        Map<Long, List<String>> aliases = source.sharedStdAliases().stream()
                .sorted(Comparator.comparingLong(StdAliasRow::aliasId))
                .collect(Collectors.groupingBy(StdAliasRow::valueId, LinkedHashMap::new,
                        Collectors.mapping(StdAliasRow::aliasText, Collectors.toList())));
        // 先品名、再维度在模板里的先后
        Map<Long, Map<Long, List<StdValueRow>>> values = new TreeMap<>();
        source.enabledStdValues().stream().filter(v -> dims.containsKey(v.dimId()))
                .sorted(Comparator.comparingInt(StdValueRow::sortNo).thenComparingLong(StdValueRow::valueId))
                .forEach(v -> values.computeIfAbsent(v.productId(), k -> new TreeMap<>(
                                Comparator.comparingInt((Long dimId) -> dims.get(dimId).seq())
                                        .thenComparingLong(dimId -> dimId)))
                        .computeIfAbsent(v.dimId(), k -> new ArrayList<>()).add(v));

        List<DimValuesItem> items = new ArrayList<>();
        values.forEach((productId, byDim) -> byDim.forEach((dimId, rows) -> {
            TemplateDimRow dim = dims.get(dimId);
            DimDefRow def = defs.of(dimId, productId);
            items.add(new DimValuesItem(DimValuesItem.VALUES, code(productId), dim.code(), dim.apiField(),
                    def == null ? null : def.specNorm(), def == null ? null : def.otherLabel(),
                    def == null ? null : def.blankLabel(),
                    rows.stream().map(v -> new StdValueItem(v.code(), v.displayName(), plain(v.numValue()),
                            List.copyOf(aliases.getOrDefault(v.valueId(), List.of())))).toList(),
                    null, null, null));
        }));

        List<DnMapItem> dnMap = source.dnEntries().stream()
                .sorted(Comparator.comparing(DnRow::dnCode).thenComparing(DnRow::kind).thenComparingLong(DnRow::mapId))
                .map(d -> new DnMapItem(d.dnCode(), d.kind(), d.text(), plain(d.numValue()))).toList();
        if (!dnMap.isEmpty()) {
            items.add(new DimValuesItem(DimValuesItem.DN_MAP, null, null, null, null, null, null, null, dnMap,
                    null, null));
        }

        Map<String, Map<Long, List<String>>> groups = new TreeMap<>();
        source.mergeGroups().stream().sorted(Comparator.comparing(MergeRow::specCode))
                .forEach(m -> groups.computeIfAbsent(m.specNorm(), k -> new TreeMap<>())
                        .computeIfAbsent(m.groupId(), k -> new ArrayList<>()).add(m.specCode()));
        groups.forEach((specNorm, byGroup) -> items.add(new DimValuesItem(DimValuesItem.MERGE_GROUPS, null, null,
                null, specNorm, null, null, null, null,
                byGroup.entrySet().stream().map(g -> new MergeGroupItem(code(g.getKey()), List.copyOf(g.getValue())))
                        .toList(),
                null)));

        Map<Long, List<TheoryWeightItem>> weights = new TreeMap<>();
        source.theoryWeights().stream().sorted(Comparator.comparing(WeightRow::modelCode))
                .forEach(w -> weights.computeIfAbsent(w.productId(), k -> new ArrayList<>())
                        .add(new TheoryWeightItem(w.modelCode(), plain(w.kgPerMeter()), w.standard())));
        weights.forEach((productId, rows) -> items.add(new DimValuesItem(DimValuesItem.THEORY_WEIGHTS,
                code(productId), null, null, null, null, null, null, null, null, List.copyOf(rows))));
        return List.copyOf(items);
    }

    // ------------------------------------------------------------ 共用

    private static List<ProductRow> sortedProducts(DictSource source) {
        return source.products().stream().filter(ProductRow::enabled)
                .sorted(Comparator.comparingLong(ProductRow::categoryId).thenComparingInt(ProductRow::sortNo)
                        .thenComparingLong(ProductRow::productId))
                .toList();
    }

    /** 标识下发成文字：ERP 那边的语言不一定放得下 64 位整数。 */
    private static String code(long id) {
        return Long.toString(id);
    }

    /** 去掉末尾的 0，而且不用科学计数法：20.0000 是 20，不是 2E+1。 */
    static BigDecimal plain(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    /** 维度定义的补充：品名另有定义的用品名的，没有的用模板里的默认定义。 */
    private static final class DimDefs {

        private final Map<Long, Map<Long, DimDefRow>> byDim;

        DimDefs(List<DimDefRow> rows) {
            byDim = rows.stream().collect(Collectors.groupingBy(DimDefRow::dimId,
                    Collectors.toMap(DimDefRow::productId, Function.identity())));
        }

        DimDefRow of(long dimId, long productId) {
            Map<Long, DimDefRow> defs = byDim.getOrDefault(dimId, Map.of());
            DimDefRow own = defs.get(productId);
            return own != null ? own : defs.get(0L);
        }

        String discloseMode(long dimId, long productId) {
            DimDefRow def = of(dimId, productId);
            return def == null ? BANDED : def.discloseMode();
        }
    }
}
