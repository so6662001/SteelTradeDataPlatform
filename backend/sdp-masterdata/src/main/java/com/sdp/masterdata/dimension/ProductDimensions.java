package com.sdp.masterdata.dimension;

import com.sdp.masterdata.category.CategoryDirectory.ProductInfo;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.category.Product;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 一个品名的统计维度一次读出来的样子：每个维度的定义、标准取值、别名、现行的分段，
 * 以及这个品名用得到的规格合并组、公称口径与外径对照表、理论重量。读出来以后不再查库，
 * 所以一批数据（一次上传、一次聚合）拿一份就可以逐行归一；要最新的再去 {@link DimensionDirectory} 取一份。
 */
public final class ProductDimensions {

    private final ProductInfo info;
    private final List<DimView> dims;
    private final List<DnEntry> dnEntries;
    private final List<MergeGroup> mergeGroups;
    private final Map<String, TheoryWeight> weights = new HashMap<>();
    private final Supplier<BigDecimal> toleranceSource;
    private BigDecimal tolerance;

    /**
     * @param info            品名、大类、模板
     * @param dims            各维度，按模板里的顺序
     * @param dnEntries       公称口径与外径对照表；不按公称口径归一的品名给空的
     * @param mergeGroups     这个品名所在品名族的规格合并组；没有的给空的
     * @param weights         理论重量；不是型材的给空的
     * @param toleranceSource 外径匹配容差（毫米）。用到的时候才取，取一次
     */
    public ProductDimensions(ProductInfo info, List<DimView> dims, List<DnEntry> dnEntries,
            List<MergeGroup> mergeGroups, List<TheoryWeight> weights, Supplier<BigDecimal> toleranceSource) {
        this.info = info;
        this.dims = List.copyOf(dims);
        this.dnEntries = List.copyOf(dnEntries);
        this.mergeGroups = List.copyOf(mergeGroups);
        weights.forEach(w -> this.weights.put(w.matchKey(), w));
        this.toleranceSource = toleranceSource;
    }

    /** 一个维度：模板里的定义、补充定义、标准取值、别名、现行的分段。 */
    public static final class DimView {

        private final DimensionTemplate.Dim dim;
        private final DimDef def;
        private final List<StdValue> values;
        private final List<StdAlias> aliases;
        private final BandScheme scheme;
        private final Map<String, StdValue> enabledByKey = new HashMap<>();
        private final Map<Long, StdValue> enabledById = new HashMap<>();
        private final Map<String, Map<Long, StdAlias>> aliasByKey = new HashMap<>();

        /**
         * @param values  这个维度的全部标准取值（含候选、停用），按排序号
         * @param aliases 这个维度的全部别名
         * @param scheme  现行的分段；没有为 null
         */
        public DimView(DimensionTemplate.Dim dim, DimDef def, List<StdValue> values, List<StdAlias> aliases,
                BandScheme scheme) {
            this.dim = dim;
            this.def = def;
            this.values = List.copyOf(values);
            this.aliases = List.copyOf(aliases);
            this.scheme = scheme;
            for (StdValue value : values) {
                if (value.enabled()) {
                    enabledByKey.put(value.matchKey(), value);
                    enabledById.put(value.valueId(), value);
                }
            }
            for (StdAlias alias : aliases) {
                aliasByKey.computeIfAbsent(alias.matchKey(), k -> new HashMap<>()).put(alias.enterpriseId(), alias);
            }
        }

        public DimensionTemplate.Dim dim() {
            return dim;
        }

        public DimDef def() {
            return def;
        }

        /** 全部标准取值，含候选、停用，按排序号。 */
        public List<StdValue> values() {
            return values;
        }

        /** 已启用的标准取值，按排序号。 */
        public List<StdValue> enabledValues() {
            return values.stream().filter(StdValue::enabled).toList();
        }

        public List<StdAlias> aliases() {
            return aliases;
        }

        /** 现行的分段；这个维度没有分段时为空。 */
        public Optional<BandScheme> scheme() {
            return Optional.ofNullable(scheme);
        }

        /** 按匹配写法找已启用的标准取值。 */
        Optional<StdValue> enabled(String matchKey) {
            return Optional.ofNullable(enabledByKey.get(matchKey));
        }

        /** 按别名找已启用的标准取值：先看这家企业自己的，再看全部企业的。 */
        Optional<StdValue> byAlias(String matchKey, long enterpriseId) {
            Map<Long, StdAlias> hits = aliasByKey.get(matchKey);
            if (hits == null) {
                return Optional.empty();
            }
            StdAlias alias = hits.get(enterpriseId);
            if (alias == null) {
                alias = hits.get(StdAlias.ALL_ENTERPRISES);
            }
            return alias == null ? Optional.empty() : Optional.ofNullable(enabledById.get(alias.valueId()));
        }

        Optional<StdValue> enabledOrAlias(String matchKey, long enterpriseId) {
            Optional<StdValue> value = enabled(matchKey);
            return value.isPresent() ? value : byAlias(matchKey, enterpriseId);
        }

        String otherLabel() {
            return def.otherLabel() != null ? def.otherLabel() : "其他" + dim.name();
        }

