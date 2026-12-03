package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.QUALITY;
import static com.sdp.params.ParamTestKit.SUPER;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.common.params.event.ParamNotice;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/**
 * 参数变更的几种通知什么时候记下来、什么时候发、什么时候作废，以及没发成的会不会再发：
 * PRD 08 第 8.3 节“参数变更待复核”（提交待复核、撤销申请待复核两种情形），第 8.2 节“披露参数将调整”（生效前公告，
 * 到“生效时间减提前天数”那天才发）、“披露参数已调整（未提前公告）”（关闭了公告的在生效时发）、
 * “披露参数调整公告作废”（发过公告的变更在生效前撤销）。
 */
class ParamNoticeTest {

    /** 拿“把 k 调大”当例子的用例很多：最小回补批量先放到 10，给 k 留出余地（见 withBackfillBatchHeadroom 的说明）。 */
    private final ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();

    /** 安全审计员提交一条收紧 k 的变更（5 → 6），两天后生效，关闭了提前公告（测试工具替它填了原因）。 */
    private long submittedDisclosure() {
        return kit.as(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusDays(2), 0)))
                .change().changeId();
    }

    /** 运营提交一条规则型变更，复核通过后即生效。这种变更不公告。 */
    private long submittedRule() {
        return kit.as(OPERATOR, () -> kit.service.submit(kit.gateRule("{\"open\":true}"))).change().changeId();
    }

    /**
     * 安全审计员提交一条收紧 k 的变更（5 → 6），10 天后生效，公告的天数不填：默认提前 7 天，公告在第 3 天发。
     */
    private long submittedAnnouncing() {
        return kit.as(AUDITOR, () -> kit.service.submit(new SubmitCommand(PlatformParams.CHANGE_TYPE,
                "disclosure.k", "6", "测试用的变更原因", EffectiveMode.AT_TIME, kit.now().plusDays(10), null)))
                .change().changeId();
    }

    private static final LocalDateTime ANNOUNCE_AT = ParamTestKit.START.plusDays(3);
    private static final LocalDateTime EFFECTIVE_AT = ParamTestKit.START.plusDays(10);

    private ParamChange change(long changeId) {
        return kit.changes.find(changeId).orElseThrow();
    }

    private ParamNotice.Kind pending(long changeId) {
        return kit.changes.noticePending(changeId).orElse(null);
    }

    // ---------------------------------------------------------------- 待复核

    @Test
    void 提交须复核的变更_当场发一条待复核通知_发完标记清掉() {
        long id = submittedDisclosure();

        assertThat(kit.notices).hasSize(1);
        ParamNotice notice = kit.notices.get(0);
        assertThat(notice.kind()).isEqualTo(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(notice.changeId()).isEqualTo(id);
        assertThat(notice.changeNo()).isEqualTo(kit.changes.find(id).orElseThrow().changeNo());
        assertThat(notice.paramType()).isEqualTo(PlatformParams.CHANGE_TYPE);
        assertThat(notice.objectKey()).isEqualTo("disclosure.k");
        assertThat(notice.raisedOn()).isEqualTo(ParamTestKit.START.toLocalDate());
        assertThat(pending(id)).isNull();
        // 定时任务再跑也没有可发的
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).hasSize(1);
    }

    @Test
    void 待复核通知当场没发成_提交照样成功_标记还在_定时任务补发一次() {
        kit.noticeHandlerFails = true;
        long id = submittedDisclosure();

        assertThat(kit.changes.find(id).orElseThrow().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(kit.notices).isEmpty();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.REVIEW_PENDING);
        // 接收方还在出错：这一轮一条也没发完，标记还在
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.REVIEW_PENDING);

        kit.noticeHandlerFails = false;
        // 隔了一天才补发：发生日期还是提交的那天，通知组件才认得出是同一件事
        kit.clock.set(kit.now().plusDays(1));
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).hasSize(1);
        assertThat(kit.notices.get(0).kind()).isEqualTo(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(kit.notices.get(0).raisedOn()).isEqualTo(ParamTestKit.START.toLocalDate());
        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
    }

    @Test
    void 待复核通知还没发出去就驳回或撤回了_作废不再发() {
        kit.noticeHandlerFails = true;
        long rejected = submittedDisclosure();
        long withdrawn = submittedRule();
        kit.as(SUPER, () -> kit.service.reject(rejected, "依据不足"));
        kit.as(OPERATOR, () -> kit.service.withdraw(withdrawn));

        assertThat(pending(rejected)).isNull();
        assertThat(pending(withdrawn)).isNull();
        kit.noticeHandlerFails = false;
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
    }

    @Test
    void 不须复核的参数_没有待复核通知() {
        long id = kit.as(QUALITY, () -> kit.service.submit(kit.platformNow("ingest.batchMaxRows", "2000"))).change()
                .changeId();

        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
    }

    // ---------------------------------------------------------------- 生效前公告：到发出日才发

    @Test
    void 披露参数复核通过_公告排上_没到发出日不发_到了发出日由定时任务发一次_记下发出时间() {
        long id = submittedAnnouncing();
        kit.notices.clear();
        kit.clock.set(kit.now().plusHours(26));
        kit.as(SUPER, () -> kit.service.approve(id, null));

        // 复核的请求里不发；发出日是生效时间减 7 天
        assertThat(kit.notices).isEmpty();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(kit.eventTypes()).endsWith(ParamChangeEventType.APPROVED, ParamChangeEventType.ANNOUNCED);
        assertThat(change(id).announceDays()).isEqualTo(7);
        assertThat(change(id).announceAt()).isEqualTo(ANNOUNCE_AT);
        assertThat(change(id).announcedAt()).isNull();

        // 没到发出日：定时任务不发
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        kit.clock.set(ANNOUNCE_AT.minusSeconds(1));
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
        assertThat(change(id).announceStartedAt()).isNull();

        kit.clock.set(ANNOUNCE_AT.plusMinutes(1));
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).hasSize(1);
        ParamNotice notice = kit.notices.get(0);
        assertThat(notice.kind()).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(notice.changeId()).isEqualTo(id);
        assertThat(notice.effectiveAt()).isEqualTo(EFFECTIVE_AT);
        // 发生的时刻是发出日，不是提交、复核的那天，也不随实际发出的时刻变
        assertThat(notice.raisedAt()).isEqualTo(ANNOUNCE_AT);
        assertThat(notice.raisedOn()).isEqualTo(ANNOUNCE_AT.toLocalDate());
        assertThat(pending(id)).isNull();
        assertThat(change(id).announceStartedAt()).isEqualTo(ANNOUNCE_AT.plusMinutes(1));
        assertThat(change(id).announcedAt()).isEqualTo(ANNOUNCE_AT.plusMinutes(1));
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();

        // 开着公告的变更生效时不再另发“已调整”的通知
        kit.clock.set(EFFECTIVE_AT);
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).hasSize(1);
    }

    @Test
    void 待复核通知还没发出去就复核通过了_只发公告_不再发待复核() {
        kit.noticeHandlerFails = true;
        long id = submittedAnnouncing();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.noticeHandlerFails = false;

        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        kit.clock.set(ANNOUNCE_AT);
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.ANNOUNCEMENT);
    }

    @Test
    void 不公告的变更复核通过_没有通知要发() {
        kit.noticeHandlerFails = true;
        long id = submittedRule();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.noticeHandlerFails = false;

        // 没发出去的待复核通知随着复核通过作废，规则型变更不公告，生效时也不通知下游
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
    }

    @Test
    void 公告还没到发出日就撤销了_排着的公告作废_不通知下游() {
        long id = submittedAnnouncing();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.clock.set(ParamTestKit.START.plusDays(1));
        kit.cancelFully(AUDITOR, SUPER, id, "参数取值还要再议");
        kit.notices.clear();

        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(pending(id)).isNull();
        kit.clock.set(EFFECTIVE_AT.plusDays(5));
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
        assertThat(change(id).announcedAt()).isNull();
    }

    @Test
    void 公告发出以后撤销_给下游发一条公告作废_说明原公告说的是哪一项_只发一次() {
        long id = submittedAnnouncing();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.clock.set(ANNOUNCE_AT);
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        kit.clock.set(ANNOUNCE_AT.plusDays(2));
        kit.as(AUDITOR, () -> kit.service.cancel(id, "参数取值还要再议"));
        // 只是申请了撤销：变更还会生效，不发作废
        assertThat(pending(id)).isNull();
        kit.notices.clear();

        kit.clock.set(ANNOUNCE_AT.plusDays(3));
        kit.as(SUPER, () -> kit.service.approveCancel(id, null));
        // 复核撤销的请求里不发：要一家一家通知全部下游企业
        assertThat(kit.notices).isEmpty();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.ANNOUNCE_VOID);

        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).hasSize(1);
        ParamNotice notice = kit.notices.get(0);
        assertThat(notice.kind()).isEqualTo(ParamNotice.Kind.ANNOUNCE_VOID);
        assertThat(notice.changeId()).isEqualTo(id);
        assertThat(notice.objectName()).isEqualTo("单元格最小贡献企业数");
        assertThat(notice.effectiveAt()).isEqualTo(EFFECTIVE_AT);
        assertThat(notice.raisedAt()).isEqualTo(ANNOUNCE_AT.plusDays(3));
        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        // 公告发出的时间还在：页面上看得出发过公告
        assertThat(change(id).announcedAt()).isEqualTo(ANNOUNCE_AT);
    }

    @Test
    void 撤销被驳回_不发作废_变更照常生效() {
        long id = submittedAnnouncing();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.clock.set(ANNOUNCE_AT);
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        kit.as(AUDITOR, () -> kit.service.cancel(id, "参数取值还要再议"));
        kit.as(SUPER, () -> kit.service.rejectCancel(id, "依据不足，照常生效"));
        kit.notices.clear();

        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        kit.clock.set(EFFECTIVE_AT);
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
    }

    @Test
    void 公告发到一半出错_标记还在_下一轮再发_这时候撤销按发过公告算() {
        long id = submittedAnnouncing();
        kit.notices.clear();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.clock.set(ANNOUNCE_AT);

        kit.noticeHandlerFails = true;
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);
        // 开始发了：可能已经有企业收到，按发过算；发完的时间还没有
        assertThat(change(id).announceStartedAt()).isEqualTo(ANNOUNCE_AT);
        assertThat(change(id).announcedAt()).isNull();

        // 这时候撤销：公告不再补发，改发作废
        kit.cancelFully(AUDITOR, SUPER, id, "参数取值还要再议");
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.ANNOUNCE_VOID);
        kit.noticeHandlerFails = false;
        kit.notices.clear();
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.ANNOUNCE_VOID);
    }

    @Test
    void 公告一直没发成_到了生效时间照样生效_生效以后补发公告_不另发已调整() {
        long id = submittedAnnouncing();
        kit.notices.clear();
        kit.as(SUPER, () -> kit.service.approve(id, null));

        kit.noticeHandlerFails = true;
        kit.clock.set(ANNOUNCE_AT);
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);

        kit.clock.set(EFFECTIVE_AT);
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);

        kit.noticeHandlerFails = false;
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
    }

    @Test
    void 一条通知发不成_不耽误别的通知() {
        long first = submittedAnnouncing();
        kit.as(SUPER, () -> kit.service.approve(first, null));
        kit.clock.set(ANNOUNCE_AT);
        kit.notices.clear();
        ParamNoticeDispatcher picky = new ParamNoticeDispatcher(kit.changes, notice -> {
            if (notice.kind() == ParamNotice.Kind.ANNOUNCEMENT) {
                throw new IllegalStateException("公告发不出去（测试里故意的）");
            }
            kit.notices.add(notice);
        }, kit.paramClock);
        kit.noticeHandlerFails = true;
        long second = submittedRule();

        assertThat(picky.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::changeId).containsExactly(second);
        assertThat(pending(first)).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(pending(second)).isNull();
    }

    // ---------------------------------------------------------------- 关闭了提前公告：生效时通知

    @Test
    void 关闭了提前公告的披露变更_复核通过不排公告_生效时给下游发一条已调整_只发一次() {
        long id = submittedDisclosure();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.notices.clear();

        assertThat(change(id).announceOff()).isTrue();
        assertThat(pending(id)).isNull();
        assertThat(kit.eventTypes()).doesNotContain(ParamChangeEventType.ANNOUNCED);
        kit.clock.set(ParamTestKit.START.plusDays(1));
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();

        kit.clock.set(ParamTestKit.START.plusDays(2).plusMinutes(3));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        // 生效任务里不发，只记下来
        assertThat(kit.notices).isEmpty();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.EFFECTIVE_NOTICE);

        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).hasSize(1);
        ParamNotice notice = kit.notices.get(0);
        assertThat(notice.kind()).isEqualTo(ParamNotice.Kind.EFFECTIVE_NOTICE);
        assertThat(notice.changeId()).isEqualTo(id);
        assertThat(notice.effectiveAt()).isEqualTo(ParamTestKit.START.plusDays(2));
        // 发生的时刻是实际生效的时刻
        assertThat(notice.raisedAt()).isEqualTo(ParamTestKit.START.plusDays(2).plusMinutes(3));
        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
    }

    @Test
    void 关闭了提前公告_复核通过后即生效的_复核那一刻生效_已调整的通知由定时任务发() {
        long id = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "6"))).change()
                .changeId();
        kit.notices.clear();
        kit.as(SUPER, () -> kit.service.approve(id, null));

        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(kit.notices).isEmpty();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.EFFECTIVE_NOTICE);
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.EFFECTIVE_NOTICE);
    }

    @Test
    void 关闭了提前公告的变更在生效前撤销_没有发过公告_什么都不通知下游() {
        long id = submittedDisclosure();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.cancelFully(AUDITOR, SUPER, id, "再议");
        kit.notices.clear();

        assertThat(pending(id)).isNull();
        kit.clock.set(kit.now().plusDays(5));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
    }

    @Test
    void 不公告的参数生效时不通知下游() {
        // 采集类参数不须复核、不公告
        long id = kit.as(QUALITY, () -> kit.service.submit(kit.platform("ingest.batchMaxRows", "2000",
                kit.now().plusDays(1), null))).change().changeId();
        kit.clock.set(kit.now().plusDays(1));
        assertThat(kit.activator.activateDue()).isEqualTo(1);

        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
    }

    // ---------------------------------------------------------------- 撤销申请待复核

    @Test
    void 申请撤销_当场通知复核人一次_驳回以后再申请再通知一次_两次的发生时刻不同() {
        long id = submittedDisclosure();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.notices.clear();

        kit.clock.set(ParamTestKit.START.plusHours(2));
        kit.as(AUDITOR, () -> kit.service.cancel(id, "参数取值还要再议"));
        assertThat(kit.notices).hasSize(1);
        ParamNotice first = kit.notices.get(0);
        assertThat(first.kind()).isEqualTo(ParamNotice.Kind.CANCEL_REVIEW_PENDING);
        assertThat(first.changeId()).isEqualTo(id);
        assertThat(first.objectName()).isEqualTo("单元格最小贡献企业数");
        assertThat(first.raisedAt()).isEqualTo(ParamTestKit.START.plusHours(2));
        assertThat(kit.changes.cancelNoticePending(id)).isFalse();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).hasSize(1);

        kit.as(SUPER, () -> kit.service.rejectCancel(id, "依据不足"));
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        kit.clock.set(ParamTestKit.START.plusHours(5));
        kit.as(AUDITOR, () -> kit.service.cancel(id, "补了依据再申请"));
        assertThat(kit.notices).hasSize(2);
        assertThat(kit.notices.get(1).kind()).isEqualTo(ParamNotice.Kind.CANCEL_REVIEW_PENDING);
        // 通知组件按发生的时刻分得出这是另一次申请
        assertThat(kit.notices.get(1).raisedAt()).isEqualTo(ParamTestKit.START.plusHours(5));
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
    }

    @Test
    void 撤销申请的通知当场没发成_申请照样成功_定时任务补发一次() {
        long id = submittedDisclosure();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.notices.clear();
        kit.noticeHandlerFails = true;
        kit.as(AUDITOR, () -> kit.service.cancel(id, "参数取值还要再议"));

        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        assertThat(kit.notices).isEmpty();
        assertThat(kit.changes.cancelNoticePending(id)).isTrue();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.changes.cancelNoticePending(id)).isTrue();

        kit.noticeHandlerFails = false;
        kit.clock.set(kit.now().plusHours(6));
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind)
                .containsExactly(ParamNotice.Kind.CANCEL_REVIEW_PENDING);
        // 补发时发生的时刻还是申请的那一刻
        assertThat(kit.notices.get(0).raisedAt()).isEqualTo(ParamTestKit.START);
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
    }

    @Test
    void 撤销申请的通知还没发出去_撤销已经复核完或者变更已经生效_不再发() {
        long reviewed = submittedDisclosure();
        kit.as(SUPER, () -> kit.service.approve(reviewed, null));
        kit.noticeHandlerFails = true;
        kit.as(AUDITOR, () -> kit.service.cancel(reviewed, "再议"));
        kit.as(SUPER, () -> kit.service.approveCancel(reviewed, null));

        long activated = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.nMin", "25", kit.now().plusDays(2), 0))).change().changeId();
        kit.as(SUPER, () -> kit.service.approve(activated, null));
        kit.as(AUDITOR, () -> kit.service.cancel(activated, "再议"));
        kit.clock.set(kit.now().plusDays(2));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(change(activated).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);

        kit.noticeHandlerFails = false;
        kit.notices.clear();
        // 只剩关闭了公告的那一条生效时要发的“已调整”
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.EFFECTIVE_NOTICE);
        assertThat(kit.notices.get(0).changeId()).isEqualTo(activated);
    }
}
