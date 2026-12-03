package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.AUDITOR_2;
import static com.sdp.params.ParamTestKit.FINANCE;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.QUALITY;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.ParamTestKit.SUPER_2;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditOutcome;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.params.ParamChangeService.Scope;
import com.sdp.params.ParamViews.ChangeView;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 生效前撤销要另一人复核（需求文档 21.18、21.19，SM-26 的“撤销待复核”，业务方 2026-12-01 确认）：
 * 申请以后还不是已撤销，到了原定的生效时间照常生效；申请撤销的人以外的另一人复核通过才撤销，驳回的回到待生效。
 * 通知怎么发在 ParamNoticeTest，一起改的变更单在 ParamGroupChangeTest，同时发生的在 ParamConcurrencyIT。
 */
class ParamCancelReviewTest {

    private static final String K = "disclosure.k";

    /** 最小回补批量先放到 10，给“把 k 调大”留出余地。 */
    private final ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();

    /** 安全审计员提交把 k 从 5 调到 6（两天后生效，关闭了提前公告），超级管理员复核通过：待生效。 */
    private long pending() {
        long id = kit.as(AUDITOR, () -> kit.service.submit(kit.platform(K, "6", kit.now().plusDays(2), 0))).change()
                .changeId();
        kit.as(SUPER, () -> kit.service.approve(id, "同意"));
        kit.audit.clear();
        kit.events.clear();
        return id;
    }

    private ParamChange change(long id) {
        return kit.changes.find(id).orElseThrow();
    }

    private String effectiveK() {
        return kit.effective.platform().find(PlatformParams.CHANGE_TYPE, K).map(content -> content.value())
                .orElse("5");
    }

    // ---------------------------------------------------------------- 申请

