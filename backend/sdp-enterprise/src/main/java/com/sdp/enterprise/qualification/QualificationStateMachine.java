package com.sdp.enterprise.qualification;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.util.EnumSet;
import java.util.Set;

/**
 * SM-01 的规则：从现在的状态出发，这一方能不能走这条转换。只算，不读写任何东西。
 */
public final class QualificationStateMachine {

    /** 审核过程里的七条转换：一份申请（包括到期复核的申请）的步骤只按这七条走。 */
    static final Set<QualificationTransition> REVIEW_STEPS = EnumSet.of(QualificationTransition.REQUEST_SUPPLEMENT,
            QualificationTransition.RESUBMIT, QualificationTransition.FIRST_REJECT,
            QualificationTransition.FIRST_PASS, QualificationTransition.SECOND_RETURN,
            QualificationTransition.SECOND_REJECT, QualificationTransition.SECOND_PASS);

    private QualificationStateMachine() {
    }

    /**
     * 资格走这条转换以后的状态。
     *
     * @param current 现在的状态；还没有申请过传 {@link QualificationStatus#NONE}（传 null 也当未申请）
     * @throws BizException 这一方不能触发这条转换报 1102；从现在的状态出发没有这条转换报 3753
     */
    public static QualificationStatus target(QualificationStatus current, QualificationTransition transition,
            QualificationActor actor) {
        if (transition.actor() != actor) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        QualificationStatus from = current == null ? QualificationStatus.NONE : current;
        if (transition.from() != from) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        }
        return transition.to();
    }

    /**
     * 一份申请走审核过程里的一步以后的状态。步骤和 SM-01 里同名的转换是同一条规则（出发状态、到达状态、谁能触发）。
     *
     * @throws BizException 这一方不能触发报 1102；不是审核过程里的转换、或者申请现在不在这条转换出发的状态，报 3753
     */
    public static ApplicationStatus applicationTarget(ApplicationStatus current, QualificationTransition step,
            QualificationActor actor) {
        if (step.actor() != actor) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        if (!REVIEW_STEPS.contains(step) || current == null || step.from() != current.sameAs()) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        }
        return ApplicationStatus.of(step.to());
    }

    /**
     * 企业按“提交”的时候资格走的是哪条转换：未申请是提交申请，待补充是补充后重新提交，已驳回、已撤销是重新申请。
     *
     * @throws BizException 别的状态企业不能提交（已通过、已到期时交的是到期复核的材料，不改资格状态，不走这里），报 3753
     */
    public static QualificationTransition submissionFrom(QualificationStatus current) {
        QualificationStatus from = current == null ? QualificationStatus.NONE : current;
        return switch (from) {
            case NONE -> QualificationTransition.SUBMIT;
            case SUPPLEMENT -> QualificationTransition.RESUBMIT;
            case REJECTED -> QualificationTransition.REAPPLY_AFTER_REJECTED;
            case REVOKED -> QualificationTransition.REAPPLY_AFTER_REVOKED;
            case PENDING_FIRST, PENDING_SECOND, APPROVED, SUSPENDED, EXPIRED ->
                throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        };
    }

    /**
     * 到期复核的申请复核通过时资格走的是哪条转换：已通过是延续有效期，已到期是复核通过。
     *
     * @throws BizException 别的状态（已暂停要先恢复，已撤销要重新申请）报 3753
     */
    public static QualificationTransition renewalPassFrom(QualificationStatus current) {
        if (current == QualificationStatus.APPROVED) {
            return QualificationTransition.RENEW;
        }
        if (current == QualificationStatus.EXPIRED) {
            return QualificationTransition.REINSTATE_AFTER_EXPIRED;
        }
        throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
    }

    /**
     * 运营撤销时资格走的是哪条转换：已通过、已暂停各一条。
     *
     * @throws BizException 别的状态不能撤销，报 3753
     */
    public static QualificationTransition revocationFrom(QualificationStatus current) {
        if (current == QualificationStatus.APPROVED) {
            return QualificationTransition.REVOKE;
        }
        if (current == QualificationStatus.SUSPENDED) {
            return QualificationTransition.REVOKE_SUSPENDED;
        }
        throw new BizException(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
    }

    /** 这个状态下厂家是不是只能用资格认证和演示看板：只有“已通过”能用别的。 */
    public static boolean grantsAccess(QualificationStatus status) {
        return status == QualificationStatus.APPROVED;
    }
}
