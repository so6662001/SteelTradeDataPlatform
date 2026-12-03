package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryShape;

/**
 * 只看查询形态本身就能判断的规则：不用知道是哪个大类、哪个品名，也不读任何配置。不合要求时抛
 * {@link com.sdp.engine.admission.QueryRejectedException}。
 */
public interface ShapeRule {

    void check(QueryShape shape);
}
