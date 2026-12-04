package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;

/**
 * <b>暂定规则</b>（OQ-412 已确认；需求 21.25：补法定为整张表联立检查、实现并经业务方批准以前临时限制全部保持）：查询只要用到省、地级市或销售大区，不管品类到哪一级，一律拒绝。
 * 地区只接受全国。
 *
 * <p>为什么：T-M4-19 证实，两个方向都出合计、每个方向有三个以上成员的表都有同样的联立问题——用发布出来的数加减，
 * 能得到不够门槛的合计。“省 × 品名”是这样，“省 × 大类”也是这样；只按省、不分品类的合计，联立检查通过以前同样不打开。
 * 所以上游所有分省、分市、分销售大区的数先都不提供，全国的照常。
 *
 * <p><b>这是临时限制，业务方 2026-12-03 确认保持。</b>放开的条件是：联立检查覆盖到分地区的表、反推测试通过、业务方批准。
 *
 * <p>拦的是：省、地级市、销售大区里的任何一个，作行、作列，或者设了条件（只设条件、不展开也算——
 * 只看某一个省的全国形态的表，和分省的表里的一行是同一个数）。不看查询里有没有品类、品类到哪一级。
 * 全国（{@code NATION}）不拦，没有地区维度的查询不拦。
 *
 * <p>它和另外三条是分开的，互不依赖，可以各自单独拿掉：
 * <ul>
 *   <li>{@link SubProductProvinceCityRule}：品名以下 × 省、市，需求 21.21 的临时限制</li>
 *   <li>{@link SubProductSalesRegionRule}：品名以下 × 销售大区，需求 21.21 的定稿，以后也不放开</li>
 *   <li>{@link ProductRegionCrossProvisionalRule}：品名 × 省、市、销售大区，等业务方选品名一级怎么补（OQ-303、OQ-347）</li>
 * </ul>
 * 这一条拿掉以后，那三条照旧拦它们各自的形态；那三条拿掉以后，这一条自己也拦得住它们的形态（都用到了地区）。
 * 几条同时命中时报哪一个原因，看 {@link QueryRules} 里的顺序：更具体的在前，这一条在那三条后面。
 *
 * <p>它不是配置开关，从外面关不掉；这里没有实现联立检查，也没有选任何一种修补办法。
 */
public final class SubNationalRegionProvisionalRule implements ShapeRule {

    @Override
    public void check(QueryShape shape) {
        if (!shape.subNationalRegions().isEmpty()) {
            throw new QueryRejectedException(QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
        }
    }
}
