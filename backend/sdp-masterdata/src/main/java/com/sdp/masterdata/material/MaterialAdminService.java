package com.sdp.masterdata.material;

import com.sdp.common.error.BizException;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.category.CompatRule;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryStore;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialChangeLogStore;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialStore;
import java.util.List;

/**
 * 运营后台“全品类主数据工作台”（PG-O07）里材质牌号这一部分的查询，和材质牌号、生产厂家与品牌共用的变更日志。
 * 只有查询；改动走 {@link MaterialChangeService}，由主数据变更流程调。
 */
public class MaterialAdminService {

    private final DefaultMaterialDictionary dictionary;
    private final JdbcMaterialStore store;
    private final JdbcCategoryStore categories;
    private final JdbcMaterialChangeLogStore changeLogs;

    public MaterialAdminService(DefaultMaterialDictionary dictionary, JdbcMaterialStore store,
            JdbcCategoryStore categories, JdbcMaterialChangeLogStore changeLogs) {
        this.dictionary = dictionary;
        this.store = store;
        this.categories = categories;
        this.changeLogs = changeLogs;
    }

    /** 全部牌号，按牌号标识从小到大翻页，带各自的别名。 */
    public KeysetPage<MaterialGradeView> grades(String cursor, int pageSize) {
        return dictionary.page(cursor, pageSize);
    }

    /**
     * 一个品名的兼容性规则里用到的牌号（原型的“材质（牌号）与别名库”页签按选中的品名列牌号），按牌号标识从小到大，一次全给。
     * 规则里写了、牌号表里没有的牌号不在结果里。
     */
    public List<MaterialGradeView> gradesOfProduct(long productId) {
        if (categories.findProduct(productId).isEmpty()) {
            throw new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND);
        }
        List<String> codes = categories.compatRulesOf(productId).stream().map(CompatRule::materialCode).distinct()
                .toList();
        return dictionary.withAliases(store.findGradesByCodes(codes));
    }

    /** 变更日志，从新到旧。 */
    public KeysetPage<MaterialChangeLogEntry> changeLogs(String cursor, int pageSize) {
        return changeLogs.page(cursor, pageSize);
    }
}
