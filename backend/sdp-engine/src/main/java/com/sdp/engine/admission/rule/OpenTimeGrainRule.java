package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;
import com.sdp.engine.admission.QueryTimeGrain;

/**
 * 时间不细于该品类开放的粒度（PRD 08 第 1.1 节第 2 步，PV-61）：按时间展开时，粒度不能比大类的最细时间粒度细。
 * 涉及几个大类时，每一个都要满足。
 */
public final class OpenTimeGrainRule implements ScopedRule {

    @Override
    public void check(QueryShape shape, ShapeContext context) {
        if (!shape.byTime()) {
            return;
        }
        for (ShapeContext.CategoryContext category : context.categories()) {
            if (shape.timeGrain().finerThan(QueryTimeGrain.of(category.granularity().finestTime()))) {
                throw new QueryRejectedException(QueryRejectReason.TIME_GRAIN_NOT_OPEN);
            }
        }
    }
}
