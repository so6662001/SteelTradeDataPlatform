package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryDim;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;
import java.util.Set;

/**
 * 需求 21.21（V0.21，PRD 08 第 1.7 节）：品名以下的数只出全国的，不和省、地级市一起出。
 * 品名以下的维度作行、列，或者按材质、规格、壁厚等设了条件（条件取数），只要同时用到了省或地级市
 * （作行、列，或者选了某几个省、市），一律拒绝——是拒绝，不是屏蔽以后显示。
 *
 * <p><b>临时限制</b>。放开要同时满足三条：整张表的联立检查做完、反推测试通过、业务方再次确认；
 * 放开本身是放宽，不自动放开，也不做成开关。分品类披露粒度里的 subProductRegion 不是允许分地区的依据，这里不看它。
 *
 * <p>销售大区是另一条（{@link SubProductSalesRegionRule}，定稿）：以后放开省、市时改的是这一个类，那一条不动。
 */
public final class SubProductProvinceCityRule implements ShapeRule {

    @Override
    public void check(QueryShape shape) {
        if (!shape.usesSubProduct()) {
            return;
        }
        Set<QueryDim> regions = shape.subNationalRegions();
        if (regions.contains(QueryDim.PROVINCE) || regions.contains(QueryDim.CITY)) {
            throw new QueryRejectedException(QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
        }
    }
}
