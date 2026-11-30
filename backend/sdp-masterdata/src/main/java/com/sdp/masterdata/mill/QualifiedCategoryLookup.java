package com.sdp.masterdata.mill;

import java.util.Set;

/**
 * 厂家资格那一边要回答的一个问题：一家企业现在有效的厂家资格覆盖哪些大类。
 *
 * <p>品牌这边两处要问：把品牌关联到企业时（只能关联到已经取得厂家资格的企业），判断本厂品牌时（本厂品牌只在资格大类内识别，MD-31）。
 * 主数据模块不依赖企业模块，所以在这里定义接口；厂家资格由 T-M1-08 做，它做出来以后在应用里登记一个这个接口的组件。
 * 还没有的时候用 {@link InMemoryQualifiedCategoryLookup}，清单是空的：谁都没有资格，品牌关联不上，也没有本厂品牌。
 */
@FunctionalInterface
public interface QualifiedCategoryLookup {

    /**
     * @param enterpriseId 货袋子的企业标识
     * @return 这家企业现在有效的厂家资格覆盖的大类编码；没有资格（没申请、没通过、已失效）时是空的
     */
    Set<String> qualifiedCategoryCodes(long enterpriseId);
}
