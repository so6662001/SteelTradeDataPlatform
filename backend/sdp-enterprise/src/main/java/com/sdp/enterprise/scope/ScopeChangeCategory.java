package com.sdp.enterprise.scope;

import java.util.List;

/**
 * 变更单涉及的一个资格大类。
 *
 * @param steel      发起时这个大类是不是钢材
 * @param productIds 自产品名。增加：先是申报的，资格审核通过后是核实的；减少：发起时登记着的
 * @param impact     减少：去掉这个大类受影响的内容；增加的是 {@link ScopeImpact#UNKNOWN}
 */
public record ScopeChangeCategory(long changeId, String categoryCode, long enterpriseId, boolean steel,
        List<Long> productIds, ScopeImpact impact) {

    public ScopeChangeCategory {
        productIds = productIds == null ? List.of() : List.copyOf(productIds);
        impact = impact == null ? ScopeImpact.UNKNOWN : impact;
    }
}
