package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.params.ParamViews.ChangeView;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/**
 * 提前公告的规则（需求文档 21.17 至 21.20，业务方 2026-12-01 确认）：收紧类默认提前 7 天公告，可以关闭、关闭必须填原因；
 * 放宽类至少提前 7 天、不能关闭；天数 1 到 60，没有“填 0 当作不公告”的填法；公告到“生效时间减提前天数”那天才发，
 * 复核拖过了那一天的不能通过，公告期不缩短、生效时间不顺延。通知怎么发在 ParamNoticeTest。
 */
class ParamAnnounceTest {

    private static final String K = "disclosure.k";
    private static final String REASON = "测试用的变更原因";

    /** 最小回补批量先放到 10，给“把 k 调大”留出余地。 */
    private final ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();

    private SubmitCommand command(String code, String value, EffectiveMode mode, LocalDateTime effectiveAt,
            Integer days, String offReason, Boolean off) {
        return new SubmitCommand(PlatformParams.CHANGE_TYPE, code, value, REASON, mode, effectiveAt, days, offReason,
                off);
    }

    private ChangeView submit(SubmitCommand command) {
        return kit.as(AUDITOR, () -> kit.service.submit(command));
    }

    private BizException rejected(SubmitCommand command, ErrorCode code) {
        return kit.rejected(AUDITOR, () -> kit.service.submit(command), code);
    }

    // ---------------------------------------------------------------- 收紧类

    @Test
    void 收紧类_什么都不填默认提前七天_要指定生效时间_并且在七天以后() {
        assertThat(PlatformParams.TIGHTEN_ANNOUNCE_DEFAULT_DAYS).isEqualTo(7);
        assertThat(rejected(command(K, "6", EffectiveMode.ON_APPROVAL, null, null, null, null),
                ParamErrorCode.EFFECTIVE_TIME_INVALID).getMessage()).isEqualTo("要提前公告的变更须指定生效时间");
        assertThat(rejected(command(K, "6", EffectiveMode.AT_TIME, kit.now().plusDays(7).minusSeconds(1), null, null,
                null), ParamErrorCode.EFFECTIVE_TIME_INVALID).getMessage()).isEqualTo("生效时间要在 7 天的公告期之后");

        ParamChange change = submit(command(K, "6", EffectiveMode.AT_TIME, kit.now().plusDays(9), null, null, null))
                .change();
        assertThat(change.direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(change.announceDays()).isEqualTo(7);
        assertThat(change.announceOff()).isFalse();
        assertThat(change.announceOffReason()).isNull();
        // 公告的发出日：生效时间减提前天数
        assertThat(change.announceAt()).isEqualTo(kit.now().plusDays(2));
    }

    @Test
    void 收紧类_关闭开关明说是不关闭_和不填一样() {
        ParamChange change = submit(command(K, "6", EffectiveMode.AT_TIME, kit.now().plusDays(7), null, null, false))
                .change();
        assertThat(change.announceDays()).isEqualTo(7);
        assertThat(change.announceOff()).isFalse();
    }

    @Test
    void 天数可以改_一到六十_范围以外不收_填零不是关闭的填法() {
        assertThat(PlatformParams.ANNOUNCE_MIN_DAYS).isEqualTo(1);
        assertThat(PlatformParams.ANNOUNCE_MAX_DAYS).isEqualTo(60);
        ParamChange one = submit(command(K, "6", EffectiveMode.AT_TIME, kit.now().plusDays(1), 1, null, null))
                .change();
        assertThat(one.announceDays()).isEqualTo(1);
        assertThat(one.announceAt()).isEqualTo(kit.now());
        ParamChange sixty = submit(command("disclosure.nMin", "25", EffectiveMode.AT_TIME, kit.now().plusDays(90),
                60, null, null)).change();
        assertThat(sixty.announceDays()).isEqualTo(60);
        assertThat(sixty.announceAt()).isEqualTo(kit.now().plusDays(30));

        String dominance = "disclosure.dominance1";
        rejected(command(dominance, "45", EffectiveMode.AT_TIME, kit.now().plusDays(90), 61, null, null),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        rejected(command(dominance, "45", EffectiveMode.AT_TIME, kit.now().plusDays(90), -1, null, null),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(rejected(command(dominance, "45", EffectiveMode.AT_TIME, kit.now().plusDays(90), 0, null, null),
                CommonErrorCode.INVALID_FIELD_FORMAT).getMessage())
                .isEqualTo("提前公告的天数要在 1 到 60 之间；不提前公告的要关闭提前公告并填写原因，不是把天数填成 0");
        // 填了天数，生效时间要在公告期之后
        assertThat(rejected(command(dominance, "45", EffectiveMode.AT_TIME, kit.now().plusDays(2), 3, null, null),
                ParamErrorCode.EFFECTIVE_TIME_INVALID).getMessage()).isEqualTo("生效时间要在 3 天的公告期之后");
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, dominance)).isEmpty();
    }

    @Test
    void 收紧类可以关闭提前公告_关闭必须填原因_原因记在变更单上_这时候可以复核通过后即生效() {
        assertThat(ParamErrorCode.ANNOUNCE_OFF_REASON_REQUIRED.code()).isEqualTo(2533);
        assertThat(ParamErrorCode.ANNOUNCE_OFF_REASON_REQUIRED.httpStatus()).isEqualTo(400);
        assertThat(rejected(command(K, "6", EffectiveMode.ON_APPROVAL, null, null, null, true),
                ParamErrorCode.ANNOUNCE_OFF_REASON_REQUIRED).getMessage()).isEqualTo("关闭提前公告要填写原因");
        rejected(command(K, "6", EffectiveMode.ON_APPROVAL, null, null, "  ", true),
                ParamErrorCode.ANNOUNCE_OFF_REASON_REQUIRED);
        rejected(command(K, "6", EffectiveMode.ON_APPROVAL, null, null, "因".repeat(ParamChangeService.MAX_TEXT + 1),
                true), CommonErrorCode.INVALID_FIELD_FORMAT);
        // 关了公告又填天数、没关公告却填了关闭的原因：两样对不上，不猜
        assertThat(rejected(command(K, "6", EffectiveMode.AT_TIME, kit.now().plusDays(9), 3, "按监管要求", true),
                CommonErrorCode.INVALID_FIELD_FORMAT).getMessage()).isEqualTo("关闭了提前公告，公告天数不用填");
        assertThat(rejected(command(K, "6", EffectiveMode.AT_TIME, kit.now().plusDays(9), null, "按监管要求", null),
                CommonErrorCode.INVALID_FIELD_FORMAT).getMessage()).isEqualTo("提前公告没有关闭，关闭公告的原因不用填");
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, K)).isEmpty();
        assertThat(kit.audit.rows()).isEmpty();

