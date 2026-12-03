package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;

/**
 * <b>暂定规则</b>（OQ-303、OQ-347）：“品名 ×（省、地级市、销售大区）”的交叉一律拒绝。
 *
 * <p>为什么：T-M4-19 的试算证实，照现有规则（逐格判定、逐条线补充屏蔽、PV-23），“省 × 品名”的表和销售大区
 * 在品名一级的数都能用发布出来的数加减出不够门槛的合计。怎么补由业务方定；定下来以前按已登记的最保守办法，
 * 这种交叉的出数路径不打开。
 *
 * <p>拦的是：用到了品名一级（按品名作行、列，或者选了品名），同时用到了省、地级市或销售大区
 * （作行、列，或者选了某几个）。品名以下的层级必然先选了品名，所以也落在这里面；不过它们另有
 * {@link SubProductProvinceCityRule}、{@link SubProductSalesRegionRule} 两条先拦住，那两条不依赖这一条。
 *
 * <p>这一条和需求 21.21 的两条是分开的：业务方定了以后，替换或者删掉的是这一个类（和 {@link QueryRules} 里的一行、
 * 它自己的拒绝原因、它自己的测试），21.21 的两条原样留着。它不是配置开关，这里也没有实现联立检查。
 */
public final class ProductRegionCrossProvisionalRule implements ShapeRule {

    @Override
    public void check(QueryShape shape) {
        if (shape.usesProduct() && !shape.subNationalRegions().isEmpty()) {
            throw new QueryRejectedException(QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
        }
    }
}
