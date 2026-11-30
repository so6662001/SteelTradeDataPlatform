package com.sdp.enterprise.qualification;

/**
 * SM-01 状态图上的十七条转换，一条不多一条不少（{@code QualificationStateMachineTest} 读 PRD 原文逐条对）。
 *
 * <p>状态图上“运营撤销”“重新申请”各画了两条（出发的状态不同），这里各是两项。
 */
public enum QualificationTransition {

    /** 提交申请：未申请 → 待初审。 */
    SUBMIT("提交申请", QualificationStatus.NONE, QualificationStatus.PENDING_FIRST,
            QualificationActor.ENTERPRISE_ADMIN),
    /** 要求补充：待初审 → 待补充。 */
    REQUEST_SUPPLEMENT("要求补充", QualificationStatus.PENDING_FIRST, QualificationStatus.SUPPLEMENT,
            QualificationActor.OPERATOR),
    /** 补充后重新提交：待补充 → 待初审。 */
    RESUBMIT("补充后重新提交", QualificationStatus.SUPPLEMENT, QualificationStatus.PENDING_FIRST,
            QualificationActor.ENTERPRISE_ADMIN),
    /** 初审驳回：待初审 → 已驳回。 */
    FIRST_REJECT("初审驳回", QualificationStatus.PENDING_FIRST, QualificationStatus.REJECTED,
            QualificationActor.OPERATOR),
    /** 初审通过：待初审 → 待复核。 */
    FIRST_PASS("初审通过", QualificationStatus.PENDING_FIRST, QualificationStatus.PENDING_SECOND,
            QualificationActor.OPERATOR),
    /** 复核退回：待复核 → 待初审。 */
    SECOND_RETURN("复核退回", QualificationStatus.PENDING_SECOND, QualificationStatus.PENDING_FIRST,
            QualificationActor.OPERATOR),
    /** 复核驳回：待复核 → 已驳回。 */
    SECOND_REJECT("复核驳回", QualificationStatus.PENDING_SECOND, QualificationStatus.REJECTED,
            QualificationActor.OPERATOR),
    /** 复核通过：待复核 → 已通过。 */
    SECOND_PASS("复核通过", QualificationStatus.PENDING_SECOND, QualificationStatus.APPROVED,
            QualificationActor.OPERATOR),
    /** 驳回以后重新申请：已驳回 → 待初审。 */
    REAPPLY_AFTER_REJECTED("重新申请", QualificationStatus.REJECTED, QualificationStatus.PENDING_FIRST,
            QualificationActor.ENTERPRISE_ADMIN),
    /** 到期复核通过，延续有效期：已通过 → 已通过。 */
    RENEW("到期复核通过，延续有效期", QualificationStatus.APPROVED, QualificationStatus.APPROVED,
            QualificationActor.OPERATOR),
    /** 运营暂停：已通过 → 已暂停。 */
    SUSPEND("运营暂停", QualificationStatus.APPROVED, QualificationStatus.SUSPENDED, QualificationActor.OPERATOR),
    /** 恢复：已暂停 → 已通过。 */
    RESUME("恢复", QualificationStatus.SUSPENDED, QualificationStatus.APPROVED, QualificationActor.OPERATOR),
    /** 有效期届满未通过复核：已通过 → 已到期。调度任务触发。 */
    EXPIRE("有效期届满未通过复核", QualificationStatus.APPROVED, QualificationStatus.EXPIRED,
            QualificationActor.SCHEDULER),
    /** 到期以后复核通过：已到期 → 已通过。 */
    REINSTATE_AFTER_EXPIRED("复核通过", QualificationStatus.EXPIRED, QualificationStatus.APPROVED,
            QualificationActor.OPERATOR),
    /** 运营撤销有效的资格：已通过 → 已撤销。 */
    REVOKE("运营撤销", QualificationStatus.APPROVED, QualificationStatus.REVOKED, QualificationActor.OPERATOR),
    /** 运营撤销暂停中的资格：已暂停 → 已撤销。 */
    REVOKE_SUSPENDED("运营撤销", QualificationStatus.SUSPENDED, QualificationStatus.REVOKED,
            QualificationActor.OPERATOR),
    /** 撤销以后重新申请：已撤销 → 待初审。 */
    REAPPLY_AFTER_REVOKED("重新申请", QualificationStatus.REVOKED, QualificationStatus.PENDING_FIRST,
            QualificationActor.ENTERPRISE_ADMIN);

    private final String label;
    private final QualificationStatus from;
    private final QualificationStatus to;
    private final QualificationActor actor;

    QualificationTransition(String label, QualificationStatus from, QualificationStatus to,
            QualificationActor actor) {
        this.label = label;
        this.from = from;
        this.to = to;
        this.actor = actor;
    }

    /** SM-01 状态图上这条边的说明。 */
    public String label() {
        return label;
    }

    /** 从哪个状态出发。 */
    public QualificationStatus from() {
        return from;
    }

    public QualificationStatus to() {
        return to;
    }

    /** 谁能触发。 */
    public QualificationActor actor() {
        return actor;
    }
}
