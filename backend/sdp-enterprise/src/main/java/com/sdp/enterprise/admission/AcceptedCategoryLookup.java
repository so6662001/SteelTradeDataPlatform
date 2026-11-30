package com.sdp.enterprise.admission;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 准入要向品类主数据问的两件事。这个模块不依赖品类模块，由应用把品类的查询入口接到这里；
 * 没有接的时候用 {@link InMemoryAcceptedCategoryLookup} 里的固定清单。
 *
 * <p>受理范围会变（MD-16 由运营维护），所以每次用都现问，不把结果存在申请上。
 */
public interface AcceptedCategoryLookup {

    /**
     * 这些大类编码各自的情况。给的每个编码结果里都有一项；品类里没有的编码回
     * {@link CategoryAcceptance#unknown(String)}。
     */
    Map<String, CategoryAcceptance> lookup(Collection<String> categoryCodes);

    /** 申报经营大类时的可选项：存在而且启用的大类，顺序就是页面上显示的顺序。 */
    List<CategoryAcceptance> declarable();
}
