package com.sdp.masterdata.dimension;

import com.sdp.common.error.BizException;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionChangeLogStore;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionStore;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 运营后台“全品类主数据工作台”（PG-O07）里统计维度、分段字典、标准取值表、规格归一这几部分的查询。
 * 只有查询；改动走 {@link DimensionChangeService}，由主数据变更流程调。
 */
public class DimensionAdminService {

    /** “试一试”里规格写法的长度上限。 */
    public static final int MAX_TRIAL_LENGTH = 100;

    private final CategoryDirectory categories;
    private final DimensionDirectory directory;
    private final JdbcDimensionStore store;
    private final JdbcDimensionChangeLogStore changeLogs;
    private final Supplier<BigDecimal> tolerance;

    public DimensionAdminService(CategoryDirectory categories, DimensionDirectory directory,
            JdbcDimensionStore store, JdbcDimensionChangeLogStore changeLogs, Supplier<BigDecimal> tolerance) {
        this.categories = categories;
        this.directory = directory;
        this.store = store;
        this.changeLogs = changeLogs;
        this.tolerance = tolerance;
    }

    /**
     * 一个模板的维度定义和披露层级路径。
     *
     * @param template 模板，带维度
     * @param defs     各维度的定义补充：模板默认的（productId 是 0）和各品名另有的
     * @param rollup   披露层级路径，从最细到品名
     */
    public record TemplateDimensions(DimensionTemplate template, List<DimDef> defs, List<RollupLevel> rollup) {
    }

    /**
     * 规格归一的规则。
     *
     * @param tolerance   此刻生效的外径匹配容差，毫米
     * @param dnEntries   公称口径与外径对照表
     * @param mergeGroups 规格合并组
     * @param families    各品名另有的归一方式：哪些品名按公称口径、哪些按边长
     */
    public record NormRules(BigDecimal tolerance, List<DnEntry> dnEntries, List<MergeGroup> mergeGroups,
                            List<DimDef> families) {
    }

    /** 五个模板的维度定义和披露层级路径。 */
    public List<TemplateDimensions> templates() {
        List<DimDef> defs = store.allDefs();
        List<RollupLevel> rollup = store.allRollup();
        List<TemplateDimensions> result = new ArrayList<>();
        for (DimensionTemplate template : categories.templates()) {
            List<Long> dimIds = template.dims().stream().map(DimensionTemplate.Dim::dimId).toList();
            result.add(new TemplateDimensions(template,
                    defs.stream().filter(d -> dimIds.contains(d.dimId())).sorted(java.util.Comparator
                            .comparingLong(DimDef::dimId).thenComparingLong(DimDef::productId)).toList(),
                    rollup.stream().filter(r -> r.templateId() == template.templateId()).toList()));
        }
        return result;
    }

    /** 一个品名各维度的标准取值、别名、现行的分段、理论重量。 */
    public ProductDimensions product(long productId) {
        return directory.product(productId).orElseThrow(() -> new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND));
    }

    public NormRules normRules() {
        List<MergeGroup> groups = new ArrayList<>();
        for (DimDef.SpecNorm norm : DimDef.SpecNorm.values()) {
            if (norm.mergeable()) {
                groups.addAll(store.mergeGroupsOf(norm));
            }
        }
        return new NormRules(tolerance.get(), store.allDnEntries(), groups,
                store.allDefs().stream().filter(d -> d.productId() != 0).sorted(java.util.Comparator
                        .comparingLong(DimDef::dimId).thenComparingLong(DimDef::productId)).toList());
    }

    /** 归一试算（MD-41）：按现在生效的规则把一种写法归一一遍，不改任何数据。 */
    public NormalizedSpec trial(long productId, String rawSpec) {
        if (rawSpec == null || rawSpec.isBlank() || rawSpec.length() > MAX_TRIAL_LENGTH) {
            throw DimensionRules.invalid("规格写法不能为空，不超过一百个字");
        }
        return product(productId).normalize(rawSpec, StdAlias.ALL_ENTERPRISES);
    }

    /** 变更日志，从新到旧。 */
    public KeysetPage<DimensionChangeLogEntry> changeLogs(String cursor, int pageSize) {
        return changeLogs.page(cursor, pageSize);
    }
}
