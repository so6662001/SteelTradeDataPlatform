package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.AUDITOR_2;
import static com.sdp.params.ParamTestKit.FINANCE;
import static com.sdp.params.ParamTestKit.MASTER;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.QUALITY;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.ParamTestKit.SUPER_2;
import static com.sdp.params.ParamTestKit.UPSTREAM_ADMIN;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.SingleObjectChangeType;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.LongFunction;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** 复核通过、驳回、撤回、生效前撤销的每一条规则，和每个不允许的转换。 */
class ParamReviewTest {

    /** 拿“把 k 调大”当例子的用例很多：最小回补批量先放到 10，给 k 留出余地（见 withBackfillBatchHeadroom 的说明）。 */
    private final ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();

    /** 安全审计员提交一条收紧 k 的变更（5 → 6），指定两天后生效。 */
    private long submitted() {
        return kit.as(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusDays(2), 0)))
                .change().changeId();
    }

    private ParamChange change(long changeId) {
        return kit.changes.find(changeId).orElseThrow();
    }

    // ---------------------------------------------------------------- 复核通过

    @Test
    void 另一个人复核通过_进入待生效_记下复核人和意见() {
        long id = submitted();
        kit.clock.set(kit.now().plusHours(1));
        ChangeView view = kit.as(SUPER, () -> kit.service.approve(id, " 同意，依据充分 "));

        ParamChange change = view.change();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(change.reviewer().id()).isEqualTo(SUPER.userId());
        assertThat(change.reviewer().account()).isEqualTo("op_super");
        assertThat(change.reviewedAt()).isEqualTo(kit.now());
        assertThat(change.reviewComment()).isEqualTo("同意，依据充分");
        assertThat(change.effectiveAt()).isEqualTo(ParamTestKit.START.plusDays(2));
        assertThat(change.versionNo()).isNull();
        assertThat(view.submittedByMe()).isFalse();
        assertThat(view.canCancel()).isTrue();
        // 还没到生效时间：生效的值不变
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();
        // 这一条关闭了提前公告，没有“公告已排定”的事件（开着公告的见 ParamNoticeTest）
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.SUBMITTED, ParamChangeEventType.APPROVED);
        assertThat(kit.events.get(1).actorId()).isEqualTo(SUPER.userId());
        assertThat(kit.events.get(1).effectiveAt()).isEqualTo(ParamTestKit.START.plusDays(2));
    }

    @Test
    void 同一个角色的另一个人可以复核() {
        long id = submitted();
        assertThat(kit.as(AUDITOR_2, () -> kit.service.approve(id, null)).change().status())
                .isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
    }

    @Test
    void 复核通过后即生效的_复核通过的那一刻就生效() {
        long id = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "6"))).change().changeId();
        kit.clock.set(kit.now().plusHours(3));
        ChangeView view = kit.as(SUPER, () -> kit.service.approve(id, null));

        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(view.change().effectiveAt()).isEqualTo(kit.now());
        assertThat(view.change().activatedAt()).isEqualTo(kit.now());
        assertThat(view.change().versionNo()).isEqualTo(1);
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k"))
                .contains(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.k", 1, "6", kit.now(), id));
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.SUBMITTED, ParamChangeEventType.APPROVED,
                ParamChangeEventType.ACTIVATED);
    }

    // ---------------------------------------------------------------- 提交人不能复核自己提交的变更

    @Test
    void 提交人不能复核自己提交的变更_通过和驳回都不行_尝试也留痕() {
        long id = kit.as(SUPER, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusDays(2), 0)))
                .change().changeId();
        kit.audit.clear();

        kit.rejected(SUPER, () -> kit.service.approve(id, "自己通过"), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        kit.rejected(SUPER, () -> kit.service.reject(id, "自己驳回"), ParamErrorCode.SELF_REVIEW_FORBIDDEN);

        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(change(id).reviewer()).isNull();
        List<InMemoryAuditLogger.Row> rows = kit.audit.rows();
        assertThat(rows).hasSize(2);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
            assertThat(row.errorCode()).isEqualTo(1530);
            assertThat(row.actor().userId()).isEqualTo(SUPER.userId());
        });
        assertThat(rows.get(0).event().summary()).contains("提交人复核自己提交的变更");
    }

    @Test
    void 同一个账号换了角色还是同一个人_不能复核自己提交的变更() {
        long id = submitted();
        // 还是安全审计员那个用户标识，角色换成了超级管理员；再试试两个角色都有
        CurrentUser sameUserAsSuper = ParamTestKit.user(AUDITOR.userId(), "op_auditor", Role.OP_SUPER);
        CurrentUser sameUserBothRoles = ParamTestKit.user(AUDITOR.userId(), "op_auditor", Role.OP_SUPER,
                Role.OP_AUDITOR);
        // 账号名改了、用户标识没变，也还是同一个人
        CurrentUser sameUserRenamed = ParamTestKit.user(AUDITOR.userId(), "another_name", Role.OP_SUPER);

        for (CurrentUser user : List.of(sameUserAsSuper, sameUserBothRoles, sameUserRenamed)) {
            kit.rejected(user, () -> kit.service.approve(id, null), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
            kit.rejected(user, () -> kit.service.reject(id, "x"), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        }
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 服务层的判断之外_存取的更新条件里也挡着提交人() {
        long id = submitted();
        Actor submitter = Actor.of(AUDITOR);
        assertThat(kit.changes.approve(id, submitter, kit.now(), null, kit.now().plusDays(2))).isFalse();
        assertThat(kit.changes.reject(id, submitter, kit.now(), "x")).isFalse();
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 提交人复核自己的变更时留痕写不进去_照样拒绝() {
        long id = kit.as(SUPER, () -> kit.service.submit(kit.platformNow("disclosure.k", "6"))).change().changeId();
        kit.audit.failWrites(true);
        // 留痕失败时报的是留痕的错，但无论如何没有放行
        kit.rejected(SUPER, () -> kit.service.approve(id, null), AuditErrorCode.AUDIT_WRITE_FAILED);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    // ---------------------------------------------------------------- 谁能复核

    @Test
    void 没有复核权限的人不能复核_披露参数运营只读() {
        long id = submitted();
        for (CurrentUser user : List.of(OPERATOR, MASTER, QUALITY, FINANCE, UPSTREAM_ADMIN)) {
            kit.rejected(user, () -> kit.service.approve(id, null), CommonErrorCode.FORBIDDEN);
            kit.rejected(user, () -> kit.service.reject(id, "x"), CommonErrorCode.FORBIDDEN);
        }
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 带限定的格子_复核要复核这个动作_只有申请动作的人不能复核() {
        long id = kit.as(OPERATOR, () -> kit.service.submit(kit.gateRule("{\"open\":true}"))).change().changeId();
        // 另一个运营：只有“申请”
        CurrentUser operator2 = ParamTestKit.user(9510041L, "op_operator_2", Role.OP_OPERATOR);
        kit.rejected(operator2, () -> kit.service.approve(id, null), CommonErrorCode.FORBIDDEN);
        // 数据质量专员：只有“隔离处置”
        kit.rejected(QUALITY, () -> kit.service.approve(id, null), CommonErrorCode.FORBIDDEN);
        kit.rejected(QUALITY, () -> kit.service.reject(id, "x"), CommonErrorCode.FORBIDDEN);
        // 提交人自己：没有“复核”这个动作，先被权限挡住
        kit.rejected(OPERATOR, () -> kit.service.approve(id, null), CommonErrorCode.FORBIDDEN);

        // 安全审计员是“●（复核）”
        ChangeView view = kit.as(AUDITOR, () -> kit.service.approve(id, null));
        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        // 规则型变更的内容进规则那张表，不进平台参数那张表
        assertThat(kit.effective.rules().find(ParamTestKit.GateRule.CODE, SingleObjectChangeType.OBJECT_KEY)
                .orElseThrow().value()).isEqualTo("{\"open\":true}");
        assertThat(kit.effective.platform().find(ParamTestKit.GateRule.CODE, SingleObjectChangeType.OBJECT_KEY))
                .isEmpty();
        // 这个类型不公告
        assertThat(kit.eventTypes()).doesNotContain(ParamChangeEventType.ANNOUNCED);
    }

    // ---------------------------------------------------------------- 复核时的时间和约束

    @Test
    void 复核时生效时间已经过了_不能通过_可以驳回() {
        long id = submitted();
        kit.clock.set(kit.now().plusDays(2));
        kit.rejected(SUPER, () -> kit.service.approve(id, null), ParamErrorCode.EFFECTIVE_TIME_TOO_CLOSE);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(kit.as(SUPER, () -> kit.service.reject(id, "生效时间已过，请重新提交")).change().status())
                .isEqualTo(ParamChangeStatus.REJECTED);
    }

    @Test
    void 公告期从复核通过那一刻算_复核得晚了剩下的时间不够公告天数_不能通过() {
        LocalDateTime effectiveAt = kit.now().plusDays(8);
        long id = kit.as(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "4", effectiveAt, 7)))
                .change().changeId();
        // 过了一天零一秒：离生效时间不足 7 天
        kit.clock.set(ParamTestKit.START.plusDays(1).plusSeconds(1));
        kit.rejected(SUPER, () -> kit.service.approve(id, null), ParamErrorCode.EFFECTIVE_TIME_TOO_CLOSE);

        // 正好还剩 7 天：可以
        kit.clock.set(ParamTestKit.START.plusDays(1));
        assertThat(kit.as(SUPER, () -> kit.service.approve(id, null)).change().status())
                .isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
    }

    @Test
    void 复核时再查一遍参数之间的约束() {
        long id = submitted();
        // 提交以后 N_min 的生效值变成了 5（比这条变更的 k = 6 小）
        kit.effective.platform().put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.nMin", 1, "5",
                kit.now(), 1L), kit.now());
        kit.rejected(SUPER, () -> kit.service.approve(id, null), ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 没有这条变更() {
        kit.rejected(SUPER, () -> kit.service.approve(404L, null), CommonErrorCode.RESOURCE_NOT_FOUND);
        kit.rejected(SUPER, () -> kit.service.reject(404L, "x"), CommonErrorCode.RESOURCE_NOT_FOUND);
        kit.rejected(SUPER, () -> kit.service.withdraw(404L), CommonErrorCode.RESOURCE_NOT_FOUND);
        kit.rejected(SUPER, () -> kit.service.cancel(404L, "x"), CommonErrorCode.RESOURCE_NOT_FOUND);
        kit.rejected(SUPER, () -> kit.service.get(404L), CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    // ---------------------------------------------------------------- 驳回

    @Test
    void 驳回_意见必填_进入已驳回_不再占着在途的位置() {
        long id = submitted();
        kit.rejected(SUPER, () -> kit.service.reject(id, " "), CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(SUPER, () -> kit.service.reject(id, null), CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(SUPER, () -> kit.service.reject(id, "长".repeat(501)), CommonErrorCode.INVALID_FIELD_FORMAT);

        ChangeView view = kit.as(SUPER, () -> kit.service.reject(id, "依据不足"));
        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.REJECTED);
        assertThat(view.change().reviewer().id()).isEqualTo(SUPER.userId());
        assertThat(view.change().reviewComment()).isEqualTo("依据不足");
        assertThat(view.canApprove()).isFalse();
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.SUBMITTED, ParamChangeEventType.REJECTED);
        // 驳回的变更到时间也不会生效
        kit.clock.set(kit.now().plusDays(30));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();
    }

    // ---------------------------------------------------------------- 撤回

    @Test
    void 提交人撤回待复核的变更_别人不能替他撤回() {
        long id = submitted();
        kit.rejected(SUPER, () -> kit.service.withdraw(id), CommonErrorCode.FORBIDDEN);
        kit.rejected(AUDITOR_2, () -> kit.service.withdraw(id), CommonErrorCode.FORBIDDEN);
        kit.rejected(FINANCE, () -> kit.service.withdraw(id), CommonErrorCode.FORBIDDEN);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);

        ChangeView view = kit.as(AUDITOR, () -> kit.service.withdraw(id));
        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(view.change().withdrawnBy().id()).isEqualTo(AUDITOR.userId());
        assertThat(view.change().withdrawnAt()).isEqualTo(kit.now());
        assertThat(view.change().withdrawReason()).isNull();
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.SUBMITTED, ParamChangeEventType.WITHDRAWN);
        // 撤回以后别人不能再复核
        kit.rejected(SUPER, () -> kit.service.approve(id, null), CommonErrorCode.STATE_CONFLICT);
    }

    @Test
    void 复核通过以后提交人不能再撤回_只能走生效前撤销() {
        long id = submitted();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.rejected(AUDITOR, () -> kit.service.withdraw(id), CommonErrorCode.STATE_CONFLICT);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
    }

    // ---------------------------------------------------------------- 生效前撤销

    @Test
    void 生效前撤销_能提交这项变更的人申请_要填原因_另一人复核通过以后到时间不生效() {
        long id = submitted();
        kit.as(SUPER, () -> kit.service.approve(id, null));

        // 运营对披露参数只读，财务看不到
        kit.rejected(OPERATOR, () -> kit.service.cancel(id, "x"), CommonErrorCode.FORBIDDEN);
        kit.rejected(FINANCE, () -> kit.service.cancel(id, "x"), CommonErrorCode.FORBIDDEN);
        kit.rejected(AUDITOR, () -> kit.service.cancel(id, " "), CommonErrorCode.REQUIRED_FIELD_MISSING);

        // 申请以后是“撤销待复核”，还没有撤销（细的规则见 ParamCancelReviewTest）
        ChangeView requested = kit.as(AUDITOR, () -> kit.service.cancel(id, "发现测算有误"));
        assertThat(requested.change().status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        assertThat(requested.change().withdrawnAt()).isNull();
        assertThat(kit.eventTypes()).endsWith(ParamChangeEventType.CANCEL_REQUESTED);

        ChangeView view = kit.as(SUPER, () -> kit.service.approveCancel(id, "同意撤销"));
        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(view.change().withdrawnBy().id()).isEqualTo(AUDITOR.userId());
        assertThat(view.change().withdrawReason()).isEqualTo("发现测算有误");
        assertThat(kit.eventTypes()).endsWith(ParamChangeEventType.CANCELLED);

        kit.clock.set(kit.now().plusDays(30));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();
    }

    @Test
    void 生效前撤销_不是提交人但能提交这项变更的人也可以申请() {
        long id = submitted();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        assertThat(kit.as(SUPER_2, () -> kit.service.cancel(id, "业务方要求暂缓")).change().status())
                .isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        assertThat(change(id).cancelRequest().applicant().id()).isEqualTo(SUPER_2.userId());
    }

    @Test
    void 已经生效的撤销不了_只能再提交一条变更改回去() {
        long id = submitted();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.clock.set(kit.now().plusDays(2));
        kit.activator.activateDue();

        kit.rejected(AUDITOR, () -> kit.service.cancel(id, "想撤销"), CommonErrorCode.STATE_CONFLICT);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k").orElseThrow().value())
                .isEqualTo("6");
    }

    // ---------------------------------------------------------------- 每个不允许的转换

    @Test
    void 每个状态上_SM26没有的转换一律按当前状态不允许拒绝_状态不变() {
        record Attempt(String name, CurrentUser user, LongFunction<Supplier<?>> action,
                ParamChangeStatus allowedFrom) {
        }
        List<Attempt> attempts = List.of(
                new Attempt("复核通过", SUPER, id -> () -> kit.service.approve(id, null), ParamChangeStatus.IN_REVIEW),
                new Attempt("复核驳回", SUPER, id -> () -> kit.service.reject(id, "x"), ParamChangeStatus.IN_REVIEW),
                new Attempt("提交人撤回", AUDITOR, id -> () -> kit.service.withdraw(id), ParamChangeStatus.IN_REVIEW),
                new Attempt("申请生效前撤销", AUDITOR, id -> () -> kit.service.cancel(id, "x"),
                        ParamChangeStatus.PENDING_EFFECTIVE),
                new Attempt("复核通过撤销", SUPER, id -> () -> kit.service.approveCancel(id, null),
                        ParamChangeStatus.CANCEL_REVIEW),
                new Attempt("驳回撤销", SUPER, id -> () -> kit.service.rejectCancel(id, "x"),
                        ParamChangeStatus.CANCEL_REVIEW));
        int refused = 0;
        for (ParamChangeStatus status : ParamChangeStatus.values()) {
            for (Attempt attempt : attempts) {
                if (attempt.allowedFrom() == status) {
                    continue;
                }
                long id = inStatus(status);
                ParamChange before = change(id);
                int auditRows = kit.audit.rows().size();
                kit.rejected(attempt.user(), attempt.action().apply(id), CommonErrorCode.STATE_CONFLICT);
                ParamChange after = change(id);
                assertThat(after.status()).as(status + " 上做“" + attempt.name() + "”").isEqualTo(status);
                assertThat(after.reviewedAt()).isEqualTo(before.reviewedAt());
                assertThat(after.withdrawnAt()).isEqualTo(before.withdrawnAt());
                assertThat(after.versionNo()).isEqualTo(before.versionNo());
                // 被状态挡住的尝试没有动手，也就没有“开始”的留痕
                assertThat(kit.audit.rows()).hasSize(auditRows);
                refused++;
            }
        }
        // 7 个状态 × 6 个动作，减去 SM-26 允许的 6 条（到时间生效的两条由生效任务做，不在这里）
        assertThat(refused).isEqualTo(7 * 6 - 6);
    }

    @Test
    void 没到生效时间的待生效变更_生效任务不动它_到了以后只生效一次() {
        long id = submitted();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.clock.set(ParamTestKit.START.plusDays(2).minusNanos(1_000_000));
        assertThat(kit.activator.activate(id)).isFalse();
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);

        kit.clock.set(ParamTestKit.START.plusDays(2));
        assertThat(kit.activator.activate(id)).isTrue();
        assertThat(kit.activator.activate(id)).isFalse();
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(change(id).versionNo()).isEqualTo(1);
    }

    @Test
    void 待复核_已驳回_已撤回的变更_生效任务都不动() {
        for (ParamChangeStatus status : List.of(ParamChangeStatus.IN_REVIEW, ParamChangeStatus.REJECTED,
                ParamChangeStatus.WITHDRAWN, ParamChangeStatus.EFFECTIVE, ParamChangeStatus.SUPERSEDED)) {
            long id = inStatus(status);
            ParamChange before = change(id);
            kit.clock.set(kit.now().plusDays(60));
            assertThat(kit.activator.activate(id)).as(status.name()).isFalse();
            assertThat(change(id).status()).isEqualTo(status);
            assertThat(change(id).versionNo()).isEqualTo(before.versionNo());
        }
    }

    /**
     * 把一条变更一路做到指定的状态。用“最小变更批量”这个参数（没有和别的参数的约束），
     * 每次在现行值上加一（调高是收紧，不用提前公告）。
     */
    private long inStatus(ParamChangeStatus status) {
        String code = "disclosure.minChangeBatch";
        // 上一轮留下的在途变更先清掉
        kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, code).ifPresent(left -> {
            if (left.status() == ParamChangeStatus.IN_REVIEW) {
                kit.as(SUPER, () -> kit.service.reject(left.changeId(), "清理"));
            } else if (left.status() == ParamChangeStatus.CANCEL_REVIEW) {
                kit.as(SUPER, () -> kit.service.approveCancel(left.changeId(), "清理"));
            } else {
                kit.cancelFully(SUPER, SUPER_2, left.changeId(), "清理");
            }
        });
        long id = submitNext(code);
        switch (status) {
            case IN_REVIEW -> {
            }
            case PENDING_EFFECTIVE -> kit.as(SUPER, () -> kit.service.approve(id, null));
            case CANCEL_REVIEW -> {
                kit.as(SUPER, () -> kit.service.approve(id, null));
                kit.as(AUDITOR, () -> kit.service.cancel(id, "再议"));
            }
            case REJECTED -> kit.as(SUPER, () -> kit.service.reject(id, "不同意"));
            case WITHDRAWN -> kit.as(AUDITOR, () -> kit.service.withdraw(id));
            case EFFECTIVE, SUPERSEDED -> {
                kit.as(SUPER, () -> kit.service.approve(id, null));
                kit.clock.set(kit.now().plusDays(2));
                assertThat(kit.activator.activate(id)).isTrue();
                if (status == ParamChangeStatus.SUPERSEDED) {
                    long next = submitNext(code);
                    kit.as(SUPER, () -> kit.service.approve(next, null));
                    kit.clock.set(kit.now().plusDays(2));
                    assertThat(kit.activator.activate(next)).isTrue();
                }
            }
            default -> throw new AssertionError(status);
        }
        assertThat(change(id).status()).isEqualTo(status);
        return id;
    }

    private long submitNext(String code) {
        int current = Integer.parseInt(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, code)
                .map(EffectiveContent::value).orElse("10"));
        return kit.as(AUDITOR, () -> kit.service.submit(kit.platform(code, Integer.toString(current + 1),
                kit.now().plusDays(2), 0))).change().changeId();
    }
}
