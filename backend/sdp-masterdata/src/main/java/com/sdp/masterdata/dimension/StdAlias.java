package com.sdp.masterdata.dimension;

/**
 * 标准规格的别名、标准取值的等价写法：一种写法对到一个标准取值（MD-26、MD-34、MD-40）。
 *
 * @param aliasId      标识
 * @param productId    品名
 * @param dimId        维度
 * @param matchKey     匹配用的写法
 * @param enterpriseId 只对哪家企业起作用；0 是全部企业
 * @param aliasText    登记时的原写法
 * @param valueId      对到哪个标准取值
 */
public record StdAlias(long aliasId, long productId, long dimId, String matchKey, long enterpriseId,
                       String aliasText, long valueId) {

    /** “全部企业”。 */
    public static final long ALL_ENTERPRISES = 0L;
}