        ChangeView view = submit(command(K, "6", EffectiveMode.ON_APPROVAL, null, null, "  按监管要求尽快收紧  ", true));
        ParamChange change = view.change();
        assertThat(change.announceDays()).isZero();
        assertThat(change.announceOff()).isTrue();
        assertThat(change.announceOffReason()).isEqualTo("按监管要求尽快收紧");
        assertThat(change.announceAt()).isNull();
        assertThat(view.announceAt()).isNull();
        assertThat(view.announced()).isFalse();
        // 关闭公告和原因写进了留痕
        assertThat(kit.audit.rows().get(1).event().after().asMap())
                .containsEntry(ParamAudit.ANNOUNCE_OFF, "是")
                .containsEntry(ParamAudit.ANNOUNCE_OFF_REASON, "按监管要求尽快收紧");
    }

    // ---------------------------------------------------------------- 放宽类

    @Test
    void 放宽类_不能关闭公告_至少提前七天_不填取七天_可以多留几天() {
        assertThat(PlatformParams.LOOSEN_ANNOUNCE_MIN_DAYS).isEqualTo(7);
        assertThat(rejected(command(K, "4", EffectiveMode.AT_TIME, kit.now().plusDays(30), null, "想快一点", true),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT).getMessage())
                .isEqualTo("只有收紧类的变更可以关闭提前公告，这条变更至少要提前 7 天公告");
        assertThat(rejected(command(K, "4", EffectiveMode.AT_TIME, kit.now().plusDays(30), 6, null, null),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT).getMessage()).isEqualTo("这条变更至少要提前 7 天公告");
        rejected(command(K, "4", EffectiveMode.ON_APPROVAL, null, null, null, null),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);

        ParamChange change = submit(command(K, "4", EffectiveMode.AT_TIME, kit.now().plusDays(30), 10, null, null))
                .change();
        assertThat(change.direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(change.announceDays()).isEqualTo(10);
        assertThat(change.announceAt()).isEqualTo(kit.now().plusDays(20));
        assertThat(submit(command("disclosure.nMin", "15", EffectiveMode.AT_TIME, kit.now().plusDays(7), null, null,
                null)).change().announceDays()).isEqualTo(7);
    }

    @Test
    void 说不清方向的披露变更按放宽类_不能关闭公告() {
        rejected(command("disclosure.contributorBands", "5,10,30,50", EffectiveMode.AT_TIME, kit.now().plusDays(30),
                null, "想快一点", true), ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);
        ParamChange change = submit(command("disclosure.contributorBands", "5,10,30,50", EffectiveMode.AT_TIME,
                kit.now().plusDays(7), null, null, null)).change();
        assertThat(change.direction()).isEqualTo(ChangeDirection.ADJUST);
        assertThat(change.announceDays()).isEqualTo(7);
    }

    // ---------------------------------------------------------------- 不用公告的参数

    @Test
    void 不用公告的参数_天数_关闭开关_关闭原因都不用填_填了不收() {
        String code = "compliance.timelinessThreshold";
        LocalDateTime at = kit.now().plusDays(10);
        assertThat(kit.rejected(OPERATOR, () -> kit.service.submit(command(code, "75", EffectiveMode.AT_TIME, at, 5,
                null, null)), CommonErrorCode.INVALID_FIELD_FORMAT).getMessage())
                .isEqualTo("这项变更不需要提前公告，公告天数不用填");
        assertThat(kit.rejected(OPERATOR, () -> kit.service.submit(command(code, "75", EffectiveMode.AT_TIME, at,
                null, "原因", true)), CommonErrorCode.INVALID_FIELD_FORMAT).getMessage())
                .isEqualTo("这项变更不需要提前公告，没有公告可以关闭");
        assertThat(kit.rejected(OPERATOR, () -> kit.service.submit(command(code, "75", EffectiveMode.AT_TIME, at,
                null, "原因", null)), CommonErrorCode.INVALID_FIELD_FORMAT).getMessage())
                .isEqualTo("这项变更不需要提前公告，关闭公告的原因不用填");

        ParamChange change = kit.as(OPERATOR, () -> kit.service.submit(command(code, "75", EffectiveMode.AT_TIME, at,
                null, null, false))).change();
        assertThat(change.announceDays()).isZero();
        assertThat(change.announceOff()).isFalse();
        assertThat(change.announceAt()).isNull();
    }

    // ---------------------------------------------------------------- 复核和公告期

    @Test
    void 复核拖过了公告发出日的不能通过_公告期不缩短_生效时间不顺延_只能驳回或撤回重提() {
        LocalDateTime effectiveAt = kit.now().plusDays(10);
        long id = submit(command(K, "6", EffectiveMode.AT_TIME, effectiveAt, null, null, null)).change().changeId();
        LocalDateTime announceAt = effectiveAt.minusDays(7);

        kit.clock.set(announceAt.plusSeconds(1));
        assertThat(kit.rejected(SUPER, () -> kit.service.approve(id, "同意"),
                ParamErrorCode.EFFECTIVE_TIME_TOO_CLOSE).errorCode().code()).isEqualTo(3534);
        ParamChange change = kit.changes.find(id).orElseThrow();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(change.effectiveAt()).isEqualTo(effectiveAt);
        assertThat(change.announceDays()).isEqualTo(7);
        // 撤回以后可以重新提交一条生效时间更晚的
        kit.as(AUDITOR, () -> kit.service.withdraw(id));
        assertThat(submit(command(K, "6", EffectiveMode.AT_TIME, kit.now().plusDays(7), null, null, null)).change()
                .status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 正好在公告发出日复核通过的可以_公告当轮就发() {
        LocalDateTime effectiveAt = kit.now().plusDays(10);
        long id = submit(command(K, "6", EffectiveMode.AT_TIME, effectiveAt, null, null, null)).change().changeId();
        kit.clock.set(effectiveAt.minusDays(7));

        assertThat(kit.as(SUPER, () -> kit.service.approve(id, "同意")).change().status())
                .isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        kit.notices.clear();
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
    }

    @Test
    void 关闭了公告的_生效时间以前都可以复核通过_过了生效时间的不能通过() {
        long id = submit(command(K, "6", EffectiveMode.AT_TIME, kit.now().plusDays(2), null, "按监管要求", true))
                .change().changeId();
        kit.clock.set(ParamTestKit.START.plusDays(2));
        kit.rejected(SUPER, () -> kit.service.approve(id, "同意"), ParamErrorCode.EFFECTIVE_TIME_TOO_CLOSE);
        kit.clock.set(ParamTestKit.START.plusDays(2).minusSeconds(1));
        assertThat(kit.as(SUPER, () -> kit.service.approve(id, "同意")).change().status())
                .isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
    }

    // ---------------------------------------------------------------- 页面上看公告排在哪天、发没发

    @Test
    void 页面上看得出公告排在哪天_发出以前是没发_发出以后有发出时间() {
        LocalDateTime effectiveAt = kit.now().plusDays(10);
        long id = submit(command(K, "6", EffectiveMode.AT_TIME, effectiveAt, null, null, null)).change().changeId();
        kit.as(SUPER, () -> kit.service.approve(id, "同意"));

        ChangeView waiting = kit.as(AUDITOR, () -> kit.service.get(id));
        assertThat(waiting.announceAt()).isEqualTo(effectiveAt.minusDays(7));
        assertThat(waiting.announced()).isFalse();
        assertThat(waiting.announcedAt()).isNull();

        kit.clock.set(effectiveAt.minusDays(7).plusMinutes(2));
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        ChangeView sent = kit.as(AUDITOR, () -> kit.service.get(id));
        assertThat(sent.announceAt()).isEqualTo(effectiveAt.minusDays(7));
        assertThat(sent.announced()).isTrue();
        assertThat(sent.announcedAt()).isEqualTo(kit.now());
    }

    @Test
    void 老数据没有记公告发出日的_按生效时间减提前天数现算() {
        ParamChange template = submit(command(K, "4", EffectiveMode.AT_TIME, kit.now().plusDays(30), 10, null, null))
                .change();
        kit.changes.insert(template.toBuilder().changeId(9001L).changeNo("CHG-20261123-90")
                .objectKey("disclosure.nMin").announceAt(null).build(), null);

        ChangeView view = kit.as(AUDITOR, () -> kit.service.get(9001L));
        assertThat(view.change().announceAt()).isNull();
        assertThat(view.announceAt()).isEqualTo(kit.now().plusDays(20));
    }
}
