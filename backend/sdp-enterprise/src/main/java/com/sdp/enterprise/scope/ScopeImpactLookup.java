package com.sdp.enterprise.scope;

import java.util.Collection;
import java.util.Map;

/**
 * 减少资格大类之前，问“去掉这些大类会影响什么”（UP-117、OP-26）：只因它入池的企业、含它的导出文件、定时任务、查询方案各多少。
 *
 * <p>这些数在数据池、导出、查询方案各自的模块里，企业模块不依赖它们，所以在这里定一个接口，由应用把实现接上。
 * 现在还没有一个模块能回答，默认的实现一律回答“没有来源”。
 */
public interface ScopeImpactLookup {

    /** 没有来源：每个大类都是 {@link ScopeImpact#UNKNOWN}。 */
    ScopeImpactLookup UNAVAILABLE = (buyerId, enterpriseId, categoryCodes) -> Map.of();

    /**
     * 逐个大类回答。
     *
     * @param buyerId       购买主体（数据池、导出、查询方案都按它算）
     * @param enterpriseId  资格登记在哪家成员企业名下
     * @param categoryCodes 要去掉的大类
     * @return 大类编码 → 受影响的内容；回答不了的大类不放进来
     */
    Map<String, ScopeImpact> impactOf(long buyerId, long enterpriseId, Collection<String> categoryCodes);
}
