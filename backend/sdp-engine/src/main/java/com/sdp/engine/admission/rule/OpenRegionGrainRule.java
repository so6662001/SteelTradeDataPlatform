package com.sdp.engine.admission.rule;

import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.engine.admission.QueryDim;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;

/**
 * 地区不细于该品类开放的粒度（PRD 08 第 1.1 节第 2 步，PV-61）：大类的最细地区粒度是省时，不接受地级市
 * （作行、列，或者选了某几个市）。涉及几个大类时，每一个都要满足。
 *
 * <p>这里只管品名一级和以上的地区粒度（披露粒度的 finestRegion）。品名以下的层级不和任何地区一起出，
 * 由 {@link SubProductProvinceCityRule}、{@link SubProductSalesRegionRule} 管，不看 subProductRegion。
 */
public final class OpenRegionGrainRule implements ScopedRule {

    @Override
    public void check(QueryShape shape, ShapeContext context) {
        if (!shape.subNationalRegions().contains(QueryDim.CITY)) {
            return;
        }
        for (ShapeContext.CategoryContext category : context.categories()) {
            if (DisclosureRegionGrain.CITY.finerThan(category.granularity().finestRegion())) {
                throw new QueryRejectedException(QueryRejectReason.REGION_GRAIN_NOT_OPEN);
            }
        }
    }
}
