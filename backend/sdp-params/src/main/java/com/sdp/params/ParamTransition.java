package com.sdp.params;

import static com.sdp.params.ParamChangeStatus.CANCEL_REVIEW;
import static com.sdp.params.ParamChangeStatus.EFFECTIVE;
import static com.sdp.params.ParamChangeStatus.IN_REVIEW;
import static com.sdp.params.ParamChangeStatus.PENDING_EFFECTIVE;
import static com.sdp.params.ParamChangeStatus.REJECTED;
import static com.sdp.params.ParamChangeStatus.SUPERSEDED;
import static com.sdp.params.ParamChangeStatus.WITHDRAWN;

/**
 * 状态之间允许的转换。前十条就是 PRD 04 的 SM-26，一条不多一条不少（{@code ParamTransitionTest} 读 PRD 的状态图逐条核对）；
 * 代码里改状态只有这几个入口，每个入口都是带条件的更新（WHERE status = 原状态）。
 *
 * <p>生效前撤销要另一人复核（业务方 2026-12-01 确认，OQ-063）：先申请（{@link #REQUEST_CANCEL}），变更进入“撤销待复核”，
 * 另一人复核通过才算撤销（{@link #APPROVE_CANCEL}）；复核前到了生效时间照常生效（{@link #ACTIVATE_IN_CANCEL_REVIEW}）。
 *
 * <p>后两条不在 SM-26 里：SM-26 管的是“须双人复核的变更”。不须复核的参数没有“待复核”这一步，提交以后直接是“待生效”
 * （{@link #SUBMIT_WITHOUT_REVIEW}）；它的生效前撤销也照原来一个人就能撤销（{@link #CANCEL_WITHOUT_REVIEW}，
 * 暂定，OQ-304）。
 */
public enum ParamTransition {

    SUBMIT(null, IN_REVIEW, "提交变更，填写原因和生效时间", true),
    APPROVE(IN_REVIEW, PENDING_EFFECTIVE, "另一人复核通过", true),
    REJECT(IN_REVIEW, REJECTED, "复核驳回", true),
    WITHDRAW(IN_REVIEW, WITHDRAWN, "提交人撤回", true),
    ACTIVATE(PENDING_EFFECTIVE, EFFECTIVE, "到生效时间", true),
    REQUEST_CANCEL(PENDING_EFFECTIVE, CANCEL_REVIEW, "申请生效前撤销，填写原因", true),
    APPROVE_CANCEL(CANCEL_REVIEW, WITHDRAWN, "另一人复核通过撤销", true),
    REJECT_CANCEL(CANCEL_REVIEW, PENDING_EFFECTIVE, "撤销被驳回", true),
    ACTIVATE_IN_CANCEL_REVIEW(CANCEL_REVIEW, EFFECTIVE, "到生效时间", true),
    SUPERSEDE(EFFECTIVE, SUPERSEDED, "新版本生效", true),
    SUBMIT_WITHOUT_REVIEW(null, PENDING_EFFECTIVE, "提交不须复核的变更", false),
    CANCEL_WITHOUT_REVIEW(PENDING_EFFECTIVE, WITHDRAWN, "生效前撤销（不须复核的变更）", false);

    private final ParamChangeStatus from;
    private final ParamChangeStatus to;
    private final String trigger;
    private final boolean inSm26;

    ParamTransition(ParamChangeStatus from, ParamChangeStatus to, String trigger, boolean inSm26) {
        this.from = from;
        this.to = to;
        this.trigger = trigger;
        this.inSm26 = inSm26;
    }

    /** 原状态；新建一条变更时为 null。 */
    public ParamChangeStatus from() {
        return from;
    }

    public ParamChangeStatus to() {
        return to;
    }

    /** 由什么触发，SM-26 里的原文。 */
    public String trigger() {
        return trigger;
    }

    public boolean inSm26() {
        return inSm26;
    }
}
