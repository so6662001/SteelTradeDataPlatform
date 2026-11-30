package com.sdp.enterprise.qualification;

import java.util.List;

/**
 * 一份申请某一次提交申报的一个资格大类，连同初审对它的结论。
 *
 * @param steel              提交时这个大类是不是钢材
 * @param declaredProductIds 企业申报的自产品名
 * @param decision           初审的结论；还没有初审为 null
 * @param verifiedProductIds 初审核实的自产品名；还没有初审是空的
 */
public record ApplicationCategory(String categoryCode, boolean steel, List<Long> declaredProductIds,
        CategoryDecision decision, List<Long> verifiedProductIds) {

    public ApplicationCategory {
        declaredProductIds = declaredProductIds == null ? List.of() : List.copyOf(declaredProductIds);
        verifiedProductIds = verifiedProductIds == null ? List.of() : List.copyOf(verifiedProductIds);
    }

    public boolean registered() {
        return decision == CategoryDecision.REGISTER;
    }
}
