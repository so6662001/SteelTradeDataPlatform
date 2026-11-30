package com.sdp.app.biz.material;

import com.sdp.enterprise.qualification.QualifiedCategory;
import com.sdp.masterdata.mill.QualifiedCategoryLookup;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.LongFunction;

/**
 * 品牌这边问“一家企业现在有效的厂家资格覆盖哪些大类”，答案来自厂家资格认证（T-M1-08）登记的资格大类，每次都现查。
 *
 * <p>只算这家企业自己的资格，不含集团里别的成员的：品牌登记在哪家企业名下就看哪家的资格；
 * 要把集团成员一起算的，由调用的一方把成员企业逐个问（见 {@code BrandDictionary.ownBrandIds}）。
 *
 * <p>主数据模块和企业模块互相不依赖，所以这个适配器放在应用里。
 */
final class QualificationScopeCategoryLookup implements QualifiedCategoryLookup {

    private final LongFunction<List<QualifiedCategory>> ownCategories;

    /**
     * @param ownCategories 一家企业自己现在有效的资格大类，就是 {@code QualificationScopeQueries.ownCategoriesOf}
     */
    QualificationScopeCategoryLookup(LongFunction<List<QualifiedCategory>> ownCategories) {
        this.ownCategories = ownCategories;
    }

    @Override
    public Set<String> qualifiedCategoryCodes(long enterpriseId) {
        Set<String> codes = new LinkedHashSet<>();
        for (QualifiedCategory category : ownCategories.apply(enterpriseId)) {
            codes.add(category.categoryCode());
        }
        return codes;
    }
}
