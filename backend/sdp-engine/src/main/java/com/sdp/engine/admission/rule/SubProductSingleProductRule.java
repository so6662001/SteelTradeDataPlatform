package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryDim;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;

/**
 * 用到品名以下的层级时，要先选定恰好一个品名〔自行决定〕。
 *
 * <p>依据：品名以下有哪些维度由品名归属的统计维度模板定，披露层级路径的最后一级是品名（PRD 08 第 3 节），
 * 标准化深度也是按品名的；PRD 07 的多维查询、原型都是“选定单一品名后”才给规格条件。跨几个品名看材质或规格，
 * PRD 没有写怎么合并，这里不放。
 */
public final class SubProductSingleProductRule implements ShapeRule {

    @Override
    public void check(QueryShape shape) {
        if (shape.usesSubProduct() && shape.members(QueryDim.PRODUCT).size() != 1) {
            throw new QueryRejectedException(QueryRejectReason.SUB_PRODUCT_NEEDS_SINGLE_PRODUCT);
        }
    }
}
