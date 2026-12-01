package com.sdp.enterprise.scope;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;

/**
 * SM-02 的规则：从现在的状态出发，这一方能不能走这条转换。只算，不读写任何东西。
 */
public final class ScopeChangeStateMachine {

    private ScopeChangeStateMachine() {
    }

    /**
     * 变更单走这条转换以后的状态。
     *
     * @param current 现在的状态；还没有这张变更单（要新建）传 null
     * @throws BizException 这一方不能触发这条转换报 1102；从现在的状态出发没有这条转换报 3911
     */
    public static ScopeChangeStatus target(ScopeChangeStatus current, ScopeChangeTransition transition,
            ScopeChangeActor actor) {
        if (!transition.actors().contains(actor)) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        if (transition.from() != current) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED);
        }
        return transition.to();
    }
}
