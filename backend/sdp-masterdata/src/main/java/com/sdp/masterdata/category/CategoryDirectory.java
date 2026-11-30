package com.sdp.masterdata.category;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 品类树的查询入口，只读。配置了业务库的应用里自动有一个
 * （业务后台以外的应用要真的去读，还要先给它的数据库账号表级只读授权，见 backend/README.md“品类树、品名与计量”）。
 *
 * <p>每次调用都去查库，不带缓存；缓存和字典接口由 T-M1-06 做。停用的大类、品名也查得到，用的地方自己看状态。
 */
public interface CategoryDirectory {

    /**
     * 按一组大类编码查。返回“编码到大类的情况”：存在的编码才在结果里，所以结果里没有的编码就是不存在。
     * 写法不对的编码（不是大写字母、数字、下划线，或者超过 32 位）当作不存在。
     */
    Map<String, CategoryFacts> lookup(Collection<String> categoryCodes);

    /** 全部大类的情况，按排序号，停用的、不在受理范围内的也在里面。只读大类表，不读品名和模板。 */
    List<CategoryFacts> categories();

    /** 整棵品类树一次读出来：全部大类，每个大类带它的品名，都按排序号；归口项在各大类的最后。 */
    CategoryTree tree();

    /** 一个品名，带它的大类和统计维度模板。不存在时返回空。 */
    Optional<ProductInfo> product(long productId);

    /** 五个统计维度模板，带各自的维度，按排序号。 */
    List<DimensionTemplate> templates();

    /**
     * 上传的数量单位对不对得上这个品名的标准数量单位（MD-22）。品名不存在时返回空。
     *
     * @param uploadUnit 上传时的单位写法，前后的空白不算
     */
    Optional<UnitMatch> matchUnit(long productId, String uploadUnit);

    /**
     * 这个品名配这个材质合不合法（MD-13）。品名不存在时返回空。
     *
     * @param materialCode 材质的标准牌号，前后的空白不算；别名要先由材质字典归到标准牌号
     */
    Optional<CompatCheck> checkCompat(long productId, String materialCode);

    /**
     * 一个大类的情况，给“这个编码能不能用”的判断用。
     *
     * @param categoryId  大类标识
     * @param code        大类编码
     * @param name        名称
     * @param enabled     启用没有
     * @param accepted    在不在受理范围内
     * @param steel       是不是钢材
     * @param measureType 计量类型
     */
    record CategoryFacts(long categoryId, String code, String name, boolean enabled, boolean accepted, boolean steel,
                         MeasureType measureType) {

        static CategoryFacts of(Category category) {
            return new CategoryFacts(category.categoryId(), category.code(), category.name(), category.enabled(),
                    category.accepted(), category.steel(), category.measureType());
        }

        /** 启用而且在受理范围内：企业可以申报、数据可以接收。 */
        public boolean usable() {
            return enabled && accepted;
        }
    }

    /** 整棵品类树。 */
    record CategoryTree(List<CategoryNode> categories) {

        public CategoryTree {
            categories = List.copyOf(categories);
        }
    }

    /**
     * 树上的一个大类。
     *
     * @param category 大类
     * @param products 它的品名，按排序号；归口项在最后
     */
    record CategoryNode(Category category, List<ProductNode> products) {

        public CategoryNode {
            products = List.copyOf(products);
        }

        /** 当前标准化深度：启用的品名（不算归口项）里最低的那个；没有这样的品名时为空。 */
        public Optional<Integer> depth() {
            return products.stream().map(ProductNode::product).filter(p -> !p.longTail() && p.enabled())
                    .map(Product::depth).min(Integer::compare);
        }

        /** 品名（不算归口项）用到的模板的编码，按在品名里出现的先后。 */
        public List<String> templateCodes() {
            return products.stream().filter(p -> !p.product().longTail()).map(p -> p.template().code()).distinct()
                    .toList();
        }
    }

    /**
     * 树上的一个品名。
     *
     * @param product  品名
     * @param template 它归属的模板
     */
    record ProductNode(Product product, DimensionTemplate template) {
    }

    /**
     * 一个品名和它的大类、模板。
     *
     * @param product  品名
     * @param category 所属大类；计量类型、是不是钢材、受理与否都在大类上
     * @param template 归属的统计维度模板，带维度
     */
    record ProductInfo(Product product, Category category, DimensionTemplate template) {
    }

    /**
     * 上传的数量单位和标准数量单位比出来的结果。
     *
     * @param kind   哪一种情况
     * @param factor 1 个上传单位等于多少个标准数量单位：一样时是 1，能换算时是换算比例，别的情况为 null
     */
    record UnitMatch(Kind kind, BigDecimal factor) {

        /** 哪一种情况。 */
        public enum Kind {
            /** 和标准数量单位一样。 */
            SAME,
            /** 不一样，但是维护了固定的换算关系。 */
            CONVERTIBLE,
            /** 不一样，也没有换算关系：按 MD-22 拒收（UNIT_MISMATCH）。 */
            MISMATCH,
            /** 这个品名没有标准数量单位（按吨位计量，或者是归口项），谈不上比。 */
            NOT_APPLICABLE
        }
    }

    /**
     * 品名配材质的判定结果。
     *
     * @param result    哪一种情况
     * @param handling  不符合时的处理：不合法时是那条规则写的处理；合法时是“超出规格范围时”的处理，没有写就是 NONE
     * @param specRange 合法组合的规格取值范围说明；没有时为 null
     */
    record CompatCheck(Result result, CompatRule.Handling handling, String specRange) {

        /** 哪一种情况。 */
        public enum Result {
            /** 有一条合法组合的规则。 */
            LEGAL,
            /** 只有不合法组合的规则。 */
            ILLEGAL,
            /** 没有规则说到这个材质。这里不替用的地方下结论：放行还是进人工，由用的地方定。 */
            NO_RULE
        }
    }
}
