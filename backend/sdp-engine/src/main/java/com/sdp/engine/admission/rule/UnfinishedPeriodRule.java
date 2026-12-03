package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;

/**
 * 品名以下的查询不接受当期还没有结束的周期（PV-133 第 3 点）：范围最晚到上一个已经结束的整周期。
 * 当期至今的累计每天都在变，隔一天各查一次，相减就是一天的数。
 *
 * <p><b>这一点是需求文档的推断（N-89），业务方还没有确认</b>，所以单独一个类，改起来只动这里。
 *
 * <p>“已经结束”按业务日期算：范围的终点早于今天（东八区）。终点正好是今天的不算结束——今天还没有过完。
 * 终点是不是整周期的最后一天由 {@link WholePeriodRule} 管；数据有没有发布到这一天不在这里判断。
 */
public final class UnfinishedPeriodRule implements ScopedRule {

    @Override
    public void check(QueryShape shape, ShapeContext context) {
        if (shape.usesSubProduct() && !shape.to().isBefore(context.today())) {
            throw new QueryRejectedException(QueryRejectReason.PERIOD_NOT_FINISHED);
        }
    }
}
