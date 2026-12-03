package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryDim;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;

/**
 * 需求 21.21（V0.21，PRD 08 第 1.7 节）：销售大区只出到品名，品名以下不按销售大区出数。
 * 品名以下的维度作行、列或者设了条件，同时用到了销售大区（作行、列，或者选了某几个大区）的，一律拒绝。
 *
 * <p><b>定稿</b>。以后放开分省、分市的规格明细（{@link SubProductProvinceCityRule}），这一条仍然有效，
 * 所以两条分开写、分开测，不共用一个判断。
 *
 * <p>PV-23（两个分组只差少量成员时差集要满足门槛，否则后建的分组不可用）是销售大区自己的检查，不在这里，
 * 这一条不替代它，也不放宽它。
 */
public final class SubProductSalesRegionRule implements ShapeRule {

    @Override
    public void check(QueryShape shape) {
        if (shape.usesSubProduct() && shape.subNationalRegions().contains(QueryDim.SALES_REGION)) {
            throw new QueryRejectedException(QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION);
        }
    }
}
