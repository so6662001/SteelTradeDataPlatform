package com.sdp.engine.admission.rule;

import java.util.List;

/**
 * 执行哪些规则、按什么顺序。写死在这里：不是配置，没有开关，外面增减不了。
 *
 * <p>顺序只影响“同时违反几条时报哪一条”，不影响拦不拦得住：每一条都独立判断，不依赖前面的规则先拦掉什么。
 *
 * <p>和地区有关的四条，更具体的在前：品名以下 × 省、市 → 品名以下 × 销售大区 → 品名 × 地区 → 只要用到地区。
 * 所以一个查询同时命中几条时，报的是说得最具体的那个原因；最后一条兜住前三条没说到的（大类 × 地区、不分品类的地区合计）。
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
            // 暂定（OQ-412，需求 N-103）：平台加的临时限制，分地区的表的联立检查通过、业务方确认以后拿掉这一行
            new SubNationalRegionProvisionalRule(),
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
