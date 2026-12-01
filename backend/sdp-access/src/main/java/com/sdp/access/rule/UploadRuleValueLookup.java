package com.sdp.access.rule;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * 条件里的取值在主数据里认不认得。大类、品名、材质、品牌、地区都是主数据（sdp-masterdata）的内容，
 * 这个模块不能依赖主数据模块，所以由引用它的应用提供实现（适配器）；应用里没有实现时用默认的“都核对不了”。
 *
 * <p>核对得了的维度：认不得的取值保存不了（3969），名称用主数据里的；核对不了的维度：取值照存，名称用页面带来的。
 * 仓库是企业自己 ERP 里的编码，客户类型、计量类型是固定的几个值，都不经过这里。
 */
public interface UploadRuleValueLookup {

    /**
     * @param dim    大类、品名、材质、品牌、仓库所在地、流向地之一
     * @param values 要核对的取值（编码）
     * @return 这个维度核对不了时为空；核对得了时是认得的取值和它的名称（认不得的不在里面）
     */
    Optional<Map<String, String>> known(UploadRuleDim dim, Collection<String> values);
}
