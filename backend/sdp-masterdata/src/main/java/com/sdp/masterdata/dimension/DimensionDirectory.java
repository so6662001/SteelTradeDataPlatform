package com.sdp.masterdata.dimension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 统计维度、分段与取值表的查询入口，只读。配置了业务库的应用里自动有一个
 * （业务后台以外的应用要真的去读，还要先给它的数据库账号表级只读授权，见 backend/README.md“统计维度、分段与取值表”）。
 *
 * <p>给上传校验（M2）、聚合（M4）、字典接口（T-M1-06）用。回答四件事：某品名某维度有哪些标准取值；
 * 一个上报的规格写法归一成哪个标准取值（或者归不了）；落在哪个分段；理论重量是多少。
 *
 * <p>每次调用都去查库，不带缓存；缓存和字典版本由 T-M1-06 做。要逐行处理一批数据时，先用 {@link #product} 取一份
 * {@link ProductDimensions}，它读出来以后不再查库，再对每一行调它的方法。
 */
public interface DimensionDirectory {

    /**
     * 一个品名的统计维度一次读出来：各维度的定义、标准取值、别名、现行的分段，合并组、对照表、理论重量。
     * 品名不存在时返回空。
     */
    Optional<ProductDimensions> product(long productId);

    /** 一个模板的披露层级路径，从最细的一级到品名；模板不存在时是空的。 */
    List<RollupLevel> rollup(long templateId);

    /**
     * 某品名某维度已启用的标准取值，按排序号。品名不存在、没有这个维度、取值不在取值表里维护的，都是空的。
     *
     * @param dimCode 维度编码，如 SPEC、WALL_THICKNESS
     */
    default List<StdValue> stdValues(long productId, String dimCode) {
        return product(productId).map(p -> p.stdValues(dimCode)).orElse(List.of());
    }

    /**
     * 把一个上报的规格写法归一。品名不存在时返回空。
     *
     * @param enterpriseId 哪家企业报的；不分企业时给 0
     */
    default Optional<NormalizedSpec> normalize(long productId, String rawSpec, long enterpriseId) {
        return product(productId).map(p -> p.normalize(rawSpec, enterpriseId));
    }

    /** 一个型号每米的理论重量（千克）。品名不存在、理论重量表里没有这个型号时为空。 */
    default Optional<BigDecimal> theoryWeight(long productId, String model) {
        return product(productId).flatMap(p -> p.theoryWeight(model));
    }
}
