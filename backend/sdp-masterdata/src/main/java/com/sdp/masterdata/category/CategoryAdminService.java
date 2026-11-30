package com.sdp.masterdata.category;

import com.sdp.common.error.BizException;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.category.CategoryDirectory.CategoryTree;
import com.sdp.masterdata.category.CategoryDirectory.ProductInfo;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryChangeLogStore;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryStore;
import java.util.List;

/**
 * 运营后台“全品类主数据工作台”（PG-O07）里品类树这一部分的查询：品类树、一个品名的详情、模板、变更日志。
 * 只有查询；改动走 {@link CategoryChangeService}，由主数据变更流程调。
 */
public class CategoryAdminService {

    private final CategoryDirectory directory;
    private final JdbcCategoryStore store;
    private final JdbcCategoryChangeLogStore changeLogs;

    public CategoryAdminService(CategoryDirectory directory, JdbcCategoryStore store,
            JdbcCategoryChangeLogStore changeLogs) {
        this.directory = directory;
        this.store = store;
        this.changeLogs = changeLogs;
    }

    /**
     * 一个品名的详情。
     *
     * @param info        品名、所属大类、模板
     * @param conversions 可换算的上传单位，按单位的写法排序
     * @param compatRules 兼容性规则，按牌号、判定排序
     */
    public record ProductDetail(ProductInfo info, List<UnitConversion> conversions, List<CompatRule> compatRules) {
    }

    public CategoryTree tree() {
        return directory.tree();
    }

    public ProductDetail product(long productId) {
        ProductInfo info = directory.product(productId)
                .orElseThrow(() -> new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND));
        return new ProductDetail(info, store.conversionsOf(productId), store.compatRulesOf(productId));
    }

    public List<DimensionTemplate> templates() {
        return directory.templates();
    }

    /** 变更日志，从新到旧。 */
    public KeysetPage<CategoryChangeLogEntry> changeLogs(String cursor, int pageSize) {
        return changeLogs.page(cursor, pageSize);
    }
}
