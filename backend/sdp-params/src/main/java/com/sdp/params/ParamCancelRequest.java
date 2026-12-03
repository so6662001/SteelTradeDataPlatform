package com.sdp.params;

import java.time.LocalDateTime;

/**
 * 一条变更最近一次的生效前撤销申请。
 *
 * @param status     走到哪了
 * @param applicant  申请撤销的人
 * @param appliedAt  申请的时间
 * @param reason     撤销的原因，必填
 * @param reviewer   复核（通过或驳回）撤销的人；还没复核、或者申请是随变更生效自动关闭的，为 null
 * @param reviewedAt 复核的时间；自动关闭的是变更生效的时刻
 * @param comment    复核意见；驳回时必有，自动关闭的是 {@link ParamCancelStatus#CLOSED_NOTE}
 */
public record ParamCancelRequest(ParamCancelStatus status, Actor applicant, LocalDateTime appliedAt, String reason,
        Actor reviewer, LocalDateTime reviewedAt, String comment) {

    /** 不带原因和意见。 */
    @Override
    public String toString() {
        return "ParamCancelRequest[" + status + "]";
    }
}
