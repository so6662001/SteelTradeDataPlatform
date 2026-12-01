package com.sdp.enterprise.scope;

import java.util.EnumSet;
import java.util.Set;

/**
 * SM-02 状态图上的八条转换，一条不多一条不少（{@code ScopeChangeStateMachineTest} 读 PRD 原文逐条对）。
 * 从“开始”出发的两条 {@link #from()} 是 null。
 *
 * <p>“减少、到期、撤销、集团关联变化、品类树调整”那一条这一批只有“减少”会走到。
 */
public enum ScopeChangeTransition {

    /** 开始 → 待资格审核。 */
    APPLY_ADD("厂家申请增加资格大类", null, ScopeChangeStatus.PENDING_QUALIFICATION,
            EnumSet.of(ScopeChangeActor.ENTERPRISE_ADMIN)),
    /** 开始 → 待复核。厂家自己发起（须先确认受影响内容）或者运营发起。 */
    INITIATE("减少、到期、撤销、集团关联变化、品类树调整", null, ScopeChangeStatus.PENDING_REVIEW,
            EnumSet.of(ScopeChangeActor.ENTERPRISE_ADMIN, ScopeChangeActor.OPERATOR)),
    /** 待资格审核 → 待复核。资格审核是运营做的。 */
    QUALIFICATION_PASS("资格审核通过", ScopeChangeStatus.PENDING_QUALIFICATION, ScopeChangeStatus.PENDING_REVIEW,
            EnumSet.of(ScopeChangeActor.OPERATOR)),
    /** 待资格审核 → 已驳回。 */
    QUALIFICATION_REJECT("资格审核不通过", ScopeChangeStatus.PENDING_QUALIFICATION, ScopeChangeStatus.REJECTED,
            EnumSet.of(ScopeChangeActor.OPERATOR)),
    /** 待复核 → 待生效。复核人不是发起人。 */
    REVIEW_APPROVE("复核通过", ScopeChangeStatus.PENDING_REVIEW, ScopeChangeStatus.PENDING_EFFECTIVE,
            EnumSet.of(ScopeChangeActor.OPERATOR)),
    /** 待复核 → 已驳回。 */
    REVIEW_REJECT("复核驳回", ScopeChangeStatus.PENDING_REVIEW, ScopeChangeStatus.REJECTED,
            EnumSet.of(ScopeChangeActor.OPERATOR)),
    /** 待复核 → 已撤回。谁发起的谁撤回。 */
    WITHDRAW("发起人撤回", ScopeChangeStatus.PENDING_REVIEW, ScopeChangeStatus.WITHDRAWN,
            EnumSet.of(ScopeChangeActor.ENTERPRISE_ADMIN, ScopeChangeActor.OPERATOR)),
    /** 待生效 → 已执行。 */
    EXECUTE("到生效日自动执行", ScopeChangeStatus.PENDING_EFFECTIVE, ScopeChangeStatus.EXECUTED,
            EnumSet.of(ScopeChangeActor.SCHEDULER));

    private final String label;
    private final ScopeChangeStatus from;
    private final ScopeChangeStatus to;
    private final Set<ScopeChangeActor> actors;

    ScopeChangeTransition(String label, ScopeChangeStatus from, ScopeChangeStatus to, Set<ScopeChangeActor> actors) {
        this.label = label;
        this.from = from;
        this.to = to;
        this.actors = actors;
    }

    /** SM-02 状态图上这条边的说明。 */
    public String label() {
        return label;
    }

    /** 从哪个状态出发；从“开始”出发为 null。 */
    public ScopeChangeStatus from() {
        return from;
    }

    public ScopeChangeStatus to() {
        return to;
    }

    /** 谁能触发。 */
    public Set<ScopeChangeActor> actors() {
        return actors;
    }
}
