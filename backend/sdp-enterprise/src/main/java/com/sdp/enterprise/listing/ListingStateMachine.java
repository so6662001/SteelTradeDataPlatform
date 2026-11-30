package com.sdp.enterprise.listing;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;

/**
 * SM-05 的规则：从现在的状态出发，这一方能不能走这条转换。只算，不读写任何东西。
 */
public final class ListingStateMachine {

    private ListingStateMachine() {
    }

    /**
     * 走这条转换以后的状态。
     *
     * @param current 现在的状态；没有上架记录的企业是 {@link ListingStatus#NOT_LISTED}
     * @throws BizException 这一方不能触发这条转换报 1102；从现在的状态出发没有这条转换报 3771
     */
    public static ListingStatus target(ListingStatus current, ListingTransition transition, ListingActor actor) {
        if (!transition.actors().contains(actor)) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        if (transition.from() != current) {
            throw new BizException(ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        }
        return transition.to();
    }

    /**
     * 企业按“申请上架”的时候走的是哪条转换：未上架是第一次申请，已下架是重新申请。
     *
     * @throws BizException 待审核、已上架的不能申请，报 3771
     */
    public static ListingTransition applicationFrom(ListingStatus current) {
        return switch (current) {
            case NOT_LISTED -> ListingTransition.APPLY;
            case DELISTED -> ListingTransition.REAPPLY;
            case PENDING, LISTED -> throw new BizException(ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED);
        };
    }
}
