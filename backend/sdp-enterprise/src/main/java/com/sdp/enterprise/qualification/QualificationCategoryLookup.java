package com.sdp.enterprise.qualification;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 资格认证要问品类树的两件事：有哪些大类和品名可以申报；某几个大类现在是什么情况。
 *
 * <p>企业模块不依赖主数据模块，所以在这里定一个小接口：应用里把它接到品类树（主数据的 CategoryDirectory）；
 * 没有接的应用用 {@link InMemoryQualificationCategoryLookup#prototypeCatalog()} 的固定清单。
 */
public interface QualificationCategoryLookup {

    /** 可以申报的大类（启用的），各自带着启用的品名，按品类树的顺序。 */
    List<CategoryOption> declarable();

    /** 这些编码的大类现在的情况，连同各自全部的品名（停用的也在）。品类树里没有的编码不在结果里。 */
    Map<String, CategoryOption> lookup(Collection<String> categoryCodes);

    /**
     * 一个大类。
     *
     * @param enabled  启用没有
     * @param accepted 在不在受理范围内
     * @param steel    是不是钢材
     */
    record CategoryOption(String code, String name, boolean enabled, boolean accepted, boolean steel,
            List<ProductOption> products) {

        public CategoryOption {
            products = products == null ? List.of() : List.copyOf(products);
        }

        public Optional<ProductOption> product(long productId) {
            return products.stream().filter(product -> product.productId() == productId).findFirst();
        }
    }

    /** 大类下的一个品名。 */
    record ProductOption(long productId, String name, boolean enabled) {
    }
}
