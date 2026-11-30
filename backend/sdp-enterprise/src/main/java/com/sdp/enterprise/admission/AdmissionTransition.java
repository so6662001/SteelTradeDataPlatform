package com.sdp.enterprise.admission;

/**
 * SM-03 状态图上的八条转换，一条不多一条不少（{@code AdmissionStateMachineTest} 读 PRD 原文逐条对）。
 *
 * <p>“已通过”以后没有转换：通过的申请不再变。企业再提交、运营再审核都按“当前状态不允许”拒绝。
 */
public enum AdmissionTransition {

    /** 第一次提交：还没有申请 → 待审核。 */
    SUBMIT("提交", null, AdmissionStatus.PENDING, AdmissionActor.ENTERPRISE),

    /** 退回补充：待审核 → 退回补充。 */
    RETURN("退回补充", AdmissionStatus.PENDING, AdmissionStatus.RETURNED, AdmissionActor.OPERATOR),

    /** 重新提交：退回补充 → 待审核。 */
    RESUBMIT("重新提交", AdmissionStatus.RETURNED, AdmissionStatus.PENDING, AdmissionActor.ENTERPRISE),

    /** 通过：待审核 → 已通过。 */
    APPROVE("通过", AdmissionStatus.PENDING, AdmissionStatus.APPROVED, AdmissionActor.OPERATOR),

    /** 登记意向：待审核 → 登记意向。 */
    REGISTER_INTENT("经营大类全部不在受理范围内", AdmissionStatus.PENDING, AdmissionStatus.INTENT,
            AdmissionActor.OPERATOR),

    /** 暂缓：待审核 → 暂缓。 */
    DEFER("企业类型未纳入", AdmissionStatus.PENDING, AdmissionStatus.DEFERRED, AdmissionActor.OPERATOR),

    /** 受理范围扩大、收到通知以后企业重新提交：登记意向 → 待审核。 */
    RESUBMIT_AFTER_SCOPE_OPENED("受理范围扩大后通知并重新提交", AdmissionStatus.INTENT, AdmissionStatus.PENDING,
            AdmissionActor.ENTERPRISE),

    /** 业务方确定纳入这类企业以后，运营把暂缓的申请放回待审核：暂缓 → 待审核。 */
    REOPEN("业务方确定纳入后", AdmissionStatus.DEFERRED, AdmissionStatus.PENDING, AdmissionActor.OPERATOR);

    private final String label;
    private final AdmissionStatus from;
    private final AdmissionStatus to;
    private final AdmissionActor actor;

    AdmissionTransition(String label, AdmissionStatus from, AdmissionStatus to, AdmissionActor actor) {
        this.label = label;
        this.from = from;
        this.to = to;
        this.actor = actor;
    }

    /** SM-03 状态图上这条边的说明。 */
    public String label() {
        return label;
    }

    /** 从哪个状态出发；还没有申请时是 null。 */
    public AdmissionStatus from() {
        return from;
    }

    public AdmissionStatus to() {
        return to;
    }

    /** 谁能触发。 */
    public AdmissionActor actor() {
        return actor;
    }
}
