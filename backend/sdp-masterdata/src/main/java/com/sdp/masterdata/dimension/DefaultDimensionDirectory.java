package com.sdp.masterdata.dimension;

import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.ProductInfo;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.dimension.ProductDimensions.DimView;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionStore;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * {@link DimensionDirectory} 的实现：每次调用都去查库。品名、模板从品类树的查询入口取。
 */
public class DefaultDimensionDirectory implements DimensionDirectory {

    private final CategoryDirectory categories;
    private final JdbcDimensionStore store;
    private final Supplier<BigDecimal> tolerance;

    /**
     * @param tolerance 此刻生效的外径匹配容差（毫米），从参数中心读。只有按公称口径归一、而且上报的是外径时才会去取
     */
    public DefaultDimensionDirectory(CategoryDirectory categories, JdbcDimensionStore store,
            Supplier<BigDecimal> tolerance) {
        this.categories = categories;
        this.store = store;
        this.tolerance = tolerance;
    }

    @Override
    public Optional<ProductDimensions> product(long productId) {
        return categories.product(productId).map(this::load);
    }

    @Override
    public List<RollupLevel> rollup(long templateId) {
        return store.rollupOf(templateId);
    }

    private ProductDimensions load(ProductInfo info) {
        long productId = info.product().productId();
        List<DimensionTemplate.Dim> dims = info.template().dims();
        List<DimDef> defs = store.defsOf(dims.stream().map(DimensionTemplate.Dim::dimId).toList(), productId);
        List<StdValue> values = store.valuesOf(productId);
        List<StdAlias> aliases = store.aliasesOf(productId);
        List<BandScheme> schemes = store.activeSchemesOf(productId);
        List<DimView> views = new ArrayList<>();
        for (DimensionTemplate.Dim dim : dims) {
            DimDef def = defs.stream().filter(d -> d.dimId() == dim.dimId() && d.productId() == productId).findFirst()
                    .or(() -> defs.stream().filter(d -> d.dimId() == dim.dimId() && d.productId() == 0).findFirst())
                    .orElseGet(() -> fallback(dim));
            views.add(new DimView(dim, def, values.stream().filter(v -> v.dimId() == dim.dimId()).toList(),
                    aliases.stream().filter(a -> a.dimId() == dim.dimId()).toList(),
                    schemes.stream().filter(s -> s.dimId() == dim.dimId()).findFirst().orElse(null)));
        }
        DimDef.SpecNorm norm = views.isEmpty() ? DimDef.SpecNorm.NONE : views.get(0).def().specNorm();
        return new ProductDimensions(info, views,
                norm == DimDef.SpecNorm.NOMINAL_DN ? store.allDnEntries() : List.of(),
                norm.mergeable() ? store.mergeGroupsOf(norm) : List.of(),
                info.template().section() ? store.weightsOf(productId) : List.of(), tolerance);
    }

    /** 模板里有、定义补充里还没有的维度（以后新加的模板）：按“有分段、规格清单、精确匹配”对待。 */
    private static DimDef fallback(DimensionTemplate.Dim dim) {
        return new DimDef(dim.dimId(), 0, DimDef.DiscloseMode.BANDED, DimDef.ValueSource.SPEC_LIST,
                DimDef.SpecNorm.EXACT, null, null, null);
    }
}
