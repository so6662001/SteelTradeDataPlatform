package com.sdp.masterdata.mill;

import java.util.Collection;
import java.util.Map;

/**
 * 企业档案那一边要回答的一个问题：这些企业叫什么。运营后台的品牌列表要显示“登记在哪家企业名下”的名称。
 *
 * <p>品牌的归属只记一个企业标识，主数据模块不依赖企业模块、也不读企业表，所以在这里定义接口；
 * 应用里登记了这个接口的组件，品牌列表就带上名称，没有登记时名称是空的（{@link #none()}）。
 * 只用于显示，不参与本厂品牌的判断。
 */
@FunctionalInterface
public interface BrandOwnerNameLookup {

    /**
     * @param enterpriseIds 货袋子的企业标识
     * @return 查得到的那些：企业标识到名称；查不到的不在结果里
     */
    Map<Long, String> namesOf(Collection<Long> enterpriseIds);

    /** 还没有接上企业档案的时候用：谁的名称都查不到。 */
    static BrandOwnerNameLookup none() {
        return enterpriseIds -> Map.of();
    }
}