        String blankLabel() {
            return def.blankLabel() != null ? def.blankLabel() : "未填" + dim.name();
        }
    }

    /**
     * 型材第二维度（公斤段或负差段）上落在哪里。
     *
     * @param unbanded 是不是归“未分段”：没有报、理论重量表里没有这个型号、单支重量缺长度，都算
     * @param bandName 段的名称；未分段时是“未分段”这个成员的叫法
     * @param ratio    公斤段时“实际单重 ÷ 理论单重”的比值；别的情况为 null
     * @param hint     要给上传的一方的提示码；没有为 null
     */
    public record Dim2Band(boolean unbanded, String bandName, BigDecimal ratio, String hint) {
    }

    public ProductInfo info() {
        return info;
    }

    public long productId() {
        return info.product().productId();
    }

    /** 各维度，按模板里的顺序。 */
    public List<DimView> dims() {
        return dims;
    }

    /** 按维度编码找一个维度。 */
    public Optional<DimView> dim(String dimCode) {
        return dims.stream().filter(d -> d.dim().dimCode().equals(dimCode)).findFirst();
    }

    /** 某个维度已启用的标准取值，按排序号；没有这个维度时是空的。 */
    public List<StdValue> stdValues(String dimCode) {
        return dim(dimCode).map(DimView::enabledValues).orElse(List.of());
    }

    public List<DnEntry> dnEntries() {
        return dnEntries;
    }

    public List<MergeGroup> mergeGroups() {
        return mergeGroups;
    }

    /** 理论重量表，按型号的标准写法排。 */
    public List<TheoryWeight> theoryWeights() {
        List<TheoryWeight> sorted = new ArrayList<>(weights.values());
        sorted.sort(Comparator.comparing(TheoryWeight::modelCode));
        return sorted;
    }

    /** 外径匹配容差，毫米。 */
    public BigDecimal tolerance() {
        if (tolerance == null) {
            tolerance = toleranceSource.get();
        }
        return tolerance;
    }

    /**
     * 把一个上报的规格写法归一。
     *
     * @param rawSpec      上报的规格写法，如 60.3*3.5、100×50×2.75、2.0*1250*C
     * @param enterpriseId 哪家企业报的：只对这家企业确认过的写法要用到；不分企业时给 0
     */
    public NormalizedSpec normalize(String rawSpec, long enterpriseId) {
        return SpecNormalizer.normalize(this, rawSpec, enterpriseId);
    }

    /** 一个规格所在的合并组；不在合并组里为空。 */
    public Optional<MergeGroup> mergeGroupOf(String specCode) {
        String key = SpecKeys.key(specCode);
        return mergeGroups.stream().filter(g -> g.members().stream().anyMatch(m -> SpecKeys.key(m).equals(key)))
                .findFirst();
    }

    /** 一个型号每米的理论重量（千克）；理论重量表里没有时为空。 */
    public Optional<BigDecimal> theoryWeight(String model) {
        return Optional.ofNullable(weights.get(SpecKeys.key(model))).map(TheoryWeight::kgPerMeter);
    }

    /**
     * 型材的第二维度落在哪一段。这个品名没有配置第二维度、或者还没有分段时返回空。
     *
     * @param model        型号（第一维度的规格）
     * @param reported     上报的数：公斤段是公斤数（口径见品名的 kgBasis），负差段是负差率（百分数）；没有报为 null
     * @param lengthMeters 长度，米；公斤数口径是“单支重量”时用它折成每米，缺了就不换算、归“未分段”（MD-21）
     */
    public Optional<Dim2Band> dim2Band(String model, BigDecimal reported, BigDecimal lengthMeters) {
        Product product = info.product();
        if (product.dim2Type() == null || dims.size() < 2) {
            return Optional.empty();
        }
        DimView dim2 = dims.get(1);
        Optional<BandScheme> scheme = dim2.scheme();
        if (scheme.isEmpty()) {
            return Optional.empty();
        }
        Dim2Band unbanded = new Dim2Band(true, dim2.blankLabel(), null, NormalizedSpec.HINT_UNBANDED);
        if (reported == null || reported.signum() < 0) {
            return Optional.of(unbanded);
        }
        if (product.dim2Type() == Product.Dim2Type.NEG_TOLERANCE) {
            return Optional.of(scheme.get().bandOf(reported)
                    .map(band -> new Dim2Band(false, band.name(), null, null)).orElse(unbanded));
        }
        Optional<BigDecimal> theory = theoryWeight(model);
        BigDecimal perMeter = reported;
        if (product.kgBasis() == Product.KgBasis.PER_PIECE) {
            if (lengthMeters == null || lengthMeters.signum() <= 0) {
                return Optional.of(unbanded);
            }
            perMeter = reported.divide(lengthMeters, MathContext.DECIMAL64);
        }
        if (theory.isEmpty()) {
            return Optional.of(unbanded);
        }
        BigDecimal ratio = perMeter.divide(theory.get(), MathContext.DECIMAL64);
        return Optional.of(scheme.get().bandOf(ratio)
                .map(band -> new Dim2Band(false, band.name(), ratio, null)).orElse(unbanded));
    }
}