    @Test
    void 申请撤销_进入撤销待复核_记下申请人时间原因_还不是已撤销() {
        long id = pending();
        kit.clock.set(kit.now().plusHours(3));

        ChangeView view = kit.as(AUDITOR, () -> kit.service.cancel(id, "  发现测算有误  "));

        ParamChange change = view.change();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.APPLIED);
        assertThat(change.cancelRequest().applicant().id()).isEqualTo(AUDITOR.userId());
        assertThat(change.cancelRequest().applicant().account()).isEqualTo("op_auditor");
        assertThat(change.cancelRequest().appliedAt()).isEqualTo(kit.now());
        assertThat(change.cancelRequest().reason()).isEqualTo("发现测算有误");
        assertThat(change.cancelRequest().reviewer()).isNull();
        // 还没有撤销：撤销人、撤销时间都是空的，生效时间不变，原来的复核记录还在
        assertThat(change.withdrawnAt()).isNull();
        assertThat(change.withdrawnBy()).isNull();
        assertThat(change.effectiveAt()).isEqualTo(ParamTestKit.START.plusDays(2));
        assertThat(change.reviewer().id()).isEqualTo(SUPER.userId());
        assertThat(effectiveK()).isEqualTo("5");

        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.CANCEL_REQUESTED);
        assertThat(kit.events.get(0).actorId()).isEqualTo(AUDITOR.userId());
        List<InMemoryAuditLogger.Row> rows = kit.audit.rows();
        assertThat(rows).extracting(row -> row.event().summary() + "/" + row.outcome()).containsExactly(
                "申请生效前撤销：平台参数“单元格最小贡献企业数”/STARTED",
                "申请生效前撤销：平台参数“单元格最小贡献企业数”/SUCCESS");
        assertThat(rows.get(1).event().reason()).isEqualTo("发现测算有误");
    }

    @Test
    void 能提交这项变更的人都可以申请_不限原提交人_只读和看不到的不行_原因必填() {
        long id = pending();
        // 运营对披露参数只读，财务看不到
        kit.rejected(OPERATOR, () -> kit.service.cancel(id, "x"), CommonErrorCode.FORBIDDEN);
        kit.rejected(FINANCE, () -> kit.service.cancel(id, "x"), CommonErrorCode.FORBIDDEN);
        kit.rejected(AUDITOR, () -> kit.service.cancel(id, " "), CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.cancel(id, null), CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.cancel(id, "因".repeat(ParamChangeService.MAX_TEXT + 1)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(kit.audit.rows()).isEmpty();

        // 既不是提交人也不是复核人的另一个超级管理员
        assertThat(kit.as(SUPER_2, () -> kit.service.cancel(id, "业务方要求暂缓")).change().cancelRequest()
                .applicant().id()).isEqualTo(SUPER_2.userId());
    }

    @Test
    void 页面上看得出谁能做什么_申请人自己不能复核_别的有复核权限的人可以() {
        long id = pending();
        ChangeView before = kit.as(AUDITOR, () -> kit.service.get(id));
        assertThat(before.canCancel()).isTrue();
        assertThat(before.canReviewCancel()).isFalse();
        // 只读的人看得到，申请不了
        assertThat(kit.as(OPERATOR, () -> kit.service.get(id)).canCancel()).isFalse();

        ChangeView applicant = kit.as(AUDITOR, () -> kit.service.cancel(id, "发现测算有误"));
        assertThat(applicant.canCancel()).isFalse();
        assertThat(applicant.canReviewCancel()).isFalse();
        assertThat(applicant.canApprove()).isFalse();
        assertThat(applicant.canWithdraw()).isFalse();
        // 同一个角色的另一个人、原来的复核人都可以复核这个撤销申请
        assertThat(kit.as(AUDITOR_2, () -> kit.service.get(id)).canReviewCancel()).isTrue();
        assertThat(kit.as(SUPER, () -> kit.service.get(id)).canReviewCancel()).isTrue();
        assertThat(kit.as(SUPER, () -> kit.service.get(id)).canCancel()).isFalse();
        assertThat(kit.as(OPERATOR, () -> kit.service.get(id)).canReviewCancel()).isFalse();
    }

    // ---------------------------------------------------------------- 复核通过撤销

    @Test
    void 另一人复核通过_变更已撤回_撤销人记申请人_到时间不生效_这个对象放开() {
        long id = pending();
        kit.as(AUDITOR, () -> kit.service.cancel(id, "发现测算有误"));
        kit.audit.clear();
        kit.events.clear();
        kit.clock.set(kit.now().plusHours(5));

        ChangeView view = kit.as(SUPER_2, () -> kit.service.approveCancel(id, " 同意撤销 "));

        ParamChange change = view.change();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(change.withdrawnBy().id()).isEqualTo(AUDITOR.userId());
        assertThat(change.withdrawReason()).isEqualTo("发现测算有误");
        assertThat(change.withdrawnAt()).isEqualTo(kit.now());
        assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.APPROVED);
        assertThat(change.cancelRequest().reviewer().id()).isEqualTo(SUPER_2.userId());
        assertThat(change.cancelRequest().reviewedAt()).isEqualTo(kit.now());
        assertThat(change.cancelRequest().comment()).isEqualTo("同意撤销");
        assertThat(view.canReviewCancel()).isFalse();
        assertThat(view.canCancel()).isFalse();

        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.CANCELLED);
        assertThat(kit.audit.rows()).extracting(row -> row.event().summary() + "/" + row.outcome()).containsExactly(
                "复核通过撤销：平台参数“单元格最小贡献企业数”/STARTED",
                "复核通过撤销：平台参数“单元格最小贡献企业数”/SUCCESS");

        kit.clock.set(kit.now().plusDays(30));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(effectiveK()).isEqualTo("5");
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, K)).isEmpty();
        // 撤销以后不能再复核一次
        kit.rejected(SUPER, () -> kit.service.approveCancel(id, null), CommonErrorCode.STATE_CONFLICT);
        kit.rejected(SUPER, () -> kit.service.rejectCancel(id, "x"), CommonErrorCode.STATE_CONFLICT);
    }

    @Test
    void 意见可以不填() {
        long id = pending();
        kit.as(AUDITOR, () -> kit.service.cancel(id, "发现测算有误"));
        ChangeView view = kit.as(SUPER, () -> kit.service.approveCancel(id, " "));
        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(view.change().cancelRequest().comment()).isNull();
    }

    @Test
    void 只排除申请撤销的人_原变更的提交人和复核人都可以复核别人提出的撤销() {
        // 提交人复核别人提的撤销
        long first = pending();
        kit.as(SUPER_2, () -> kit.service.cancel(first, "业务方要求暂缓"));
        assertThat(kit.as(AUDITOR, () -> kit.service.approveCancel(first, null)).change().status())
                .isEqualTo(ParamChangeStatus.WITHDRAWN);

        // 原来的复核人复核别人提的撤销
        long second = pending();
        kit.as(AUDITOR_2, () -> kit.service.cancel(second, "业务方要求暂缓"));
        assertThat(kit.as(SUPER, () -> kit.service.approveCancel(second, null)).change().status())
                .isEqualTo(ParamChangeStatus.WITHDRAWN);
    }

    @Test
    void 申请撤销的人不能复核自己的申请_通过和驳回都不行_这次尝试留痕_换一个人才行() {
        long id = pending();
        kit.as(SUPER, () -> kit.service.cancel(id, "复核人自己申请撤销"));
        kit.audit.clear();

        BizException approve = kit.rejected(SUPER, () -> kit.service.approveCancel(id, "自己通过"),
                ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        BizException reject = kit.rejected(SUPER, () -> kit.service.rejectCancel(id, "自己驳回"),
                ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        assertThat(approve.getMessage()).isEqualTo("申请撤销的人不能复核自己提出的撤销申请，要由另一人复核");
        assertThat(reject.getMessage()).isEqualTo(approve.getMessage());

        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        assertThat(change(id).cancelRequest().status()).isEqualTo(ParamCancelStatus.APPLIED);
        List<InMemoryAuditLogger.Row> rows = kit.audit.rows();
        assertThat(rows).hasSize(2);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
            assertThat(row.errorCode()).isEqualTo(1530);
            assertThat(row.actor().userId()).isEqualTo(SUPER.userId());
        });
        assertThat(rows.get(0).event().summary())
                .isEqualTo("复核通过撤销（申请撤销的人复核自己的撤销申请，已拒绝）：平台参数“单元格最小贡献企业数”");
        assertThat(rows.get(1).event().summary()).startsWith("驳回撤销（申请撤销的人复核自己的撤销申请，已拒绝）");

        assertThat(kit.as(AUDITOR, () -> kit.service.approveCancel(id, null)).change().status())
                .isEqualTo(ParamChangeStatus.WITHDRAWN);
    }

    @Test
    void 没有复核权限的人不能复核撤销_存取的更新条件里也挡着申请人() {
        long id = pending();
        kit.as(AUDITOR, () -> kit.service.cancel(id, "发现测算有误"));

        kit.rejected(OPERATOR, () -> kit.service.approveCancel(id, null), CommonErrorCode.FORBIDDEN);
        kit.rejected(OPERATOR, () -> kit.service.rejectCancel(id, "x"), CommonErrorCode.FORBIDDEN);
        kit.rejected(FINANCE, () -> kit.service.approveCancel(id, null), CommonErrorCode.FORBIDDEN);
        kit.rejected(QUALITY, () -> kit.service.rejectCancel(id, "x"), CommonErrorCode.FORBIDDEN);

        assertThat(kit.changes.approveCancel(id, Actor.of(AUDITOR), kit.now(), null)).isFalse();
        assertThat(kit.changes.rejectCancel(id, Actor.of(AUDITOR), kit.now(), "x")).isFalse();
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
    }

    // ---------------------------------------------------------------- 驳回撤销

    @Test
    void 驳回撤销_意见必填_回到待生效_生效时间不变_到时间照常生效() {
        long id = pending();
        kit.as(AUDITOR, () -> kit.service.cancel(id, "发现测算有误"));
        kit.audit.clear();
        kit.events.clear();

        kit.rejected(SUPER, () -> kit.service.rejectCancel(id, " "), CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(SUPER, () -> kit.service.rejectCancel(id, null), CommonErrorCode.REQUIRED_FIELD_MISSING);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);

        kit.clock.set(kit.now().plusHours(4));
        ChangeView view = kit.as(SUPER, () -> kit.service.rejectCancel(id, "测算没有问题，照常生效"));
        ParamChange change = view.change();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(change.effectiveAt()).isEqualTo(ParamTestKit.START.plusDays(2));
        assertThat(change.withdrawnAt()).isNull();
        assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.REJECTED);
        assertThat(change.cancelRequest().applicant().id()).isEqualTo(AUDITOR.userId());
        assertThat(change.cancelRequest().reason()).isEqualTo("发现测算有误");
        assertThat(change.cancelRequest().reviewer().id()).isEqualTo(SUPER.userId());
        assertThat(change.cancelRequest().reviewedAt()).isEqualTo(kit.now());
        assertThat(change.cancelRequest().comment()).isEqualTo("测算没有问题，照常生效");
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.CANCEL_REJECTED);
        assertThat(kit.audit.rows()).extracting(row -> row.event().summary() + "/" + row.outcome()).containsExactly(
                "驳回撤销：平台参数“单元格最小贡献企业数”/STARTED",
                "驳回撤销：平台参数“单元格最小贡献企业数”/SUCCESS");
        // 回到待生效：又可以申请撤销
        assertThat(kit.as(AUDITOR, () -> kit.service.get(id)).canCancel()).isTrue();

        kit.clock.set(ParamTestKit.START.plusDays(2));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(effectiveK()).isEqualTo("6");
        // 生效以后撤销申请的记录还在，是“已驳回”
        assertThat(change(id).cancelRequest().status()).isEqualTo(ParamCancelStatus.REJECTED);
    }

    @Test
    void 驳回以后可以再申请_换了申请人_能复核的人跟着换() {
        long id = pending();
        kit.as(AUDITOR, () -> kit.service.cancel(id, "第一次申请"));
        kit.as(SUPER, () -> kit.service.rejectCancel(id, "依据不足"));

        kit.clock.set(kit.now().plusHours(1));
        ChangeView again = kit.as(SUPER, () -> kit.service.cancel(id, "第二次申请"));
        assertThat(again.change().status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        assertThat(again.change().cancelRequest().applicant().id()).isEqualTo(SUPER.userId());
        assertThat(again.change().cancelRequest().reason()).isEqualTo("第二次申请");
        assertThat(again.change().cancelRequest().reviewer()).isNull();
        assertThat(again.change().cancelRequest().comment()).isNull();
        // 这回申请人是超级管理员：他复核不了，上一次的申请人可以
        kit.rejected(SUPER, () -> kit.service.approveCancel(id, null), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        ChangeView cancelled = kit.as(AUDITOR, () -> kit.service.approveCancel(id, null));
        assertThat(cancelled.change().status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(cancelled.change().withdrawnBy().id()).isEqualTo(SUPER.userId());
        assertThat(cancelled.change().withdrawReason()).isEqualTo("第二次申请");
    }

    // ---------------------------------------------------------------- 撤销待复核时到了生效时间

    @Test
    void 撤销待复核时到了生效时间_照常生效_撤销申请关闭_留痕写明_之后复核不了() {
        long id = pending();
        kit.as(AUDITOR, () -> kit.service.cancel(id, "发现测算有误"));
        kit.audit.clear();
        kit.events.clear();

        // 没到时间不动
        kit.clock.set(ParamTestKit.START.plusDays(2).minusSeconds(1));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);

        kit.clock.set(ParamTestKit.START.plusDays(2));
        assertThat(kit.activator.activateDue()).isEqualTo(1);

        ParamChange change = change(id);
        assertThat(change.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(change.versionNo()).isEqualTo(1);
        assertThat(change.activatedAt()).isEqualTo(kit.now());
        assertThat(change.withdrawnAt()).isNull();
        assertThat(effectiveK()).isEqualTo("6");
        assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.CLOSED);
        assertThat(change.cancelRequest().applicant().id()).isEqualTo(AUDITOR.userId());
        assertThat(change.cancelRequest().reviewer()).isNull();
        assertThat(change.cancelRequest().reviewedAt()).isEqualTo(kit.now());
        assertThat(change.cancelRequest().comment()).isEqualTo("变更已按原定时间生效，撤销申请关闭");
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.ACTIVATED);
        // 留痕：生效一条，撤销申请关闭一条，都是系统做的
        assertThat(kit.audit.rows()).filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS)
                .extracting(row -> row.event().summary()).containsExactlyInAnyOrder(
                        "变更到时间生效：平台参数“单元格最小贡献企业数”",
                        "撤销申请关闭（变更已按原定时间生效）：平台参数“单元格最小贡献企业数”");

        kit.rejected(SUPER, () -> kit.service.approveCancel(id, null), CommonErrorCode.STATE_CONFLICT);
        kit.rejected(SUPER, () -> kit.service.rejectCancel(id, "x"), CommonErrorCode.STATE_CONFLICT);
        assertThat(kit.as(SUPER, () -> kit.service.get(id)).canReviewCancel()).isFalse();
        assertThat(kit.activator.activateDue()).isZero();
    }

    @Test
    void 撤销待复核期间这个对象仍然占着_提示写明在等撤销复核_撤销通过以后才能再提交() {
        long id = pending();
        assertThat(kit.rejected(AUDITOR_2, () -> kit.service.submit(kit.platformNow(K, "7")),
                ParamErrorCode.CHANGE_IN_FLIGHT).getMessage())
                .isEqualTo("这个对象已有一条复核通过、还没有生效的变更，要先撤销待生效的变更再重新提交");

        kit.as(AUDITOR, () -> kit.service.cancel(id, "发现测算有误"));
        assertThat(kit.rejected(AUDITOR_2, () -> kit.service.submit(kit.platformNow(K, "7")),
                ParamErrorCode.CHANGE_IN_FLIGHT).getMessage())
                .isEqualTo("这个对象已有一条复核通过、还没有生效的变更，它的撤销申请正在等另一人复核，撤销复核通过以后才能重新提交");

        kit.as(SUPER, () -> kit.service.approveCancel(id, null));
        assertThat(kit.as(AUDITOR_2, () -> kit.service.submit(kit.platformNow(K, "7"))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 待复核的变更占着时的提示() {
        kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "6")));
        assertThat(kit.rejected(AUDITOR_2, () -> kit.service.submit(kit.platformNow(K, "7")),
                ParamErrorCode.CHANGE_IN_FLIGHT).getMessage())
                .isEqualTo("这个对象已有一条待复核的变更，要等它复核通过并生效、被驳回或者撤回以后才能提交新的");
    }

    // ---------------------------------------------------------------- 不须复核的变更

    @Test
    void 不须复核的变更_一个人就能撤销_申请即撤销_没有撤销待复核这一步() {
        long id = kit.as(QUALITY, () -> kit.service.submit(kit.platform("ingest.batchMaxRows", "2000",
                kit.now().plusDays(1), null))).change().changeId();
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(change(id).reviewRequired()).isFalse();
        kit.audit.clear();
        kit.events.clear();

        ChangeView view = kit.as(QUALITY, () -> kit.service.cancel(id, "行数还要再评估"));

        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(view.change().withdrawnBy().id()).isEqualTo(QUALITY.userId());
        assertThat(view.change().withdrawReason()).isEqualTo("行数还要再评估");
        assertThat(view.change().cancelRequest()).isNull();
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.CANCELLED);
        assertThat(kit.audit.rows()).extracting(row -> row.event().summary() + "/" + row.outcome()).containsExactly(
                "生效前撤销（不须复核的变更）：平台参数“单次批量上限（行数）”/STARTED",
                "生效前撤销（不须复核的变更）：平台参数“单次批量上限（行数）”/SUCCESS");
        kit.clock.set(kit.now().plusDays(2));
        assertThat(kit.activator.activateDue()).isZero();
    }

    // ---------------------------------------------------------------- 列表

    @Test
    void 列表_待我复核里有别人申请撤销的_没有我自己申请的_按待生效筛带出撤销待复核() {
        long mine = pending();
        kit.as(SUPER, () -> kit.service.cancel(mine, "超级管理员申请撤销"));
        long theirs = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.nMin", "25", kit.now().plusDays(2), 0))).change().changeId();
        kit.as(SUPER, () -> kit.service.approve(theirs, null));
        kit.as(AUDITOR, () -> kit.service.cancel(theirs, "审计员申请撤销"));
        long waiting = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.dominance1", "45", kit.now().plusDays(2), 0))).change().changeId();
        kit.as(SUPER, () -> kit.service.approve(waiting, null));

        // 超级管理员：自己申请撤销的不在，审计员申请的在
        KeysetPage<ChangeView> forSuper = kit.as(SUPER,
                () -> kit.service.list(Scope.TO_REVIEW, null, null, null, null, 50));
        assertThat(forSuper.items()).extracting(view -> view.change().changeId()).containsExactly(theirs);
        assertThat(forSuper.items().get(0).canReviewCancel()).isTrue();
        // 审计员：反过来
        assertThat(kit.as(AUDITOR, () -> kit.service.list(Scope.TO_REVIEW, null, null, null, null, 50)).items())
                .extracting(view -> view.change().changeId()).containsExactly(mine);
        // 另一个审计员：两条都在
        assertThat(kit.as(AUDITOR_2, () -> kit.service.list(Scope.TO_REVIEW, null, null, null, null, 50)).items())
                .extracting(view -> view.change().changeId()).containsExactly(theirs, mine);
        // 待我复核里只看撤销待复核的
        assertThat(kit.as(AUDITOR_2, () -> kit.service.list(Scope.TO_REVIEW, null, null,
                ParamChangeStatus.CANCEL_REVIEW, null, 50)).items()).hasSize(2);
        assertThat(kit.as(AUDITOR_2, () -> kit.service.list(Scope.TO_REVIEW, null, null,
                ParamChangeStatus.IN_REVIEW, null, 50)).items()).isEmpty();

        // 全部里按“待生效”筛：撤销待复核的仍排在里面（它到时间照常生效）
        assertThat(kit.as(AUDITOR_2, () -> kit.service.list(Scope.ALL, null, null,
                ParamChangeStatus.PENDING_EFFECTIVE, null, 50)).items())
                .extracting(view -> view.change().changeId()).containsExactly(waiting, theirs, mine);
        assertThat(kit.as(AUDITOR_2, () -> kit.service.list(Scope.ALL, null, null,
                ParamChangeStatus.CANCEL_REVIEW, null, 50)).items())
                .extracting(view -> view.change().changeId()).containsExactly(theirs, mine);
    }
}
