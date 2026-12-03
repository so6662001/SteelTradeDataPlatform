package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;
import com.sdp.engine.admission.QueryTimeGrain;

/**
 * 品名以下的查询只能选整周期（PV-133 第 1、2 点，已确认 N-86；V0.14 已确认材质一级也算品名以下）。
 *
 * <p>查询用到品名以下的层级时（作行、列，或者按材质、规格、壁厚、厚度、宽度、分段设了条件）：
 * <ul>
 *   <li>时间范围的起点是某个整周期的第一天，终点是某个整周期的最后一天，可以跨多个周期</li>
 *   <li>整周期是旬、月、季、年这一套互相嵌套的自然周期，不含周。取哪一级读这个大类的配置（披露粒度的 wholePeriod，
 *       读取入口给的是实际执行的值），不写死</li>
 *   <li>按时间展开时，粒度只能是不比这一级细的旬、月、季、年；日和周不提供</li>
 * </ul>
 * 当期没有结束的周期是另一条（{@link UnfinishedPeriodRule}）。
 */
public final class WholePeriodRule implements ScopedRule {

    @Override
    public void check(QueryShape shape, ShapeContext context) {
        if (!shape.usesSubProduct()) {
            return;
        }
        for (ShapeContext.CategoryContext category : context.categories()) {
            QueryTimeGrain period = QueryTimeGrain.of(category.granularity().wholePeriod());
            if (!period.startsPeriod(shape.from()) || !period.endsPeriod(shape.to())) {
                throw new QueryRejectedException(QueryRejectReason.WHOLE_PERIOD_REQUIRED);
            }
            if (shape.byTime() && (!shape.timeGrain().wholePeriodKind() || shape.timeGrain().finerThan(period))) {
                throw new QueryRejectedException(QueryRejectReason.WHOLE_PERIOD_TIME_GRAIN);
            }
        }
    }
}
