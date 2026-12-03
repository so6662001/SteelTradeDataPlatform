package com.sdp.engine.admission.rule;

import java.util.List;

/**
 * 执行哪些规则、按什么顺序。写死在这里：不是配置，没有开关，外面增减不了。
 *
 * <p>顺序只影响“同时违反几条时报哪一条”，不影响拦不拦得住：每一条都独立判断，不依赖前面的规则先拦掉什么。
 */
public final class QueryRules {

    /** 只看形态的规则。在读可见范围、披露粒度之前执行。 */
    public static final List<ShapeRule> SHAPE = List.of(
            // 需求 21.21，临时限制
            new SubProductProvinceCityRule(),
            // 需求 21.21，定稿
            new SubProductSalesRegionRule(),
            // 暂定（OQ-303、OQ-347）：业务方定了以后替换这一行
            new ProductRegionCrossProvisionalRule(),
            new SubProductSingleProductRule());

    /** 要对着大类的披露粒度、品名的情况判断的规则。 */
    public static final List<ScopedRule> SCOPED = List.of(
            new SpecLevelRule(),
            new WholePeriodRule(),
            // 推断（N-89）
            new UnfinishedPeriodRule(),
            new OpenRegionGrainRule(),
            new OpenTimeGrainRule(),
            // 自行决定，从严
            new OpenTimeRangeRule());

    private QueryRules() {
    }
}
