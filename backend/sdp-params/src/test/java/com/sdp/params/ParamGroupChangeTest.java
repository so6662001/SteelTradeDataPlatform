package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.AUDITOR_2;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.ParamTestKit.SUPER_2;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditOutcome;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.params.ParamViews.ChangeView;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * k、k_价、最小回补批量三项可以在一张变更单里一起改（需求文档 21.15、21.16，PG-O11，业务方 2026-12-01 确认）：
 * 变更单必含 k，再加另外两项里的一项或两项；一个申请编号，整单一起复核、一起撤销、同时生效。
 * 只带 k 和最小回补批量的那一种在 ParamPairChangeTest 里看得很细，这里看 k_价放进来以后多出来的。
 */
class ParamGroupChangeTest {

    private static final String K = PlatformParams.DISCLOSURE_K.code();
    private static final String PRICE = PlatformParams.PRICE_K.code();
    private static final String BATCH = PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.code();
    private static final String K_NAME = PlatformParams.DISCLOSURE_K.name();
    private static final String PRICE_NAME = PlatformParams.PRICE_K.name();
    private static final String BATCH_NAME = PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.name();
    private static final String REASON = "测试用的变更原因";

    private final ParamTestKit kit = new ParamTestKit();

    /** 复核通过后即生效，关闭提前公告。哪一项给 null 就是不放进变更单。 */
    private static PairSubmitCommand now(String k, String price, String batch) {
        return new PairSubmitCommand(k, price, batch, REASON, EffectiveMode.ON_APPROVAL, null, null,
                ParamTestKit.ANNOUNCE_OFF_REASON, true);
    }

    /** 指定时间生效，关闭提前公告。 */
    private static PairSubmitCommand at(String k, String price, String batch, LocalDateTime effectiveAt) {
        return new PairSubmitCommand(k, price, batch, REASON, EffectiveMode.AT_TIME, effectiveAt, null,
                ParamTestKit.ANNOUNCE_OFF_REASON, true);
    }

    /** 指定时间生效，提前公告照默认（7 天）。 */
    private static PairSubmitCommand announcing(String k, String price, String batch, LocalDateTime effectiveAt) {
        return new PairSubmitCommand(k, price, batch, REASON, EffectiveMode.AT_TIME, effectiveAt, null, null, null);
    }

    private ChangeView submit(PairSubmitCommand command) {
        return kit.as(AUDITOR, () -> kit.service.submitPair(command));
    }

    private List<ParamChange> sheet(long anyMemberId) {
        return kit.changes.findPair(kit.changes.find(anyMemberId).orElseThrow().pairId());
    }

