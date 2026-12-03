package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;
import com.sdp.engine.admission.QueryTimeGrain;
import java.time.LocalDate;

/**
 * 大类的最细时间粒度比日粗时（周、旬、月），时间范围和按时间展开的每一段都要由这个粒度的整周期拼成，
 * 而且周期已经结束〔自行决定，从严；见 T-M4-06 的待确认问题〕。
 *
 * <p>PRD 08 第 1.1 节第 2 步写的是“时间不细于该品类开放的粒度”，没有写时间范围的起止。不管起止的话，
 * 最细到旬的大类查“1 日至 23 日”和“1 日至 20 日”各一次，相减就是 21 至 23 日的数，比旬细（PV-24 的减法）；
 * 当期至今的累计隔一天各查一次，相减就是一天的数。所以这里对范围的起止也按开放的粒度要求：
 * <ul>
 *   <li>起点是这个粒度某个周期的第一天，终点是某个周期的最后一天</li>
 *   <li>终点早于今天（周期已经结束）</li>
 *   <li>按更粗的粒度展开时，每一段的边界也要落在这个粒度的周期边界上（周和旬、月不嵌套，按月展开会切出零头的几天）</li>
 * </ul>
 * 最细时间粒度是日的大类不受这一条影响：任意起止都可以，日粒度本身要不要并入更长的周期由第 7 步以后的判定管（PV-24）。
 *
 * <p>这是从严的推断，单独一个类；业务方不要这样时删掉这个类和 {@link QueryRules} 里的一行。
 */
public final class OpenTimeRangeRule implements ScopedRule {

    @Override
    public void check(QueryShape shape, ShapeContext context) {
        for (ShapeContext.CategoryContext category : context.categories()) {
            QueryTimeGrain open = QueryTimeGrain.of(category.granularity().finestTime());
            if (open == QueryTimeGrain.DAY) {
                continue;
            }
            if (!open.startsPeriod(shape.from()) || !open.endsPeriod(shape.to())
                    || !shape.to().isBefore(context.today())) {
                throw new QueryRejectedException(QueryRejectReason.TIME_RANGE_NOT_OPEN);
            }
            if (shape.byTime()) {
                QueryTimeGrain grain = shape.timeGrain();
                LocalDate next = grain.periodEnd(shape.from()).plusDays(1);
                while (!next.isAfter(shape.to())) {
                    if (!open.startsPeriod(next)) {
                        throw new QueryRejectedException(QueryRejectReason.TIME_RANGE_NOT_OPEN);
                    }
                    next = grain.periodEnd(next).plusDays(1);
                }
            }
        }
    }
}
