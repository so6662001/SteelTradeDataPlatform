package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryShape;

/**
 * 要对着所涉大类的披露粒度、所选品名的情况才能判断的规则。不合要求时抛
 * {@link com.sdp.engine.admission.QueryRejectedException}。
 */
public interface ScopedRule {

    void check(QueryShape shape, ShapeContext context);
}
