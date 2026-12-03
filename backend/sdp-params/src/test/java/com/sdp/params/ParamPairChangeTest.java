package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.AUDITOR_2;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.ParamTestKit.SUPER_2;
import static com.sdp.params.ParamTestKit.UPSTREAM_ADMIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamChangeEvent;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.ParamViews.VersionView;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * “两项一起改”（OQ-206，业务方 2026-12-01 定）：一张变更单同时调大格子阈值 k 和最小回补批量，照常复核，
 * 两条一起生效。约束“最小回补批量不能小于 k”保留，披露阈值不经这条路放宽。
 *
 * <p>每条规则这里都有用例看着；连真库才看得出来的（两个人同时提交、事务回滚）在 ParamPairChangeIT。
 */
class ParamPairChangeTest {

    private static final String K = PlatformParams.DISCLOSURE_K.code();
    private static final String BATCH = PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.code();
    private static final String N_MIN = PlatformParams.DISCLOSURE_N_MIN.code();
    private static final String PRICE_K = PlatformParams.PRICE_K.code();
    private static final String REASON = "测试用的变更原因";

    private final ParamTestKit kit = new ParamTestKit();

    /** k 和最小回补批量一起调大，复核通过后即生效。收紧类默认要提前 7 天公告，这里关闭公告并填了原因。 */
    private static PairSubmitCommand pairNow(String k, String batch) {
        return new PairSubmitCommand(k, null, batch, REASON, EffectiveMode.ON_APPROVAL, null, null,
                ParamTestKit.ANNOUNCE_OFF_REASON, true);
    }

    /** k 和最小回补批量一起调大，指定时间生效。公告天数没填（null 或 0）的按关闭提前公告提交。 */
    private static PairSubmitCommand pairAt(String k, String batch, LocalDateTime effectiveAt, Integer announceDays) {
        boolean off = announceDays == null || announceDays == 0;
        return new PairSubmitCommand(k, null, batch, REASON, EffectiveMode.AT_TIME, effectiveAt,
                off ? null : announceDays, off ? ParamTestKit.ANNOUNCE_OFF_REASON : null, off ? Boolean.TRUE : null);
    }

    private ChangeView submitPair(PairSubmitCommand command) {
        return kit.as(AUDITOR, () -> kit.service.submitPair(command));
    }

    private ParamChange change(long changeId) {
        return kit.changes.find(changeId).orElseThrow();
    }

