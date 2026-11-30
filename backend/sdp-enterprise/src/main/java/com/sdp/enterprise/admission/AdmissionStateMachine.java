package com.sdp.enterprise.admission;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;

/**
 * SM-03 的规则：从现在的状态出发，这一方能不能走这条转换。只算，不读写任何东西。
 */
public final class AdmissionStateMachine {

    private AdmissionStateMachine() {
    }

    /**
     * 走这条转换以后的状态。
     *
     * @param current 现在的状态；还没有申请传 null
     * @throws BizException 这一方不能触发这条转换报 1102；从现在的状态出发没有这条转换报 3641
     */
    public static AdmissionStatus target(AdmissionStatus current, AdmissionTransition transition,
            AdmissionActor actor) {
        if (transition.actor() != actor) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        if (transition.from() != current) {
            throw new BizException(AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
        }
        return transition.to();
    }

    /**
     * 企业按“提交”的时候走的是哪条转换：还没有申请是第一次提交，退回补充是重新提交，登记意向是受理范围扩大后的重新提交。
     *
     * @throws BizException 待审核、已通过、暂缓的不能提交，报 3641
     */
    public static AdmissionTransition submissionFrom(AdmissionStatus current) {
        if (current == null) {
            return AdmissionTransition.SUBMIT;
        }
        return switch (current) {
            case RETURNED -> AdmissionTransition.RESUBMIT;
            case INTENT -> AdmissionTransition.RESUBMIT_AFTER_SCOPE_OPENED;
            case PENDING, APPROVED, DEFERRED ->
                throw new BizException(AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
        };
    }
}
