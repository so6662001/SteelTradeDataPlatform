package com.sdp.app.biz.params;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.params.ChangeDirection;
import com.sdp.params.Actor;
import com.sdp.params.EffectiveMode;
import com.sdp.params.ParamCancelStatus;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamViews.ChangeView;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;

/**
 * 一条变更（契约的 ParamChange）。列表里不带内容的原文，只带给人看的写法；原文在详情里。
 * 人只给姓名，不给账号和用户标识。“能不能”的几个字段只用来决定页面上显示什么，执行时服务端再判。
 * 是“一起改”的变更单里的一条时带 pair：这张变更单和同一张单子里别的各条变更。
 *
 * <p>T-M0-12 返工加的字段都是选填的（老的调用方不认识也不受影响）：提前公告关没关、关闭的原因、公告排在哪天发、
 * 发没发出；最近一次生效前撤销申请（cancel 开头的几个）和当前的人能不能复核它。
 *
 * <p>T-M4-25 加的 impact 也是选填的：这条变更生效时会跟着改的别的对象（提交时算出来存在变更单上的那一份）。
 * 待复核、待生效、变更历史都是这个结构，所以三处都带着。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParamChangeDto(
        @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
        @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
        @Schema(requiredMode = RequiredMode.REQUIRED) String paramType,
        @Schema(requiredMode = RequiredMode.REQUIRED) String paramTypeName,
        @Schema(requiredMode = RequiredMode.REQUIRED) String objectKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String objectName,
        @Schema(requiredMode = RequiredMode.REQUIRED) ParamChangeStatus status,
        @Schema(requiredMode = RequiredMode.REQUIRED) ChangeDirection direction,
        String beforeLabel,
        @Schema(requiredMode = RequiredMode.REQUIRED) String afterLabel,
        @Schema(requiredMode = RequiredMode.REQUIRED) String reason,
        @Schema(requiredMode = RequiredMode.REQUIRED) EffectiveMode effectiveMode,
        OffsetDateTime effectiveAt,
        @Schema(requiredMode = RequiredMode.REQUIRED) int announceDays,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean reviewRequired,
        Integer versionNo,
        @Schema(requiredMode = RequiredMode.REQUIRED) String submitterName,
        @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean submittedByMe,
        String reviewerName,
        OffsetDateTime reviewedAt,
        String reviewComment,
        String withdrawnByName,
        OffsetDateTime withdrawnAt,
        String withdrawReason,
        OffsetDateTime activatedAt,
        OffsetDateTime supersededAt,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean canApprove,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean canWithdraw,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean canCancel,
        ParamPairInfoDto pair,
        boolean announceOff,
        String announceOffReason,
        OffsetDateTime announcePlannedAt,
        boolean announced,
        OffsetDateTime announcedAt,
        ParamCancelStatus cancelStatus,
        String cancelApplicantName,
        OffsetDateTime cancelAppliedAt,
        String cancelReason,
        String cancelReviewerName,
        OffsetDateTime cancelReviewedAt,
        String cancelReviewComment,
        boolean canReviewCancel,
        ParamChangeImpactDto impact) {

    static ParamChangeDto of(ChangeView view) {
        ParamChange change = view.change();
        com.sdp.params.ParamCancelRequest cancel = change.cancelRequest();
        return new ParamChangeDto(Long.toString(change.changeId()), change.changeNo(), change.paramType(),
                view.typeLabel(), change.objectKey(), change.objectName(), change.status(), change.direction(),
                change.beforeLabel(), change.afterLabel(), change.reason(), change.effectiveMode(),
                ParamTimes.toApi(change.effectiveAt()), change.announceDays(), change.reviewRequired(),
                change.versionNo(), change.submitter().name(), ParamTimes.toApi(change.submittedAt()),
                view.submittedByMe(), name(change.reviewer()), ParamTimes.toApi(change.reviewedAt()),
                change.reviewComment(), name(change.withdrawnBy()), ParamTimes.toApi(change.withdrawnAt()),
                change.withdrawReason(), ParamTimes.toApi(change.activatedAt()),
                ParamTimes.toApi(change.supersededAt()), view.canApprove(), view.canWithdraw(), view.canCancel(),
                ParamPairInfoDto.of(view.pair()),
                change.announceOff(), change.announceOffReason(), ParamTimes.toApi(view.announceAt()),
                view.announced(), ParamTimes.toApi(view.announcedAt()),
                cancel == null ? null : cancel.status(),
                cancel == null ? null : name(cancel.applicant()),
                cancel == null ? null : ParamTimes.toApi(cancel.appliedAt()),
                cancel == null ? null : cancel.reason(),
                cancel == null ? null : name(cancel.reviewer()),
                cancel == null ? null : ParamTimes.toApi(cancel.reviewedAt()),
                cancel == null ? null : cancel.comment(),
                view.canReviewCancel(),
                ParamChangeImpactDto.of(change.impact()));
    }

    private static String name(Actor actor) {
        return actor == null ? null : actor.name();
    }
}