    private int effective(ParamDefinition definition) {
        return Integer.parseInt(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, definition.code())
                .map(EffectiveContent::value).orElse(definition.defaultValue()));
    }

    private void assertUntouched() {
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, K)).isEmpty();
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, BATCH)).isEmpty();
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
    }

    /** 把价格的 k_价放到 20（收紧，复核通过后即生效），给 k 往上留出余地；再把这一步留下的东西清掉。 */
    private void raisePriceKTo20() {
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(PRICE_K, "20")));
        kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));
        kit.noticeDispatcher.dispatchPending();
        kit.notices.clear();
        kit.events.clear();
        kit.audit.clear();
    }

    // ---------------------------------------------------------------- 提交

    @Test
    void 默认值上_一张变更单同时带两个新值_提交成两条连在一起的待复核变更() {
        ChangeView view = submitPair(pairNow("8", "8"));

        ParamChange lead = view.change();
        assertThat(lead.objectKey()).isEqualTo(K);
        assertThat(lead.pairLead()).isTrue();
        assertThat(lead.pairId()).isEqualTo(lead.changeId());
        assertThat(view.pair()).isNotNull();
        assertThat(view.pair().lead()).isTrue();
        assertThat(view.pair().pairId()).isEqualTo(lead.changeId());
        assertThat(view.pair().pairNo()).isEqualTo("CHG-20261123-01");
        ParamChange companion = view.pair().partner();
        assertThat(companion.objectKey()).isEqualTo(BATCH);
        assertThat(companion.pairId()).isEqualTo(lead.changeId());
        assertThat(companion.pairLead()).isFalse();
        assertThat(companion.changeId()).isNotEqualTo(lead.changeId());

        // 整张变更单一个申请编号
        assertThat(lead.changeNo()).isEqualTo("CHG-20261123-01");
        assertThat(companion.changeNo()).isEqualTo("CHG-20261123-01");
        for (ParamChange change : List.of(lead, companion)) {
            assertThat(change.paramType()).isEqualTo(PlatformParams.CHANGE_TYPE);
            assertThat(change.status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
            assertThat(change.direction()).isEqualTo(ChangeDirection.TIGHTEN);
            assertThat(change.beforeValue()).isEqualTo("5");
            assertThat(change.afterValue()).isEqualTo("8");
            assertThat(change.reviewRequired()).isTrue();
            assertThat(change.reason()).isEqualTo(REASON);
            assertThat(change.effectiveMode()).isEqualTo(EffectiveMode.ON_APPROVAL);
            assertThat(change.effectiveAt()).isNull();
            assertThat(change.announceDays()).isZero();
            assertThat(change.submitter().id()).isEqualTo(AUDITOR.userId());
            assertThat(change.submittedAt()).isEqualTo(kit.now());
            assertThat(change.versionNo()).isNull();
        }
        assertThat(view.submittedByMe()).isTrue();
        assertThat(view.canApprove()).isFalse();
        assertThat(view.canWithdraw()).isTrue();

        // 两个对象各有一条在途的变更；提交不改变生效的值
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, K).orElseThrow().changeId())
                .isEqualTo(lead.changeId());
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, BATCH).orElseThrow().changeId())
                .isEqualTo(companion.changeId());
        assertThat(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE)).isEmpty();
        assertThat(kit.changes.findPair(lead.changeId())).extracting(ParamChange::changeId)
                .containsExactly(lead.changeId(), companion.changeId());
    }

    @Test
    void 提交_领域事件两条各发一条_待复核的通知一张变更单只发一条() {
        ChangeView view = submitPair(pairNow("8", "8"));

        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.SUBMITTED, ParamChangeEventType.SUBMITTED);
        assertThat(kit.events).extracting(ParamChangeEvent::objectKey).containsExactly(K, BATCH);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(kit.notices.get(0).changeId()).isEqualTo(view.change().changeId());
        assertThat(kit.notices.get(0).changeNo()).isEqualTo("CHG-20261123-01");
        // 没有留着没发的
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).hasSize(1);
    }

    @Test
    void 提交留痕_两条变更各记一条_写明是两项一起改() {
        submitPair(pairNow("8", "9"));

        List<InMemoryAuditLogger.Row> rows = kit.audit.rows();
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(AuditOutcome.STARTED,
                AuditOutcome.STARTED, AuditOutcome.SUCCESS, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).event().objectId()).isEqualTo(K);
        assertThat(rows.get(0).event().summary()).isEqualTo("提交变更（一起改）：平台参数“单元格最小贡献企业数”");
        assertThat(rows.get(0).event().before().asMap()).containsEntry("content", "5");
        assertThat(rows.get(0).event().after().asMap()).containsEntry("content", "8")
                .containsEntry("status", "IN_REVIEW").containsEntry("direction", "TIGHTEN");
        assertThat(rows.get(1).event().objectId()).isEqualTo(BATCH);
        assertThat(rows.get(1).event().summary()).isEqualTo("提交变更（一起改）：平台参数“最小回补批量”");
        assertThat(rows.get(1).event().after().asMap()).containsEntry("content", "9");
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.actor().userId()).isEqualTo(AUDITOR.userId());
            assertThat(row.event().reason()).isEqualTo(REASON);
        });
    }

    @Test
    void 留痕写不进去_变更单不提交() {
        kit.audit.failWrites(true);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8", "8")),
                AuditErrorCode.AUDIT_WRITE_FAILED);
        assertUntouched();
        assertThat(kit.events).isEmpty();
        assertThat(kit.notices).isEmpty();
    }

    // ---------------------------------------------------------------- 规则：只用于收紧

    @Test
    void 只用于收紧_k的新值必须大于现行的值() {
        // 和现行的一样、比现行的小，都不收；说明要让提交的人看得懂
        for (String k : List.of("5", "4", "3")) {
            BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow(k, "8")),
                    ParamErrorCode.PAIR_NOT_TIGHTENING);
            assertThat(error.getMessage()).as("k=" + k).contains("k 的新值要大于现行的值").contains("单项变更");
        }
        assertUntouched();
        assertThat(kit.audit.rows()).isEmpty();
        assertThat(kit.events).isEmpty();
        assertThat(ParamErrorCode.PAIR_NOT_TIGHTENING.code()).isEqualTo(3535);
        assertThat(ParamErrorCode.PAIR_NOT_TIGHTENING.httpStatus()).isEqualTo(409);
    }

    @Test
    void 只用于收紧_k现行的值是生效过的版本时_照生效的值比不照默认值比() {
        kit.withBackfillBatchHeadroom();
        ChangeView single = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "7")));
        kit.as(SUPER, () -> kit.service.approve(single.change().changeId(), "同意"));
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(7);

        // 6 比默认值 5 大，但比现行的 7 小：这是放宽，不收
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("6", "12")), ParamErrorCode.PAIR_NOT_TIGHTENING);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("7", "12")), ParamErrorCode.PAIR_NOT_TIGHTENING);
        assertThat(submitPair(pairNow("8", "12")).change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 只用于收紧_最小回补批量的新值不能小于现行的值() {
        kit.withBackfillBatchHeadroom();
        // 现行 10。k 6、最小回补批量 8：两个新值互相满足，但最小回补批量是调小，不收
        BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("6", "8")),
                ParamErrorCode.PAIR_NOT_TIGHTENING);
        assertThat(error.getMessage()).contains("最小回补批量的新值不能小于现行的值").contains("单项变更");
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, K)).isEmpty();
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, BATCH)).isEmpty();
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
    }

    @Test
    void 最小回补批量的新值和现行的一样_不收_提示不调的那一项不要放进变更单() {
        kit.withBackfillBatchHeadroom();
        BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("6", "10")),
                ParamErrorCode.VALUE_UNCHANGED);
        assertThat(error.getMessage()).contains("最小回补批量的新值和现行的值一样")
                .contains("不调的这一项不要放进变更单");
        // 只调 k 的那条路走得通
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "6"))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    // ---------------------------------------------------------------- 规则：生效后的一组值满足全部已有约束

    @Test
    void 最小回补批量的新值不能小于k的新值() {
        BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8", "7")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(error.getMessage()).isEqualTo("最小回补批量不能小于 k");
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("7", "6")), ParamErrorCode.CONSTRAINT_CONFLICT);
        assertUntouched();
        // 相等可以
        assertThat(submitPair(pairNow("7", "7")).change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void k的新值不能高于价格的k价现行的值() {
        // k_价默认 8
        BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("9", "9")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(error.getMessage()).isEqualTo("价格的最小有价企业数 k_价不能低于 k");
        assertUntouched();
    }

    @Test
    void k的新值不能大于数据池门槛现行的值() {
        raisePriceKTo20();
        // N_min 默认 20
        BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("21", "21")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(error.getMessage()).isEqualTo("k 不能大于最小数据池企业数 N_min");
        assertUntouched();
        assertThat(submitPair(pairNow("20", "20")).change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 别的参数在途的值也要满足_数据池门槛有一条调小的在途变更() {
        raisePriceKTo20();
        // N_min 在途：20 改成 10（放宽，提前 7 天公告，待复核）
        kit.as(SUPER, () -> kit.service.submit(kit.platform(N_MIN, "10", kit.now().plusDays(7), 7)));

        // k 12：满足 N_min 现行的 20，不满足在途的 10
        BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("12", "12")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(error.getMessage()).isEqualTo("k 不能大于最小数据池企业数 N_min");
        assertUntouched();
        // k 10：两边都满足
        assertThat(submitPair(pairNow("10", "10")).change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 别的参数在途的值也要满足_k价有一条调小的在途变更() {
        raisePriceKTo20();
        // k_价在途：20 改成 6
        ChangeView priceK = kit.as(SUPER, () -> kit.service.submit(kit.platform(PRICE_K, "6", kit.now().plusDays(7),
                7)));
        assertThat(priceK.change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);

        BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("7", "7")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(error.getMessage()).isEqualTo("价格的最小有价企业数 k_价不能低于 k");
        assertUntouched();
        assertThat(submitPair(pairNow("6", "6")).change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 变更单在途时_别的参数的变更照旧看得到在途的k() {
        submitPair(pairNow("8", "8"));

        // N_min 想调到 7：比在途的 k（8）小
        assertThat(kit.rejected(SUPER, () -> kit.service.submit(kit.platform(N_MIN, "7", kit.now().plusDays(7), 7)),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("k 不能大于最小数据池企业数 N_min");
        // k_价想调到 7：比在途的 k（8）小
        assertThat(kit.rejected(SUPER, () -> kit.service.submit(kit.platform(PRICE_K, "7", kit.now().plusDays(7),
                7)), ParamErrorCode.CONSTRAINT_CONFLICT).getMessage())
                .isEqualTo("价格的最小有价企业数 k_价不能低于 k");
        // 满足的照常能提交
        assertThat(kit.as(SUPER, () -> kit.service.submit(kit.platform(N_MIN, "8", kit.now().plusDays(7), 7)))
                .change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 复核时约束再查一遍_提交以后别的参数生效的值变了的通不过() {
        raisePriceKTo20();
        ChangeView view = submitPair(pairNow("12", "12"));
        // 模拟提交以后 N_min 生效的值成了 10（正常的流程里提交不进来，这里直接写生效表）
        kit.effective.platform().put(new EffectiveContent(PlatformParams.CHANGE_TYPE, N_MIN, 1, "10", kit.now(), 0L),
                kit.now());

        assertThat(kit.rejected(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("k 不能大于最小数据池企业数 N_min");
        assertThat(change(view.change().changeId()).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(change(view.pair().partner().changeId()).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(5);
    }

    @Test
    void 已有的规则没有变_默认值上单独把k调大仍然不收_调小仍然走单项变更和原来的规则() {
        // 单独调大 k：最小回补批量还是 5，照旧拦住（提示后面多的那一句见下一节）
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "6")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage())
                .isEqualTo("最小回补批量不能小于 k" + ParamPairChanges.SINGLE_K_HINT);

        // 一起改生效以后（8 和 8），k 还是不能单独再调大；调小 k 是放宽，要指定时间、提前公告
        ChangeView view = submitPair(pairNow("8", "8"));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "9")), ParamErrorCode.CONSTRAINT_CONFLICT);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "6")),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform(K, "6", kit.now().plusDays(7), 6)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);
        // 最小回补批量单独调小到 k 以下不行
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform(BATCH, "7", kit.now().plusDays(7), 7)),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        ChangeView loosen = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform(K, "6", kit.now().plusDays(7), null)));
        assertThat(loosen.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(loosen.change().announceDays()).isEqualTo(7);
        assertThat(loosen.pair()).isNull();
    }

    // ---------------------------------------------------------------- 单独调大 k 被拦住时的提示（PG-O11）

    @Test
    void 单独调大k被最小回补批量拦住_提示里带上可以用两项一起改_拦不拦和错误码都没变() {
        BizException error = kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "6")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(error.getMessage())
                .isEqualTo("最小回补批量不能小于 k。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大");
        assertThat(ParamErrorCode.CONSTRAINT_CONFLICT.code()).isEqualTo(3533);
        assertUntouched();
        assertThat(kit.audit.rows()).isEmpty();
        assertThat(kit.events).isEmpty();

        // 指定生效时间的也一样拦、一样提示
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform(K, "8", kit.now().plusDays(3), 0)),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).endsWith(ParamPairChanges.SINGLE_K_HINT);
        // 提示的那条路走得通
        assertThat(submitPair(pairNow("6", "6")).change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 最小回补批量现行的值比k大时_k单独调到超过它_同样拦住同样提示_不超过的照常能提交() {
        kit.withBackfillBatchHeadroom();
        raisePriceKTo20();
        // 最小回补批量现行 10
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "11")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage())
                .isEqualTo("最小回补批量不能小于 k" + ParamPairChanges.SINGLE_K_HINT);
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "10"))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 单独调小最小回补批量被同一条约束拦住_不带两项一起改那一句() {
        kit.withBackfillBatchHeadroom();
        ChangeView single = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "8")));
        kit.as(SUPER, () -> kit.service.approve(single.change().changeId(), "同意"));
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);

        // 最小回补批量 10 调到 7：比现行的 k（8）小
        assertThat(kit.rejected(AUDITOR,
                () -> kit.service.submit(kit.platform(BATCH, "7", kit.now().plusDays(7), 7)),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("最小回补批量不能小于 k");
    }

    @Test
    void 别的约束拦住k的_k价拦住的也带一起改那一句_数据池门槛拦住的照原样() {
        // k_价默认 8：k 调到 9，先被 k_价拦住（这时候最小回补批量也比 9 小）。k_价现在也能放进一起改，提示里带上
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "9")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage())
                .isEqualTo("价格的最小有价企业数 k_价不能低于 k。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大");
        // N_min 默认 20
        raisePriceKTo20();
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "21")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("k 不能大于最小数据池企业数 N_min");
        // 别的参数被和 k 有关的约束拦住的也不带
        assertThat(kit.rejected(AUDITOR,
                () -> kit.service.submit(kit.platform(PRICE_K, "4", kit.now().plusDays(7), 7)),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("价格的最小有价企业数 k_价不能低于 k");
    }

    @Test
    void 最小回补批量有在途的变更时_两项一起改也提交不了_单独调大k被拦住的提示不带那一句() {
        // 最小回补批量在途：5 改成 8（待复核）。k 调到 6：比现行的 5 大，拦住
        kit.as(SUPER, () -> kit.service.submit(kit.platformNow(BATCH, "8")));

        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "6")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("最小回补批量不能小于 k");
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("6", "9")), ParamErrorCode.CHANGE_IN_FLIGHT);
    }

    @Test
    void 复核时再查约束被拦住的_提示照原样_这时候k已经在途_两项一起改提交不了() {
        kit.withBackfillBatchHeadroom();
        ChangeView single = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "8")));
        // 模拟提交以后最小回补批量生效的值成了 7（正常的流程里提交不进来，这里直接写生效表）
        kit.effective.platform().put(new EffectiveContent(PlatformParams.CHANGE_TYPE, BATCH, 2, "7", kit.now(), 0L),
                kit.now());

        assertThat(kit.rejected(SUPER, () -> kit.service.approve(single.change().changeId(), "同意"),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("最小回补批量不能小于 k");
    }

    @Test
    void 需求文档附录C的例子_k从5调到8_最小回补批量5调到6不能提交_5调到8可以() {
        BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8", "6")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        // 一起改里两个新值互相比不过的，提示是约束原来的那一句，不带“可以用两项一起改”
        assertThat(error.getMessage()).isEqualTo("最小回补批量不能小于 k");
        assertUntouched();

        ChangeView view = submitPair(pairNow("8", "8"));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(8);
    }

    // ---------------------------------------------------------------- 规则：取值、必填、生效时间

    @Test
    void 取值照两个参数各自的范围查() {
        // k 的范围 3 到 50，最小回补批量 5 到 50
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("51", "51")), ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8", "51")), ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8", "abc")), ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8.5", "9")), ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8", "4")), ParamErrorCode.VALUE_INVALID);
        assertUntouched();
    }

    @Test
    void 两个新值_原因_生效方式都必填() {
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow(null, "8")),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8", " ")),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(
                new PairSubmitCommand("8", "8", " ", EffectiveMode.ON_APPROVAL, null, null)),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("8", "8", REASON, null, null, null)),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("8", "8",
                "长".repeat(ParamChangeService.MAX_TEXT + 1), EffectiveMode.ON_APPROVAL, null, null)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertUntouched();
    }

    @Test
    void 生效时间和公告天数照单项变更的规则() {
        // 复核通过后即生效的不填生效时间；指定时间的要填，要晚于现在
        kit.rejected(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("8", "8", REASON,
                EffectiveMode.ON_APPROVAL, kit.now().plusDays(1), null)), ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairAt("8", "8", null, null)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairAt("8", "8", kit.now(), null)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairAt("8", "8",
                kit.now().plusDays(ParamChangeService.MAX_EFFECTIVE_AHEAD_DAYS + 1), null)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        // 公告天数：范围以外的不收；填了天数，生效时间要在公告期之后；要公告的不能复核通过后即生效
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairAt("8", "8", kit.now().plusDays(3), -1)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairAt("8", "8", kit.now().plusDays(2), 3)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("8", "8", REASON,
                EffectiveMode.ON_APPROVAL, null, 3)), ParamErrorCode.EFFECTIVE_TIME_INVALID);
        assertUntouched();

        // 收紧的可以不提前公告，也可以自己多留几天；两条记的生效时间、公告天数一样
        ChangeView view = submitPair(pairAt("8", "8", kit.now().plusDays(3), 3));
        for (ParamChange change : List.of(view.change(), view.pair().partner())) {
            assertThat(change.effectiveMode()).isEqualTo(EffectiveMode.AT_TIME);
            assertThat(change.effectiveAt()).isEqualTo(kit.now().plusDays(3));
            assertThat(change.announceDays()).isEqualTo(3);
        }
    }

    // ---------------------------------------------------------------- 规则：谁能提交

    @Test
    void 提交要防反推参数的操作权限_不是平台运营后台的人不能用() {
        kit.rejected(OPERATOR, () -> kit.service.submitPair(pairNow("8", "8")), CommonErrorCode.FORBIDDEN);
        kit.rejected(UPSTREAM_ADMIN, () -> kit.service.submitPair(pairNow("8", "8")), CommonErrorCode.FORBIDDEN);
        assertUntouched();
        assertThat(kit.as(SUPER, () -> kit.service.submitPair(pairNow("8", "8"))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    // ---------------------------------------------------------------- 规则：在途互斥

    @Test
    void 变更单在途时_k和最小回补批量都不能再有别的在途变更() {
        ChangeView view = submitPair(pairNow("8", "8"));

        // 单项的不行：k 的、最小回补批量的
        kit.rejected(SUPER, () -> kit.service.submit(kit.platformNow(K, "7")), ParamErrorCode.CHANGE_IN_FLIGHT);
        kit.rejected(SUPER, () -> kit.service.submit(kit.platformNow(BATCH, "9")), ParamErrorCode.CHANGE_IN_FLIGHT);
        // 另一张一起改的也不行
        BizException error = kit.rejected(SUPER, () -> kit.service.submitPair(pairNow("7", "7")),
                ParamErrorCode.CHANGE_IN_FLIGHT);
        assertThat(error.getMessage()).isEqualTo(
                "“单元格最小贡献企业数”已有一条待复核的变更，要等它复核通过并生效、被驳回或者撤回以后才能提交新的");
        assertThat(kit.changes.findPair(view.change().changeId())).hasSize(2);
        assertThat(kit.changes.findInFlightOfType(PlatformParams.CHANGE_TYPE)).hasSize(2);
    }

    @Test
    void 待生效期间同样互斥_生效以后放开() {
        ChangeView view = submitPair(pairAt("8", "8", kit.now().plusDays(3), 0));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));
        assertThat(change(view.change().changeId()).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);

        kit.rejected(SUPER, () -> kit.service.submit(kit.platformNow(BATCH, "9")), ParamErrorCode.CHANGE_IN_FLIGHT);
        kit.rejected(SUPER, () -> kit.service.submit(kit.platform(K, "6", kit.now().plusDays(7), 7)),
                ParamErrorCode.CHANGE_IN_FLIGHT);
        kit.rejected(SUPER, () -> kit.service.submitPair(pairNow("7", "7")), ParamErrorCode.CHANGE_IN_FLIGHT);

        kit.clock.advance(Duration.ofDays(3));
        assertThat(kit.activator.activateDue()).isEqualTo(2);
        // 生效以后两个对象都没有在途的变更了
        assertThat(kit.as(SUPER, () -> kit.service.submit(kit.platformNow(BATCH, "9"))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void k已经有一条在途的单项变更时_不能提交一起改() {
        kit.withBackfillBatchHeadroom();
        kit.as(SUPER, () -> kit.service.submit(kit.platformNow(K, "6")));

        BizException error = kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8", "12")),
                ParamErrorCode.CHANGE_IN_FLIGHT);
        assertThat(error.getMessage()).contains("“单元格最小贡献企业数”已有一条待复核的变更");
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, BATCH)).isEmpty();
    }

    @Test
    void 最小回补批量已经有一条在途的单项变更时_不能提交一起改() {
        kit.as(SUPER, () -> kit.service.submit(kit.platformNow(BATCH, "6")));

        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("8", "8")), ParamErrorCode.CHANGE_IN_FLIGHT);
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, K)).isEmpty();
    }

    @Test
    void 有在途的先报在途_再看约束_和单项变更的顺序一样() {
        kit.withBackfillBatchHeadroom();
        kit.as(SUPER, () -> kit.service.submit(kit.platformNow(K, "6")));

        // 这张单的 k（9）还高过 k_价（8）：报的是在途，不是约束
        kit.rejected(AUDITOR, () -> kit.service.submitPair(pairNow("9", "12")), ParamErrorCode.CHANGE_IN_FLIGHT);
    }

    @Test
    void 存取这一层也挡着_检查漏过去的两行都写不进去() {
        // 绕过服务层先查的那一步，直接让存取去写：随行的那一条撞上已有的在途变更，主的一条也不留
        ChangeView single = kit.as(SUPER, () -> kit.service.submit(kit.platformNow(BATCH, "6")));
        ParamChange template = single.change();
        ParamChange lead = template.toBuilder().changeId(5001L).changeNo("CHG-20261123-90").objectKey(K)
                .pairId(5001L).build();
        ParamChange companion = template.toBuilder().changeId(5002L).changeNo("CHG-20261123-90").pairId(5001L)
                .build();
        assertThat(catchThrowable(
                () -> kit.changes.insertPair(lead, List.of(companion), ParamNotice.Kind.REVIEW_PENDING)))
                .isInstanceOf(ParamChangeStore.InFlightConflictException.class);
        assertThat(kit.changes.find(5001L)).isEmpty();
        assertThat(kit.changes.find(5002L)).isEmpty();
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, K)).isEmpty();
    }

    // ---------------------------------------------------------------- 规则：复核

    @Test
    void 提交人不能复核自己的变更单_对哪一条下手都一样_这次尝试两条上都留痕() {
        ChangeView view = submitPair(pairNow("8", "8"));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();
        kit.audit.clear();

        kit.rejected(AUDITOR, () -> kit.service.approve(leadId, "自己复核"), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        kit.rejected(AUDITOR, () -> kit.service.approve(companionId, "自己复核"),
                ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        kit.rejected(AUDITOR, () -> kit.service.reject(leadId, "自己驳回"), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        kit.rejected(AUDITOR, () -> kit.service.reject(companionId, "自己驳回"),
                ParamErrorCode.SELF_REVIEW_FORBIDDEN);

        assertThat(change(leadId).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(change(companionId).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        List<InMemoryAuditLogger.Row> rows = kit.audit.rows();
        assertThat(rows).hasSize(8);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
            assertThat(row.errorCode()).isEqualTo(ParamErrorCode.SELF_REVIEW_FORBIDDEN.code());
        });
        assertThat(rows.get(0).event().summary())
                .isEqualTo("复核通过（提交人复核自己提交的变更，已拒绝）（一起改）：平台参数“单元格最小贡献企业数”");
        assertThat(rows.get(1).event().objectId()).isEqualTo(BATCH);
    }

    @Test
    void 存取这一层也挡着_提交人自己的两条一行都改不到() {
        ChangeView view = submitPair(pairNow("8", "8"));
        long pairId = view.change().changeId();
        Actor self = Actor.of(AUDITOR);

        assertThat(kit.changes.approvePair(pairId, self, kit.now(), null, kit.now(), null)).isZero();
        assertThat(kit.changes.rejectPair(pairId, self, kit.now(), "驳回")).isZero();
        assertThat(kit.changes.findPair(pairId)).extracting(ParamChange::status)
                .containsExactly(ParamChangeStatus.IN_REVIEW, ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 没有复核权限的人不能复核() {
        ChangeView view = submitPair(pairNow("8", "8"));
        kit.rejected(OPERATOR, () -> kit.service.approve(view.change().changeId(), "同意"),
                CommonErrorCode.FORBIDDEN);
        kit.rejected(OPERATOR, () -> kit.service.reject(view.pair().partner().changeId(), "不同意"),
                CommonErrorCode.FORBIDDEN);
        assertThat(change(view.change().changeId()).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 另一个人复核通过_复核通过后即生效的_两条一起生效_各留一个版本() {
        ChangeView view = submitPair(pairNow("8", "9"));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();
        kit.events.clear();
        kit.audit.clear();

        ChangeView approved = kit.as(AUDITOR_2, () -> kit.service.approve(leadId, "同意"));

        assertThat(approved.change().changeId()).isEqualTo(leadId);
        for (long id : List.of(leadId, companionId)) {
            ParamChange change = change(id);
            assertThat(change.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
            assertThat(change.reviewer().id()).isEqualTo(AUDITOR_2.userId());
            assertThat(change.reviewComment()).isEqualTo("同意");
            assertThat(change.reviewedAt()).isEqualTo(kit.now());
            assertThat(change.effectiveAt()).isEqualTo(kit.now());
            assertThat(change.activatedAt()).isEqualTo(kit.now());
            assertThat(change.versionNo()).isEqualTo(1);
            assertThat(change.pairId()).isEqualTo(leadId);
        }
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(9);
        EffectiveContent k = kit.effective.platform().find(PlatformParams.CHANGE_TYPE, K).orElseThrow();
        EffectiveContent batch = kit.effective.platform().find(PlatformParams.CHANGE_TYPE, BATCH).orElseThrow();
        assertThat(k.versionNo()).isEqualTo(1);
        assertThat(k.changeId()).isEqualTo(leadId);
        assertThat(batch.versionNo()).isEqualTo(1);
        assertThat(batch.changeId()).isEqualTo(companionId);
        assertThat(k.effectiveFrom()).isEqualTo(batch.effectiveFrom());

        // 领域事件：两条各发复核通过、生效（关闭了提前公告，没有“公告已排定”）
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.APPROVED, ParamChangeEventType.APPROVED,
                ParamChangeEventType.ACTIVATED, ParamChangeEventType.ACTIVATED);
        // 留痕：复核通过两条（人做的），生效两条（系统做的）
        List<InMemoryAuditLogger.Row> rows = kit.audit.rows();
        assertThat(rows).extracting(row -> row.event().summary() + "/" + row.outcome()).containsExactly(
                "复核通过（一起改）：平台参数“单元格最小贡献企业数”/STARTED",
                "复核通过（一起改）：平台参数“最小回补批量”/STARTED",
                "复核通过（一起改）：平台参数“最小回补批量”/SUCCESS",
                "复核通过（一起改）：平台参数“单元格最小贡献企业数”/SUCCESS",
                "变更到时间生效（一起改）：平台参数“单元格最小贡献企业数”/STARTED",
                "变更到时间生效（一起改）：平台参数“最小回补批量”/STARTED",
                "变更到时间生效（一起改）：平台参数“最小回补批量”/SUCCESS",
                "变更到时间生效（一起改）：平台参数“单元格最小贡献企业数”/SUCCESS");
        assertThat(rows.get(0).event().after().asMap()).containsEntry("status", "PENDING_EFFECTIVE")
                .containsEntry(ParamAudit.PAIR_NO, "CHG-20261123-01");
        assertThat(rows.get(1).event().after().asMap()).containsEntry(ParamAudit.PAIR_NO, "CHG-20261123-01");
        assertThat(rows.get(1).event().refNo()).isEqualTo("CHG-20261123-01");
        assertThat(rows.get(4).actor().name()).isEqualTo(ParamActivator.TASK_NAME);
    }

    @Test
    void 对随行的那一条复核_也是两条一起() {
        ChangeView view = submitPair(pairNow("8", "8"));
        long companionId = view.pair().partner().changeId();

        ChangeView approved = kit.as(SUPER, () -> kit.service.approve(companionId, null));

        assertThat(approved.change().changeId()).isEqualTo(companionId);
        assertThat(approved.pair().lead()).isFalse();
        assertThat(approved.pair().partner().changeId()).isEqualTo(view.change().changeId());
        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(approved.pair().partner().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(8);
    }

    @Test
    void 生效前公告照k的单项变更_到发出日才发_一张变更单只发一次() {
        LocalDateTime effectiveAt = kit.now().plusDays(10);
        // k 的单项变更（收紧，默认提前 7 天公告）怎么发的
        ParamTestKit single = new ParamTestKit().withBackfillBatchHeadroom();
        ChangeView one = single.as(AUDITOR, () -> single.service.submit(new SubmitCommand(
                PlatformParams.CHANGE_TYPE, K, "8", REASON, EffectiveMode.AT_TIME, effectiveAt, null)));
        single.as(SUPER, () -> single.service.approve(one.change().changeId(), "同意"));
        assertThat(single.noticeDispatcher.dispatchPending()).isZero();
        single.clock.advance(Duration.ofDays(3));
        assertThat(single.noticeDispatcher.dispatchPending()).isEqualTo(1);

        ChangeView view = kit.as(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("8", null, "8", REASON,
                EffectiveMode.AT_TIME, effectiveAt, null, null, null)));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));
        for (ParamChange change : kit.changes.findPair(view.change().changeId())) {
            assertThat(change.announceDays()).isEqualTo(7);
            assertThat(change.announceAt()).isEqualTo(effectiveAt.minusDays(7));
        }
        // 没到发出日不发
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        kit.clock.advance(Duration.ofDays(3));
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();

        assertThat(kit.notices).extracting(ParamNotice::kind)
                .containsExactlyElementsOf(single.notices.stream().map(ParamNotice::kind).toList())
                .containsExactly(ParamNotice.Kind.REVIEW_PENDING, ParamNotice.Kind.ANNOUNCEMENT);
        ParamNotice announcement = kit.notices.get(1);
        assertThat(announcement.changeId()).isEqualTo(view.change().changeId());
        assertThat(announcement.objectKey()).isEqualTo(K);
        assertThat(announcement.effectiveAt()).isEqualTo(effectiveAt);
        assertThat(announcement.raisedOn()).isEqualTo(single.notices.get(1).raisedOn());
        // 发出时间只记在主的一行上
        assertThat(change(view.change().changeId()).announcedAt()).isEqualTo(kit.now());
        assertThat(change(view.pair().partner().changeId()).announcedAt()).isNull();
        // 到时间两条一起生效，不再另发“已调整”
        kit.clock.advance(Duration.ofDays(7));
        assertThat(kit.activator.activateDue()).isEqualTo(2);
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
    }

    @Test
    void 关闭了提前公告的变更单_生效时给下游发一条已调整_一张变更单只发一次() {
        ChangeView view = submitPair(pairAt("8", "8", kit.now().plusDays(3), 0));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));
        for (ParamChange change : kit.changes.findPair(view.change().changeId())) {
            assertThat(change.announceOff()).isTrue();
            assertThat(change.announceOffReason()).isEqualTo(ParamTestKit.ANNOUNCE_OFF_REASON);
        }
        kit.notices.clear();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();

        kit.clock.advance(Duration.ofDays(3));
        assertThat(kit.activator.activateDue()).isEqualTo(2);
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.EFFECTIVE_NOTICE);
        assertThat(kit.notices.get(0).changeId()).isEqualTo(view.change().changeId());
    }

    @Test
    void 指定生效时间的_复核通过后两条都待生效_到时间一起生效() {
        LocalDateTime effectiveAt = kit.now().plusDays(3);
        ChangeView view = submitPair(pairAt("8", "8", effectiveAt, 0));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();

        ChangeView approved = kit.as(SUPER, () -> kit.service.approve(leadId, "同意"));
        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(approved.pair().partner().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(approved.canCancel()).isTrue();
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(5);

        // 没到时间不生效，对哪一条下手都一样
        kit.clock.set(effectiveAt.minusSeconds(1));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.activator.activate(leadId)).isFalse();
        assertThat(kit.activator.activate(companionId)).isFalse();
        assertThat(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE)).isEmpty();

        // 到时间：一轮里两条都生效；再跑一轮不重复
        kit.clock.set(effectiveAt);
        kit.events.clear();
        assertThat(kit.activator.activateDue()).isEqualTo(2);
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(change(leadId).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(change(companionId).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(change(leadId).activatedAt()).isEqualTo(effectiveAt);
        assertThat(change(companionId).activatedAt()).isEqualTo(effectiveAt);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(8);
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.ACTIVATED, ParamChangeEventType.ACTIVATED);
    }

    @Test
    void 复核时离生效时间不够了的不能通过() {
        ChangeView view = submitPair(pairAt("8", "8", kit.now().plusDays(3), 3));
        kit.clock.advance(Duration.ofHours(1));
        // 公告期从复核通过算起：现在离生效不足 3 天
        kit.rejected(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"),
                ParamErrorCode.EFFECTIVE_TIME_TOO_CLOSE);
        kit.clock.advance(Duration.ofDays(4));
        kit.rejected(SUPER, () -> kit.service.approve(view.pair().partner().changeId(), "同意"),
                ParamErrorCode.EFFECTIVE_TIME_TOO_CLOSE);
        assertThat(change(view.change().changeId()).status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        // 只能驳回后重新提交
        assertThat(kit.as(SUPER, () -> kit.service.reject(view.change().changeId(), "过期了")).change().status())
                .isEqualTo(ParamChangeStatus.REJECTED);
    }

    // ---------------------------------------------------------------- 规则：驳回、撤回、撤销

    @Test
    void 驳回_两条一起驳回_要填意见_在途的位置都放开() {
        ChangeView view = submitPair(pairNow("8", "8"));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();
        kit.events.clear();

        kit.rejected(SUPER, () -> kit.service.reject(leadId, " "), CommonErrorCode.REQUIRED_FIELD_MISSING);
        ChangeView rejected = kit.as(SUPER, () -> kit.service.reject(companionId, "先不调"));

        assertThat(rejected.change().changeId()).isEqualTo(companionId);
        for (long id : List.of(leadId, companionId)) {
            assertThat(change(id).status()).isEqualTo(ParamChangeStatus.REJECTED);
            assertThat(change(id).reviewer().id()).isEqualTo(SUPER.userId());
            assertThat(change(id).reviewComment()).isEqualTo("先不调");
        }
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.REJECTED, ParamChangeEventType.REJECTED);
        assertUntouched();
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(5);
        // 驳回以后不能再复核；可以重新提交
        kit.rejected(SUPER, () -> kit.service.approve(leadId, "同意"), CommonErrorCode.STATE_CONFLICT);
        // 上一张变更单只用了一个申请编号
        assertThat(submitPair(pairNow("7", "7")).change().changeNo()).isEqualTo("CHG-20261123-02");
    }

    @Test
    void 撤回_只有提交人能撤回_两条一起撤回_没发出去的通知作废() {
        kit.noticeHandlerFails = true;
        ChangeView view = submitPair(pairNow("8", "8"));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();
        assertThat(kit.changes.noticePending(leadId)).contains(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(kit.changes.noticePending(companionId)).isEmpty();
        kit.events.clear();

        kit.rejected(SUPER, () -> kit.service.withdraw(leadId), CommonErrorCode.FORBIDDEN);
        kit.rejected(AUDITOR_2, () -> kit.service.withdraw(companionId), CommonErrorCode.FORBIDDEN);
        ChangeView withdrawn = kit.as(AUDITOR, () -> kit.service.withdraw(companionId));

        assertThat(withdrawn.change().status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        for (long id : List.of(leadId, companionId)) {
            assertThat(change(id).status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
            assertThat(change(id).withdrawnBy().id()).isEqualTo(AUDITOR.userId());
        }
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.WITHDRAWN, ParamChangeEventType.WITHDRAWN);
        assertThat(kit.changes.noticePending(leadId)).isEmpty();
        kit.noticeHandlerFails = false;
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertUntouched();
        // 撤回以后不能再撤回、不能复核
        kit.rejected(AUDITOR, () -> kit.service.withdraw(leadId), CommonErrorCode.STATE_CONFLICT);
        kit.rejected(SUPER, () -> kit.service.approve(leadId, "同意"), CommonErrorCode.STATE_CONFLICT);
    }

    @Test
    void 生效前撤销_整张单一起申请_另一人复核通过后一起撤销_到时间不再生效() {
        ChangeView view = submitPair(pairAt("8", "8", kit.now().plusDays(3), 0));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();
        // 待复核的时候撤销不了
        kit.rejected(SUPER, () -> kit.service.cancel(leadId, "不调了"), CommonErrorCode.STATE_CONFLICT);
        kit.as(SUPER, () -> kit.service.approve(leadId, "同意"));
        kit.events.clear();

        // 不能提交这项变更的人不行；要填原因
        kit.rejected(OPERATOR, () -> kit.service.cancel(leadId, "不调了"), CommonErrorCode.FORBIDDEN);
        kit.rejected(AUDITOR, () -> kit.service.cancel(leadId, " "), CommonErrorCode.REQUIRED_FIELD_MISSING);
        // 待生效的时候撤回不了（撤回只管待复核的）
        kit.rejected(AUDITOR, () -> kit.service.withdraw(leadId), CommonErrorCode.STATE_CONFLICT);
        // 对随行的那一条申请撤销，也是整张单一起；这时候只是“撤销待复核”
        ChangeView requested = kit.as(SUPER_2, () -> kit.service.cancel(companionId, "不调了"));
        assertThat(requested.change().status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        for (long id : List.of(leadId, companionId)) {
            assertThat(change(id).status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
            assertThat(change(id).cancelRequest().applicant().id()).isEqualTo(SUPER_2.userId());
            assertThat(change(id).cancelRequest().reason()).isEqualTo("不调了");
        }
        // 申请撤销的人自己复核不了；另一人复核通过，整张单一起撤销（细的规则见 ParamCancelReviewTest）
        kit.rejected(SUPER_2, () -> kit.service.approveCancel(leadId, null), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        ChangeView cancelled = kit.as(SUPER, () -> kit.service.approveCancel(leadId, "同意撤销"));

        assertThat(cancelled.change().status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        for (long id : List.of(leadId, companionId)) {
            assertThat(change(id).status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
            assertThat(change(id).withdrawnBy().id()).isEqualTo(SUPER_2.userId());
            assertThat(change(id).withdrawReason()).isEqualTo("不调了");
        }
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.CANCEL_REQUESTED,
                ParamChangeEventType.CANCEL_REQUESTED, ParamChangeEventType.CANCELLED,
                ParamChangeEventType.CANCELLED);
        // 没有发过公告：不通知下游；到时间什么都不生效
        kit.notices.clear();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        kit.clock.advance(Duration.ofDays(3));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE)).isEmpty();
        assertUntouched();
    }

    @Test
    void 已经生效的不能撤销_不能再复核() {
        ChangeView view = submitPair(pairNow("8", "8"));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));

        kit.rejected(SUPER, () -> kit.service.cancel(view.change().changeId(), "反悔"), CommonErrorCode.STATE_CONFLICT);
        kit.rejected(SUPER, () -> kit.service.approve(view.pair().partner().changeId(), "再来一次"),
                CommonErrorCode.STATE_CONFLICT);
        kit.rejected(SUPER, () -> kit.service.reject(view.change().changeId(), "驳回"), CommonErrorCode.STATE_CONFLICT);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
    }

    // ---------------------------------------------------------------- 规则：两条同时生效，不留只生效一条的样子

    @Test
    void 生效时有一条已经不是待生效_两条都不生效() {
        ChangeView view = submitPair(pairAt("8", "8", kit.now().plusDays(3), 0));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();
        kit.as(SUPER, () -> kit.service.approve(leadId, "同意"));
        // 造一个不该出现的样子：绕过服务层，只把随行的一条撤销掉
        assertThat(kit.changes.cancel(companionId, Actor.of(SUPER), kit.now(), "测试里造的")).isTrue();

        kit.clock.advance(Duration.ofDays(3));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.activator.activate(leadId)).isFalse();
        assertThat(change(leadId).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE)).isEmpty();
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
    }

    @Test
    void 生效那一刻约束已经不成立的不生效_两条都留在待生效_恢复以后下一轮生效() {
        raisePriceKTo20();
        ChangeView view = submitPair(pairAt("12", "12", kit.now().plusDays(3), 0));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();
        kit.as(SUPER, () -> kit.service.approve(leadId, "同意"));
        // 模拟复核以后 N_min 生效的值成了 10（正常的流程里进不来，这里直接写生效表）
        kit.effective.platform().put(new EffectiveContent(PlatformParams.CHANGE_TYPE, N_MIN, 1, "10", kit.now(), 0L),
                kit.now());
        kit.clock.advance(Duration.ofDays(3));
        kit.audit.clear();
        kit.events.clear();

        assertThat(kit.activator.activateDue()).isZero();
        assertThat(change(leadId).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(change(companionId).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(5);
        assertThat(kit.events).isEmpty();
        // 这次没生效成也留了痕，原因是约束冲突
        assertThat(kit.audit.rows()).filteredOn(row -> row.outcome() == AuditOutcome.FAILURE)
                .isNotEmpty()
                .allSatisfy(row -> assertThat(row.errorCode()).isEqualTo(ParamErrorCode.CONSTRAINT_CONFLICT.code()));

        // 还可以在生效前撤销；这里让约束恢复，下一轮就生效了
        kit.effective.platform().put(new EffectiveContent(PlatformParams.CHANGE_TYPE, N_MIN, 2, "20", kit.now(), 0L),
                kit.now());
        assertThat(kit.activator.activateDue()).isEqualTo(2);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(12);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(12);
    }

    @Test
    void 留痕写不进去_这一轮不生效_下一轮两条一起生效() {
        ChangeView view = submitPair(pairAt("8", "8", kit.now().plusDays(1), 0));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));
        kit.clock.advance(Duration.ofDays(1));

        kit.audit.failWrites(true);
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(change(view.change().changeId()).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE)).isEmpty();

        kit.audit.failWrites(false);
        assertThat(kit.activator.activateDue()).isEqualTo(2);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(8);
    }

    // ---------------------------------------------------------------- 生效以后：版本、读参数的一方

    @Test
    void 生效以后和两条单项变更先后生效的结果一样_读参数的一方两项都读到新值() {
        // 一边：两条单项变更，先最小回补批量、再 k
        ParamTestKit single = new ParamTestKit();
        ChangeView batchFirst = single.as(AUDITOR, () -> single.service.submit(single.platformNow(BATCH, "9")));
        single.as(SUPER, () -> single.service.approve(batchFirst.change().changeId(), "同意"));
        ChangeView kSecond = single.as(AUDITOR, () -> single.service.submit(single.platformNow(K, "8")));
        single.as(SUPER, () -> single.service.approve(kSecond.change().changeId(), "同意"));

        // 另一边：一张变更单
        ChangeView view = submitPair(pairNow("8", "9"));
        kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意"));

        ParamSnapshot expected = ParamSnapshots.build(single.effective.platform().findAll(PlatformParams.CHANGE_TYPE),
                single.now());
        ParamSnapshot actual = ParamSnapshots.build(kit.effective.platform().findAll(PlatformParams.CHANGE_TYPE),
                kit.now());
        for (ParamDefinition definition : PlatformParams.all()) {
            assertThat(actual.get(definition).value()).as(definition.code())
                    .isEqualTo(expected.get(definition).value());
            assertThat(actual.get(definition).versionNo()).as(definition.code())
                    .isEqualTo(expected.get(definition).versionNo());
            assertThat(actual.get(definition).usingDefault()).as(definition.code())
                    .isEqualTo(expected.get(definition).usingDefault());
        }
        assertThat(actual.unreadableCodes()).isEmpty();
        assertThat(actual.intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(actual.intValue(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(9);

        // 带缓存的读法：过了有效期读到的两项都是新值
        CachedParamReader reader = new CachedParamReader(kit.effective.platform(), kit.paramClock,
                Duration.ofSeconds(5), System::nanoTime);
        assertThat(reader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(reader.snapshot().intValue(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(9);
    }

    @Test
    void 各自留一个版本_原来生效的版本被取代_版本历史里看得出来自同一张变更单() {
        // 最小回补批量先有一个单项变更生效的版本 1（6）
        ChangeView first = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "6")));
        kit.as(SUPER, () -> kit.service.approve(first.change().changeId(), "同意"));

        kit.clock.advance(Duration.ofHours(1));
        ChangeView view = submitPair(pairNow("7", "8"));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();
        kit.as(SUPER, () -> kit.service.approve(leadId, "同意"));

        // k 是版本 1，最小回补批量是版本 2；原来的版本 1 被这张变更单里的那一条取代
        assertThat(change(leadId).versionNo()).isEqualTo(1);
        assertThat(change(companionId).versionNo()).isEqualTo(2);
        ParamChange old = change(first.change().changeId());
        assertThat(old.status()).isEqualTo(ParamChangeStatus.SUPERSEDED);
        assertThat(old.supersededBy()).isEqualTo(companionId);
        assertThat(old.supersededAt()).isEqualTo(kit.now());

        List<VersionView> kVersions = kit.as(OPERATOR, () -> kit.service.versions(PlatformParams.CHANGE_TYPE, K));
        assertThat(kVersions).hasSize(1);
        assertThat(kVersions.get(0).change().changeId()).isEqualTo(leadId);
        assertThat(kVersions.get(0).pair().pairId()).isEqualTo(leadId);
        assertThat(kVersions.get(0).pair().pairNo()).isEqualTo(change(leadId).changeNo());
        assertThat(kVersions.get(0).pair().lead()).isTrue();
        assertThat(kVersions.get(0).pair().partner().changeId()).isEqualTo(companionId);
        assertThat(kVersions.get(0).pair().partner().versionNo()).isEqualTo(2);

        List<VersionView> batchVersions = kit.as(OPERATOR,
                () -> kit.service.versions(PlatformParams.CHANGE_TYPE, BATCH));
        assertThat(batchVersions).extracting(version -> version.change().versionNo()).containsExactly(2, 1);
        assertThat(batchVersions.get(0).pair().pairId()).isEqualTo(leadId);
        assertThat(batchVersions.get(0).pair().lead()).isFalse();
        assertThat(batchVersions.get(0).pair().partner().objectKey()).isEqualTo(K);
        // 单项变更生效的版本没有变更单
        assertThat(batchVersions.get(1).pair()).isNull();
    }

    @Test
    void 之后再提交单项变更_取代的是变更单里对应的那一条_另一条不动() {
        ChangeView view = submitPair(pairNow("7", "8"));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();
        kit.as(SUPER, () -> kit.service.approve(leadId, "同意"));

        ChangeView next = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "9")));
        assertThat(next.pair()).isNull();
        kit.as(SUPER, () -> kit.service.approve(next.change().changeId(), "同意"));

        assertThat(change(companionId).status()).isEqualTo(ParamChangeStatus.SUPERSEDED);
        assertThat(change(leadId).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(change(next.change().changeId()).versionNo()).isEqualTo(2);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(7);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(9);
    }

    // ---------------------------------------------------------------- 查询

    @Test
    void 参数列表和变更记录里_两条都带着变更单的信息() {
        ChangeView view = submitPair(pairNow("8", "8"));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();

        ParamViews.ParamListView params = kit.as(SUPER, () -> kit.service.params(null));
        ParamViews.ParamItemView k = params.items().stream()
                .filter(item -> item.definition().code().equals(K)).findFirst().orElseThrow();
        ParamViews.ParamItemView batch = params.items().stream()
                .filter(item -> item.definition().code().equals(BATCH)).findFirst().orElseThrow();
        assertThat(k.inFlight().change().changeId()).isEqualTo(leadId);
        assertThat(k.inFlight().pair().partner().changeId()).isEqualTo(companionId);
        assertThat(k.inFlight().canApprove()).isTrue();
        assertThat(batch.inFlight().change().changeId()).isEqualTo(companionId);
        assertThat(batch.inFlight().pair().pairId()).isEqualTo(leadId);
        assertThat(batch.inFlight().pair().lead()).isFalse();

        // 待我复核：两条都在；提交人自己看不到
        List<ChangeView> toReview = kit.as(SUPER, () -> kit.service.list(ParamChangeService.Scope.TO_REVIEW, null,
                null, null, null, 20)).items();
        assertThat(toReview).extracting(item -> item.change().changeId()).containsExactly(companionId, leadId);
        assertThat(toReview).allSatisfy(item -> assertThat(item.pair().pairNo()).isEqualTo("CHG-20261123-01"));
        assertThat(kit.as(AUDITOR, () -> kit.service.list(ParamChangeService.Scope.TO_REVIEW, null, null, null,
                null, 20)).items()).isEmpty();

        ChangeView one = kit.as(OPERATOR, () -> kit.service.get(companionId));
        assertThat(one.pair().partner().changeId()).isEqualTo(leadId);
        assertThat(one.canApprove()).isFalse();
    }
}
