package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.QUALITY;
import static com.sdp.params.ParamTestKit.SUPER;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamNotice;
import org.junit.jupiter.api.Test;

/**
 * 参数变更的两种通知（PRD 08 第 8.3 节“参数变更待复核”、第 8.2 节“披露参数将调整”）什么时候记下来、什么时候发、
 * 什么时候作废，以及没发成的会不会再发。
 */
class ParamNoticeTest {

    /** 拿“把 k 调大”当例子的用例很多：最小回补批量先放到 10，给 k 留出余地（见 withBackfillBatchHeadroom 的说明）。 */
    private final ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();

    /** 安全审计员提交一条收紧 k 的变更（5 → 6），两天后生效。k 是披露参数，复核通过后要公告。 */
    private long submittedDisclosure() {
        return kit.as(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusDays(2), 0)))
                .change().changeId();
    }

    /** 运营提交一条规则型变更，复核通过后即生效。这种变更不公告。 */
    private long submittedRule() {
        return kit.as(OPERATOR, () -> kit.service.submit(kit.gateRule("{\"open\":true}"))).change().changeId();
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

    // ---------------------------------------------------------------- 生效前公告

    @Test
    void 披露参数复核通过_记下生效前公告_不在复核的请求里发_由定时任务发一次() {
        long id = submittedDisclosure();
        kit.notices.clear();
        kit.clock.set(kit.now().plusHours(26));
        kit.as(SUPER, () -> kit.service.approve(id, null));

        // 复核的请求里不发：要一家一家通知全部下游企业
        assertThat(kit.notices).isEmpty();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);

        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).hasSize(1);
        ParamNotice notice = kit.notices.get(0);
        assertThat(notice.kind()).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(notice.changeId()).isEqualTo(id);
        assertThat(notice.effectiveAt()).isEqualTo(ParamTestKit.START.plusDays(2));
        // 发生日期是复核通过的那天，不是提交的那天
        assertThat(notice.raisedOn()).isEqualTo(ParamTestKit.START.plusHours(26).toLocalDate());
        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
    }

    @Test
    void 待复核通知还没发出去就复核通过了_只发公告_不再发待复核() {
        kit.noticeHandlerFails = true;
        long id = submittedDisclosure();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.noticeHandlerFails = false;

        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.ANNOUNCEMENT);
    }

    @Test
    void 不公告的变更复核通过_没有通知要发() {
        kit.noticeHandlerFails = true;
        long id = submittedRule();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.noticeHandlerFails = false;

        // 没发出去的待复核通知随着复核通过作废，规则型变更不公告
        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
    }

    @Test
    void 公告还没发出去就在生效前撤销了_作废不再发() {
        long id = submittedDisclosure();
        kit.notices.clear();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        kit.as(AUDITOR, () -> kit.service.cancel(id, "参数取值还要再议"));

        assertThat(pending(id)).isNull();
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(kit.notices).isEmpty();
    }

    @Test
    void 公告发到一半出错_标记还在_下一轮从头再发_到了生效时间也不耽误生效() {
        long id = submittedDisclosure();
        kit.notices.clear();
        kit.as(SUPER, () -> kit.service.approve(id, null));

        kit.noticeHandlerFails = true;
        assertThat(kit.noticeDispatcher.dispatchPending()).isZero();
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);

        // 公告一直没发成，变更到时间照样生效；生效以后公告还会补发
        kit.clock.set(kit.now().plusDays(3));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(kit.changes.find(id).orElseThrow().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(pending(id)).isEqualTo(ParamNotice.Kind.ANNOUNCEMENT);

        kit.noticeHandlerFails = false;
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(pending(id)).isNull();
    }

    @Test
    void 一条通知发不成_不耽误别的通知() {
        long first = submittedDisclosure();
        kit.as(SUPER, () -> kit.service.approve(first, null));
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
}
