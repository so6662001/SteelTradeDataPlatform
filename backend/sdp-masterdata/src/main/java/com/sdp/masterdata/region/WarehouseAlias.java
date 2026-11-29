package com.sdp.masterdata.region;

/**
 * 标准仓库的匹配词表里的一个词：标准名称或者别名。
 *
 * @param aliasId     标识
 * @param warehouseId 指向哪个标准仓库
 * @param cityCode    仓库所在的地级代码
 * @param alias       词的原样
 * @param aliasNorm   归一以后的词（{@link WarehouseNames#normalize}）
 * @param kind        标准名称还是别名
 * @param source      怎么来的
 */
public record WarehouseAlias(long aliasId, long warehouseId, String cityCode, String alias, String aliasNorm,
                             Kind kind, Source source) {

    /** 标准名称还是别名。 */
    public enum Kind {
        NAME,
        ALIAS
    }

    /** 这个词是怎么来的。 */
    public enum Source {
        /** 仓库的标准名称。 */
        STANDARD,
        /** 人工维护的别名。 */
        MANUAL,
        /** 仓库改名以后留下的旧名称。 */
        RENAME,
        /** 合并时从被合并的仓库迁过来的名称和别名。 */
        MERGE
    }
}
