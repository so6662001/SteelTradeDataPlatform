package com.sdp.engine.admission.rule;

import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.engine.admission.QueryDim;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;

/**
 * 规格层级不超过开放的范围（PV-61、PV-63）。限两次，取更严的：
 * <ol>
 *   <li>大类的披露粒度里“最细可查的规格层级”：只到品名的大类不提供材质和规格；只到材质的不提供规格</li>
 *   <li>品名当前的标准化深度（OQ-175）：材质要到 L3，规格、厚度、宽度、壁厚、第二维度要到 L4；
 *       “其他品名”归口固定是 L1，品名以下的都不提供</li>
 * </ol>
 * 另外，用到的维度要是这个品名的统计维度模板里有的（板材没有“壁厚”）。
 *
 * <p>规格到“段”还是到“实际取值”不在这里判断：那是披露层级路径和品名的披露粒度配置的事，由合并上卷做。
 */
public final class SpecLevelRule implements ScopedRule {

    @Override
    public void check(QueryShape shape, ShapeContext context) {
        if (!shape.usesSubProduct()) {
            return;
        }
        ShapeContext.ProductContext product = context.product();
        if (product == null) {
            throw new QueryRejectedException(QueryRejectReason.SUB_PRODUCT_NEEDS_SINGLE_PRODUCT);
        }
        for (QueryDim dim : shape.subProductDims()) {
            DisclosureSpecLevel needed = dim == QueryDim.MATERIAL ? DisclosureSpecLevel.MATERIAL
                    : DisclosureSpecLevel.SPEC_BAND;
            for (ShapeContext.CategoryContext category : context.categories()) {
                DisclosureGranularity granularity = category.granularity();
                if (needed.finerThan(granularity.specLevel())) {
                    throw new QueryRejectedException(QueryRejectReason.SPEC_LEVEL_NOT_OPEN);
                }
            }
            if (product.longTail() || product.depth() < needed.depth()) {
                throw new QueryRejectedException(QueryRejectReason.SPEC_LEVEL_BEYOND_DEPTH);
            }
            if (dim != QueryDim.MATERIAL && !product.templateDims().contains(dim.name())) {
                throw new QueryRejectedException(QueryRejectReason.DIMENSION_NOT_IN_TEMPLATE);
            }
        }
    }
}