    private int effective(ParamDefinition definition) {
        return Integer.parseInt(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, definition.code())
                .map(EffectiveContent::value).orElse(definition.defaultValue()));
    }

    private void assertNothingInFlight() {
        assertThat(kit.changes.findInFlightOfType(PlatformParams.CHANGE_TYPE)).isEmpty();
    }

    // ---------------------------------------------------------------- 提交

    @Test
    void 三项一起改_三条连在一起_一个申请编号_k在前_然后是k价和最小回补批量() {
        // 默认值：k 5、k_价 8、最小回补批量 5。单独把 k 调到 10 过不了 k_价、最小回补批量两条约束
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "10")), ParamErrorCode.CONSTRAINT_CONFLICT);

        ChangeView view = submit(now("10", "12", "10"));

        ParamChange lead = view.change();
        assertThat(lead.objectKey()).isEqualTo(K);
        assertThat(lead.pairLead()).isTrue();
        assertThat(view.pair().pairId()).isEqualTo(lead.changeId());
        assertThat(view.pair().pairNo()).isEqualTo("CHG-20261123-01");
        assertThat(view.pair().partners()).extracting(ParamChange::objectKey).containsExactly(PRICE, BATCH);
        List<ParamChange> members = sheet(lead.changeId());
        assertThat(members).extracting(ParamChange::objectKey).containsExactly(K, PRICE, BATCH);
        assertThat(members).extracting(ParamChange::changeNo).containsOnly("CHG-20261123-01");
        assertThat(members).extracting(ParamChange::afterValue).containsExactly("10", "12", "10");
        assertThat(members).extracting(ParamChange::beforeValue).containsExactly("5", "8", "5");
        assertThat(members).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
            assertThat(change.direction()).isEqualTo(ChangeDirection.TIGHTEN);
            assertThat(change.pairId()).isEqualTo(lead.changeId());
            assertThat(change.reviewRequired()).isTrue();
            assertThat(change.reason()).isEqualTo(REASON);
            assertThat(change.announceOff()).isTrue();
            assertThat(change.submitter().id()).isEqualTo(AUDITOR.userId());
        });
        // 从随行的一条看：别的两条是 k 和另一项
        ChangeView fromBatch = kit.as(AUDITOR, () -> kit.service.get(members.get(2).changeId()));
        assertThat(fromBatch.pair().lead()).isFalse();
        assertThat(fromBatch.pair().pairNo()).isEqualTo("CHG-20261123-01");
        assertThat(fromBatch.pair().partners()).extracting(ParamChange::objectKey).containsExactly(K, PRICE);

        // 事件一条变更一条；待复核的通知一张单一条；留痕一条变更一条
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.SUBMITTED, ParamChangeEventType.SUBMITTED,
                ParamChangeEventType.SUBMITTED);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(kit.notices.get(0).changeId()).isEqualTo(lead.changeId());
        assertThat(kit.audit.rows()).filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS)
                .extracting(row -> row.event().summary()).containsExactlyInAnyOrder(
                        "提交变更（一起改）：平台参数“" + K_NAME + "”",
                        "提交变更（一起改）：平台参数“" + PRICE_NAME + "”",
                        "提交变更（一起改）：平台参数“" + BATCH_NAME + "”");

        // 整张单只占一个当日序号：下一条变更是 02
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.nMin", "25"))).change()
                .changeNo()).isEqualTo("CHG-20261123-02");
        // 提交不改变生效的值
        assertThat(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE)).isEmpty();
    }

    @Test
    void 只带k和k价_两条连在一起_最小回补批量不动() {
        kit.withBackfillBatchHeadroom();
        ChangeView view = submit(now("9", "12", null));

        assertThat(sheet(view.change().changeId())).extracting(ParamChange::objectKey).containsExactly(K, PRICE);
        assertThat(view.pair().partners()).extracting(ParamChange::objectKey).containsExactly(PRICE);
        assertThat(view.pair().partner().objectKey()).isEqualTo(PRICE);
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, BATCH)).isEmpty();

        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(9);
        assertThat(effective(PlatformParams.PRICE_K)).isEqualTo(12);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
    }

    @Test
    void 没放进变更单的那一项按它现行的值比_过不了约束的不收() {
        // 只带 k_价：最小回补批量还是 5，比新的 k 小
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submitPair(now("9", "12", null)),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("最小回补批量不能小于 k");
        // 只带最小回补批量：k_价还是 8，比新的 k 小
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submitPair(now("9", null, "9")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("价格的最小有价企业数 k_价不能低于 k");
        // 三项都带也要满足：k_价不能低于 k，最小回补批量不能小于 k，k 不能大于 N_min（20）
        kit.rejected(AUDITOR, () -> kit.service.submitPair(now("10", "9", "10")), ParamErrorCode.CONSTRAINT_CONFLICT);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(now("10", "12", "9")), ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submitPair(now("21", "22", "21")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("k 不能大于最小数据池企业数 N_min");
        assertNothingInFlight();
        assertThat(kit.audit.rows()).isEmpty();
    }

    @Test
    void 必含k_另外两项至少放进一项_放进去的每一项都要调大() {
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submitPair(now("8", null, null)),
                CommonErrorCode.REQUIRED_FIELD_MISSING).getMessage()).contains("至少一项").contains("k 的单项变更");
        kit.rejected(AUDITOR, () -> kit.service.submitPair(now(null, "12", "8")),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(now("8", " ", "8")),
                CommonErrorCode.REQUIRED_FIELD_MISSING);

        // k 没有调大
        kit.rejected(AUDITOR, () -> kit.service.submitPair(now("5", "12", "8")), ParamErrorCode.PAIR_NOT_TIGHTENING);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(now("4", "12", "8")), ParamErrorCode.PAIR_NOT_TIGHTENING);
        // k_价和现行的一样、比现行的小
        BizException same = kit.rejected(AUDITOR, () -> kit.service.submitPair(now("8", "8", "8")),
                ParamErrorCode.VALUE_UNCHANGED);
        assertThat(same.getMessage()).isEqualTo("k_价的新值和现行的值一样：放进一起改的每一项都要调大，不调的这一项不要放进变更单");
        BizException lower = kit.rejected(AUDITOR, () -> kit.service.submitPair(now("6", "7", "8")),
                ParamErrorCode.PAIR_NOT_TIGHTENING);
        assertThat(lower.getMessage()).isEqualTo("一起改里k_价的新值不能小于现行的值。调小k_价请提交它的单项变更");
        // 取值本身不合要求的照参数自己的规则
        kit.rejected(AUDITOR, () -> kit.service.submitPair(now("8", "x", "8")), ParamErrorCode.VALUE_INVALID);
        assertNothingInFlight();
    }

    @Test
    void 提交要三项各自的操作权限_不是平台运营后台的人不能用() {
        kit.rejected(OPERATOR, () -> kit.service.submitPair(now("10", "12", "10")), CommonErrorCode.FORBIDDEN);
        kit.rejected(ParamTestKit.UPSTREAM_ADMIN, () -> kit.service.submitPair(now("10", "12", "10")),
                CommonErrorCode.FORBIDDEN);
        assertNothingInFlight();
    }

    @Test
    void 三项里任何一项有在途的变更_整张单不能提交_提示说明是哪一项和为什么() {
        // k_价有一条待复核的单项变更
        kit.as(SUPER, () -> kit.service.submit(kit.platformNow(PRICE, "9")));
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submitPair(now("8", "12", "8")),
                ParamErrorCode.CHANGE_IN_FLIGHT).getMessage())
                .isEqualTo("“" + PRICE_NAME + "”已有一条待复核的变更，要等它复核通过并生效、被驳回或者撤回以后才能提交新的");
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, K)).isEmpty();
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, BATCH)).isEmpty();
    }

    @Test
    void 变更单待生效时_三项都不能再提交_提示要先撤销待生效的变更() {
        ChangeView view = submit(at("10", "12", "10", kit.now().plusDays(3)));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));

        for (String key : List.of(K, PRICE, BATCH)) {
            String value = key.equals(PRICE) ? "13" : "11";
            assertThat(kit.rejected(AUDITOR_2, () -> kit.service.submit(kit.platformNow(key, value)),
                    ParamErrorCode.CHANGE_IN_FLIGHT).getMessage()).as(key)
                    .isEqualTo("这个对象已有一条复核通过、还没有生效的变更，要先撤销待生效的变更再重新提交");
        }
        assertThat(kit.rejected(AUDITOR_2, () -> kit.service.submitPair(now("11", "13", "11")),
                ParamErrorCode.CHANGE_IN_FLIGHT).getMessage())
                .isEqualTo("“" + K_NAME + "”已有一条复核通过、还没有生效的变更，要先撤销待生效的变更再重新提交");
    }

    @Test
    void 整单的提前公告_默认七天_可以关闭_关闭要填原因_三条记的一样() {
        // 不关闭公告：默认提前 7 天，要指定生效时间，并且在 7 天以后
        kit.rejected(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("10", "12", "10", REASON,
                EffectiveMode.ON_APPROVAL, null, null, null, null)), ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(
                announcing("10", "12", "10", kit.now().plusDays(7).minusSeconds(1))),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        // 关闭公告要填原因；天数填 0 不是关闭的填法
        kit.rejected(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("10", "12", "10", REASON,
                EffectiveMode.ON_APPROVAL, null, null, " ", true)), ParamErrorCode.ANNOUNCE_OFF_REASON_REQUIRED);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("10", "12", "10", REASON,
                EffectiveMode.AT_TIME, kit.now().plusDays(3), 0, null, null)), CommonErrorCode.INVALID_FIELD_FORMAT);
        assertNothingInFlight();

        LocalDateTime effectiveAt = kit.now().plusDays(7);
        ChangeView view = submit(announcing("10", "12", "10", effectiveAt));
        assertThat(sheet(view.change().changeId())).allSatisfy(change -> {
            assertThat(change.announceDays()).isEqualTo(7);
            assertThat(change.announceOff()).isFalse();
            assertThat(change.announceAt()).isEqualTo(kit.now());
            assertThat(change.effectiveAt()).isEqualTo(effectiveAt);
        });
    }

    // ---------------------------------------------------------------- 复核、驳回、撤回

    @Test
    void 整单一起复核通过_复核通过后即生效的三条同时生效_各留一个版本_通知一张单一条() {
        ChangeView view = submit(now("10", "12", "10"));
        List<ParamChange> members = sheet(view.change().changeId());
        kit.notices.clear();
        kit.events.clear();
        kit.audit.clear();

        // 对随行的一条下手，也是整张单
        ChangeView approved = kit.as(SUPER, () -> kit.service.approve(members.get(1).changeId(), "同意"));

        assertThat(approved.change().objectKey()).isEqualTo(PRICE);
        assertThat(sheet(view.change().changeId())).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
            assertThat(change.reviewer().id()).isEqualTo(SUPER.userId());
            assertThat(change.reviewComment()).isEqualTo("同意");
            assertThat(change.activatedAt()).isEqualTo(kit.now());
            assertThat(change.versionNo()).isEqualTo(1);
        });
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(10);
        assertThat(effective(PlatformParams.PRICE_K)).isEqualTo(12);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
        List<EffectiveContent> contents = kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE);
        assertThat(contents).hasSize(3);
        assertThat(contents).extracting(EffectiveContent::effectiveFrom).containsOnly(kit.now());

        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.APPROVED, ParamChangeEventType.APPROVED,
                ParamChangeEventType.APPROVED, ParamChangeEventType.ACTIVATED, ParamChangeEventType.ACTIVATED,
                ParamChangeEventType.ACTIVATED);
        assertThat(kit.audit.rows()).filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS).hasSize(6);
        // 关闭了提前公告：生效时给下游的“已调整”一张单只有一条
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.EFFECTIVE_NOTICE);
        assertThat(kit.notices.get(0).changeId()).isEqualTo(view.change().changeId());
        assertNothingInFlight();
    }

    @Test
    void 提交人不能复核自己的变更单_这次尝试三条上都留痕() {
        ChangeView view = submit(now("10", "12", "10"));
        kit.audit.clear();

        kit.rejected(AUDITOR, () -> kit.service.approve(view.change().changeId(), "自己通过"),
                ParamErrorCode.SELF_REVIEW_FORBIDDEN);

        assertThat(sheet(view.change().changeId())).extracting(ParamChange::status)
                .containsOnly(ParamChangeStatus.IN_REVIEW);
        List<InMemoryAuditLogger.Row> rows = kit.audit.rows();
        assertThat(rows).hasSize(3);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
            assertThat(row.errorCode()).isEqualTo(1530);
        });
    }

    @Test
    void 整单一起驳回_整单一起撤回_三个对象都放开() {
        ChangeView rejected = submit(now("10", "12", "10"));
        kit.as(SUPER, () -> kit.service.reject(rejected.pair().partners().get(1).changeId(), "先不调"));
        assertThat(sheet(rejected.change().changeId())).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.REJECTED);
            assertThat(change.reviewComment()).isEqualTo("先不调");
        });
        assertNothingInFlight();

        ChangeView withdrawn = submit(now("10", "12", "10"));
        assertThat(withdrawn.change().changeNo()).isEqualTo("CHG-20261123-02");
        kit.rejected(SUPER, () -> kit.service.withdraw(withdrawn.change().changeId()), CommonErrorCode.FORBIDDEN);
        kit.as(AUDITOR, () -> kit.service.withdraw(withdrawn.pair().partners().get(0).changeId()));
        assertThat(sheet(withdrawn.change().changeId())).extracting(ParamChange::status)
                .containsOnly(ParamChangeStatus.WITHDRAWN);
        assertNothingInFlight();
        assertThat(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE)).isEmpty();
    }

    // ---------------------------------------------------------------- 指定时间生效

    @Test
    void 指定生效时间的_复核通过后三条都待生效_到时间一起生效_少一条都不生效() {
        ChangeView view = submit(at("10", "12", "10", kit.now().plusDays(3)));
        long leadId = view.change().changeId();
        kit.as(SUPER, () -> kit.service.approve(leadId, "同意"));
        assertThat(sheet(leadId)).extracting(ParamChange::status).containsOnly(ParamChangeStatus.PENDING_EFFECTIVE);

        kit.clock.advance(Duration.ofDays(3).minusSeconds(1));
        assertThat(kit.activator.activateDue()).isZero();
        kit.clock.advance(Duration.ofSeconds(1));
        assertThat(kit.activator.activateDue()).isEqualTo(3);
        assertThat(sheet(leadId)).extracting(ParamChange::status).containsOnly(ParamChangeStatus.EFFECTIVE);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(10);
        assertThat(effective(PlatformParams.PRICE_K)).isEqualTo(12);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
        assertThat(kit.activator.activateDue()).isZero();
    }

    @Test
    void 生效时有一条已经不是待生效_三条都不生效() {
        ChangeView view = submit(at("10", "12", "10", kit.now().plusDays(3)));
        long leadId = view.change().changeId();
        kit.as(SUPER, () -> kit.service.approve(leadId, "同意"));
        // 造一个不该出现的样子：绕过服务层，只把 k_价那一条撤销掉
        long priceId = view.pair().partners().get(0).changeId();
        assertThat(kit.changes.cancel(priceId, Actor.of(SUPER), kit.now(), "测试里造的")).isTrue();

        kit.clock.advance(Duration.ofDays(3));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.activator.activate(leadId)).isFalse();
        assertThat(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE)).isEmpty();
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
    }

    // ---------------------------------------------------------------- 生效前撤销

    /** 一张三项的变更单，10 天后生效、默认提前 7 天公告，已经复核通过。返回主的一条的标识。 */
    private long pendingAnnouncing() {
        ChangeView view = submit(announcing("10", "12", "10", kit.now().plusDays(10)));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));
        return view.change().changeId();
    }

    @Test
    void 整单一起申请撤销_申请人自己复核不了_另一人通过后三条一起撤销_到时间不生效() {
        long leadId = pendingAnnouncing();
        List<ParamChange> members = sheet(leadId);
        kit.notices.clear();
        kit.events.clear();
        kit.audit.clear();

        // 对随行的一条申请，也是整张单
        ChangeView requested = kit.as(AUDITOR_2, () -> kit.service.cancel(members.get(2).changeId(), "三项都先不调"));
        assertThat(requested.change().status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        assertThat(sheet(leadId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
            assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.APPLIED);
            assertThat(change.cancelRequest().applicant().id()).isEqualTo(AUDITOR_2.userId());
            assertThat(change.cancelRequest().reason()).isEqualTo("三项都先不调");
            assertThat(change.withdrawnAt()).isNull();
        });
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.CANCEL_REQUESTED,
                ParamChangeEventType.CANCEL_REQUESTED, ParamChangeEventType.CANCEL_REQUESTED);
        // 撤销申请的通知一张单一条
        assertThat(kit.notices).extracting(ParamNotice::kind)
                .containsExactly(ParamNotice.Kind.CANCEL_REVIEW_PENDING);
        assertThat(kit.notices.get(0).changeId()).isEqualTo(leadId);
        assertThat(kit.audit.rows()).filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS)
                .extracting(row -> row.event().summary()).containsExactlyInAnyOrder(
                        "申请生效前撤销（一起改）：平台参数“" + K_NAME + "”",
                        "申请生效前撤销（一起改）：平台参数“" + PRICE_NAME + "”",
                        "申请生效前撤销（一起改）：平台参数“" + BATCH_NAME + "”");
        // 页面：申请人看不到复核撤销的按钮，别人看得到
        assertThat(requested.canReviewCancel()).isFalse();
        assertThat(kit.as(SUPER, () -> kit.service.get(leadId)).canReviewCancel()).isTrue();

        // 申请人自己复核不了，三条上都留痕
        kit.audit.clear();
        kit.rejected(AUDITOR_2, () -> kit.service.approveCancel(leadId, null), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        kit.rejected(AUDITOR_2, () -> kit.service.rejectCancel(members.get(1).changeId(), "x"),
                ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        assertThat(kit.audit.rows()).hasSize(6).allSatisfy(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
            assertThat(row.errorCode()).isEqualTo(1530);
        });
        kit.rejected(OPERATOR, () -> kit.service.approveCancel(leadId, null), CommonErrorCode.FORBIDDEN);
        assertThat(sheet(leadId)).extracting(ParamChange::status).containsOnly(ParamChangeStatus.CANCEL_REVIEW);

        // 原提交人复核通过（对随行的一条下手）
        kit.events.clear();
        kit.clock.advance(Duration.ofHours(2));
        ChangeView cancelled = kit.as(AUDITOR, () -> kit.service.approveCancel(members.get(1).changeId(), "同意"));
        assertThat(cancelled.change().status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(sheet(leadId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
            assertThat(change.withdrawnBy().id()).isEqualTo(AUDITOR_2.userId());
            assertThat(change.withdrawReason()).isEqualTo("三项都先不调");
            assertThat(change.withdrawnAt()).isEqualTo(kit.now());
            assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.APPROVED);
            assertThat(change.cancelRequest().reviewer().id()).isEqualTo(AUDITOR.userId());
        });
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.CANCELLED, ParamChangeEventType.CANCELLED,
                ParamChangeEventType.CANCELLED);
        assertNothingInFlight();
        // 公告还没到发出日：不通知下游
        kit.notices.clear();
        kit.clock.advance(Duration.ofDays(12));
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE)).isEmpty();
    }

    @Test
    void 发过公告的变更单撤销_给下游发一条公告作废_写明是哪几项() {
        long leadId = pendingAnnouncing();
        kit.clock.advance(Duration.ofDays(3));
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        kit.as(AUDITOR, () -> kit.service.cancel(leadId, "三项都先不调"));
        kit.as(SUPER_2, () -> kit.service.approveCancel(leadId, null));
        kit.notices.clear();

        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).hasSize(1);
        ParamNotice notice = kit.notices.get(0);
        assertThat(notice.kind()).isEqualTo(ParamNotice.Kind.ANNOUNCE_VOID);
        assertThat(notice.changeId()).isEqualTo(leadId);
        assertThat(notice.objectName()).isEqualTo(K_NAME + "、" + PRICE_NAME + "、" + BATCH_NAME);
        assertThat(notice.effectiveAt()).isEqualTo(ParamTestKit.START.plusDays(10));
    }

    @Test
    void 整单驳回撤销_意见必填_回到待生效_到时间三条一起生效() {
        long leadId = pendingAnnouncing();
        kit.as(AUDITOR, () -> kit.service.cancel(leadId, "三项都先不调"));
        kit.events.clear();

        kit.rejected(SUPER, () -> kit.service.rejectCancel(leadId, " "), CommonErrorCode.REQUIRED_FIELD_MISSING);
        ChangeView back = kit.as(SUPER, () -> kit.service.rejectCancel(leadId, "照常生效"));
        assertThat(back.change().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(sheet(leadId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
            assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.REJECTED);
            assertThat(change.cancelRequest().comment()).isEqualTo("照常生效");
            assertThat(change.effectiveAt()).isEqualTo(ParamTestKit.START.plusDays(10));
        });
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.CANCEL_REJECTED,
                ParamChangeEventType.CANCEL_REJECTED, ParamChangeEventType.CANCEL_REJECTED);

        kit.clock.set(ParamTestKit.START.plusDays(10));
        assertThat(kit.activator.activateDue()).isEqualTo(3);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(10);
    }

    @Test
    void 整单撤销待复核时到了生效时间_三条照常一起生效_撤销申请都关闭() {
        long leadId = pendingAnnouncing();
        kit.as(AUDITOR, () -> kit.service.cancel(leadId, "三项都先不调"));
        kit.audit.clear();

        kit.clock.set(ParamTestKit.START.plusDays(10));
        assertThat(kit.activator.activateDue()).isEqualTo(3);

        assertThat(sheet(leadId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
            assertThat(change.versionNo()).isEqualTo(1);
            assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.CLOSED);
            assertThat(change.cancelRequest().comment()).isEqualTo(ParamCancelStatus.CLOSED_NOTE);
            assertThat(change.withdrawnAt()).isNull();
        });
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(10);
        assertThat(effective(PlatformParams.PRICE_K)).isEqualTo(12);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
        // 留痕：三条生效、三条撤销申请关闭
        assertThat(kit.audit.rows()).filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS)
                .extracting(row -> row.event().summary())
                .filteredOn(summary -> summary.startsWith("撤销申请关闭（变更已按原定时间生效）")).hasSize(3);
        kit.rejected(SUPER, () -> kit.service.approveCancel(leadId, null), CommonErrorCode.STATE_CONFLICT);
        assertNothingInFlight();
    }

    @Test
    void 变更单撤销待复核期间_三项都还占着_提示写明在等撤销复核() {
        long leadId = pendingAnnouncing();
        kit.as(AUDITOR, () -> kit.service.cancel(leadId, "三项都先不调"));

        assertThat(kit.rejected(AUDITOR_2, () -> kit.service.submitPair(now("11", "13", "11")),
                ParamErrorCode.CHANGE_IN_FLIGHT).getMessage()).isEqualTo("“" + K_NAME
                        + "”已有一条复核通过、还没有生效的变更，它的撤销申请正在等另一人复核，撤销复核通过以后才能重新提交");
        kit.rejected(AUDITOR_2, () -> kit.service.submit(kit.platformNow(PRICE, "13")),
                ParamErrorCode.CHANGE_IN_FLIGHT);

        kit.as(SUPER, () -> kit.service.approveCancel(leadId, null));
        assertThat(submit(now("11", "13", "11")).change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }
}
