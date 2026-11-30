package com.sdp.masterdata.category;

import java.util.Collection;
import java.util.Set;

/**
 * 材质字典那一边要回答的一个问题：这些标准牌号里哪些不存在。保存兼容性规则时用它核对牌号。
 *
 * <p>材质牌号与别名由 T-M1-03 做。它做出来以前，默认的实现什么都不拦（{@link #acceptAll()}）；
 * 它做出来以后登记一个这个接口的组件，兼容性规则保存时就会核对牌号，这边的代码不用改。
 * 兼容性规则里存的是标准牌号的文字，所以材质字典要让“标准牌号”这个文字保持唯一。
 */
@FunctionalInterface
public interface MaterialGradeLookup {

    /**
     * @param materialCodes 一批标准牌号
     * @return 其中在材质字典里不存在（或者已经停用）的那些；都存在时是空的
     */
    Set<String> unknown(Collection<String> materialCodes);

    /** 材质字典还没有的时候用：不核对。 */
    static MaterialGradeLookup acceptAll() {
        return codes -> Set.of();
    }
}
