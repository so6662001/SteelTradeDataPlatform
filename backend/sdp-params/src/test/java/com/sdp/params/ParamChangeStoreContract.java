package com.sdp.params;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.params.ParamChangeStore.ChangeNoConflictException;
import com.sdp.params.ParamChangeStore.Filter;
import com.sdp.params.ParamChangeStore.InFlightConflictException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 变更单存取要守的规矩。内存里的实现和连真库的实现各跑一遍这同一套，保证两边一样：
 * 每个转换只有从它的原状态出发才改得动，别的状态一律改不动。
 */
public abstract class ParamChangeStoreContract {

    protected static final String TYPE = "PLATFORM_PARAM";
    protected static final Actor ALICE = new Actor(9510101L, "alice", "提交人甲");
    protected static final Actor BOB = new Actor(9510102L, "bob", "复核人乙");
    protected static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 23, 10, 0);

    private long nextId = 5000;

    /** 一个空的存取。 */
    protected abstract ParamChangeStore store();

    protected ParamChange draft(String objectKey, ParamChangeStatus status, LocalDateTime effectiveAt) {
        long id = ++nextId;
        return ParamChange.builder().changeId(id).changeNo("CHG-20261123-" + id).paramType(TYPE)
                .objectKey(objectKey).objectName("对象 " + objectKey).beforeValue("5").afterValue("6")
                .beforeLabel("5 家").afterLabel("6 家").direction(ChangeDirection.TIGHTEN).reason("原因")
                .effectiveMode(effectiveAt == null ? EffectiveMode.ON_APPROVAL : EffectiveMode.AT_TIME)
                .effectiveAt(effectiveAt).announceDays(0).reviewRequired(status == ParamChangeStatus.IN_REVIEW)
                .status(status).submitter(ALICE).submittedAt(T0).build();
    }

    /** 把一条变更摆到指定的状态上。 */
    protected ParamChange inStatus(ParamChangeStore store, String objectKey, ParamChangeStatus status) {
        ParamChange change = draft(objectKey, ParamChangeStatus.IN_REVIEW, T0.plusDays(1));
        store.insert(change);
        long id = change.changeId();
        switch (status) {
            case IN_REVIEW -> {
            }
            case PENDING_EFFECTIVE -> assertThat(store.approve(id, BOB, T0, null, T0.plusDays(1))).isTrue();
            case REJECTED -> assertThat(store.reject(id, BOB, T0, "不同意")).isTrue();
            case WITHDRAWN -> assertThat(store.withdraw(id, ALICE, T0)).isTrue();
            case EFFECTIVE -> {
                assertThat(store.approve(id, BOB, T0, null, T0.plusDays(1))).isTrue();
                assertThat(store.activate(id, T0.plusDays(1), 1)).isTrue();
            }
            case SUPERSEDED -> {
                assertThat(store.approve(id, BOB, T0, null, T0.plusDays(1))).isTrue();
                assertThat(store.activate(id, T0.plusDays(1), 1)).isTrue();
                assertThat(store.supersede(TYPE, objectKey, -1L, T0.plusDays(2))).isEqualTo(1);
            }
            default -> throw new AssertionError(status);
        }
        assertThat(store.find(id).orElseThrow().status()).isEqualTo(status);
        return store.find(id).orElseThrow();
    }

    @Test
    void 新建的变更读回来各项都在() {
        ParamChangeStore store = store();
        ParamChange change = draft("disclosure.k", ParamChangeStatus.IN_REVIEW, T0.plusDays(8));
        store.insert(change);

        ParamChange read = store.find(change.changeId()).orElseThrow();
        assertThat(read.changeNo()).isEqualTo(change.changeNo());
        assertThat(read.paramType()).isEqualTo(TYPE);
        assertThat(read.objectKey()).isEqualTo("disclosure.k");
        assertThat(read.objectName()).isEqualTo("对象 disclosure.k");
        assertThat(read.beforeValue()).isEqualTo("5");
        assertThat(read.afterValue()).isEqualTo("6");
        assertThat(read.beforeLabel()).isEqualTo("5 家");
        assertThat(read.afterLabel()).isEqualTo("6 家");
        assertThat(read.direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(read.reason()).isEqualTo("原因");
        assertThat(read.effectiveMode()).isEqualTo(EffectiveMode.AT_TIME);
        assertThat(read.effectiveAt()).isEqualTo(T0.plusDays(8));
        assertThat(read.reviewRequired()).isTrue();
        assertThat(read.status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(read.submitter()).isEqualTo(ALICE);
        assertThat(read.submittedAt()).isEqualTo(T0);
        assertThat(read.versionNo()).isNull();
        assertThat(read.reviewer()).isNull();
        assertThat(read.withdrawnBy()).isNull();
        assertThat(read.activatedAt()).isNull();
        assertThat(read.supersededBy()).isNull();
        assertThat(store.find(-1L)).isEmpty();
    }

    @Test
    void 同一个对象同时只能有一条在途的变更_结束了的不占位() {
        ParamChangeStore store = store();
        ParamChange first = draft("disclosure.k", ParamChangeStatus.IN_REVIEW, null);
        store.insert(first);
        assertThatThrownBy(() -> store.insert(draft("disclosure.k", ParamChangeStatus.IN_REVIEW, null)))
                .isInstanceOf(InFlightConflictException.class);
        // 另一个对象不受影响
        store.insert(draft("disclosure.nMin", ParamChangeStatus.IN_REVIEW, null));

        // 待生效的也占着
        assertThat(store.approve(first.changeId(), BOB, T0, null, T0.plusDays(1))).isTrue();
        assertThatThrownBy(() -> store.insert(draft("disclosure.k", ParamChangeStatus.IN_REVIEW, null)))
                .isInstanceOf(InFlightConflictException.class);
        assertThat(store.findInFlight(TYPE, "disclosure.k")).map(ParamChange::changeId)
                .contains(first.changeId());

        // 撤销以后让出来
        assertThat(store.cancel(first.changeId(), ALICE, T0, "不改了")).isTrue();
        assertThat(store.findInFlight(TYPE, "disclosure.k")).isEmpty();
        store.insert(draft("disclosure.k", ParamChangeStatus.IN_REVIEW, null));
    }

    @Test
    void 驳回_撤回_生效以后都不再占着在途的位置() {
        for (ParamChangeStatus ended : List.of(ParamChangeStatus.REJECTED, ParamChangeStatus.WITHDRAWN,
                ParamChangeStatus.EFFECTIVE, ParamChangeStatus.SUPERSEDED)) {
            ParamChangeStore store = store();
            inStatus(store, "disclosure.k", ended);
            assertThat(store.findInFlight(TYPE, "disclosure.k")).as(ended.name()).isEmpty();
            store.insert(draft("disclosure.k", ParamChangeStatus.IN_REVIEW, null));
        }
    }

    @Test
    void 申请编号不能重复() {
        ParamChangeStore store = store();
        ParamChange first = draft("disclosure.k", ParamChangeStatus.IN_REVIEW, null);
        store.insert(first);
        ParamChange sameNo = draft("disclosure.nMin", ParamChangeStatus.IN_REVIEW, null).toBuilder()
                .changeNo(first.changeNo()).build();
        assertThatThrownBy(() -> store.insert(sameNo)).isInstanceOf(ChangeNoConflictException.class);
    }

    @Test
    void 按申请编号的前缀数个数() {
        ParamChangeStore store = store();
        store.insert(draft("a.one", ParamChangeStatus.IN_REVIEW, null).toBuilder().changeNo("CHG-20261123-01").build());
        store.insert(draft("a.two", ParamChangeStatus.IN_REVIEW, null).toBuilder().changeNo("CHG-20261123-02").build());
        store.insert(draft("a.three", ParamChangeStatus.IN_REVIEW, null).toBuilder().changeNo("CHG-20261124-01").build());
        store.insert(draft("a.four", ParamChangeStatus.IN_REVIEW, null).toBuilder().changeNo("RWD-20261123-01").build());
        assertThat(store.countByNoPrefix("CHG-20261123-")).isEqualTo(2);
        assertThat(store.countByNoPrefix("CHG-20261124-")).isEqualTo(1);
        assertThat(store.countByNoPrefix("CHG-20261125-")).isZero();
    }

    @Test
    void 复核通过_只有待复核的并且不是提交人自己才改得动() {
        ParamChangeStore store = store();
        ParamChange change = inStatus(store, "disclosure.k", ParamChangeStatus.IN_REVIEW);
        // 提交人自己：语句的条件里就挡住了
        assertThat(store.approve(change.changeId(), ALICE, T0, null, T0.plusDays(1))).isFalse();
        assertThat(store.find(change.changeId()).orElseThrow().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);

        assertThat(store.approve(change.changeId(), BOB, T0.plusHours(1), "同意", T0.plusDays(3))).isTrue();
        ParamChange approved = store.find(change.changeId()).orElseThrow();
        assertThat(approved.status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(approved.reviewer()).isEqualTo(BOB);
        assertThat(approved.reviewedAt()).isEqualTo(T0.plusHours(1));
        assertThat(approved.reviewComment()).isEqualTo("同意");
        assertThat(approved.effectiveAt()).isEqualTo(T0.plusDays(3));
        // 再来一次改不动
        assertThat(store.approve(change.changeId(), BOB, T0, null, T0.plusDays(1))).isFalse();
    }

    @Test
    void 驳回_只有待复核的并且不是提交人自己才改得动() {
        ParamChangeStore store = store();
        ParamChange change = inStatus(store, "disclosure.k", ParamChangeStatus.IN_REVIEW);
        assertThat(store.reject(change.changeId(), ALICE, T0, "自己驳回自己")).isFalse();
        assertThat(store.reject(change.changeId(), BOB, T0.plusHours(1), "依据不足")).isTrue();
        ParamChange rejected = store.find(change.changeId()).orElseThrow();
        assertThat(rejected.status()).isEqualTo(ParamChangeStatus.REJECTED);
        assertThat(rejected.reviewer()).isEqualTo(BOB);
        assertThat(rejected.reviewComment()).isEqualTo("依据不足");
        assertThat(store.reject(change.changeId(), BOB, T0, "再驳回一次")).isFalse();
    }

    @Test
    void 撤回_只有待复核的并且是提交人自己才改得动() {
        ParamChangeStore store = store();
        ParamChange change = inStatus(store, "disclosure.k", ParamChangeStatus.IN_REVIEW);
        assertThat(store.withdraw(change.changeId(), BOB, T0)).isFalse();
        assertThat(store.withdraw(change.changeId(), ALICE, T0.plusHours(1))).isTrue();
        ParamChange withdrawn = store.find(change.changeId()).orElseThrow();
        assertThat(withdrawn.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(withdrawn.withdrawnBy()).isEqualTo(ALICE);
        assertThat(withdrawn.withdrawnAt()).isEqualTo(T0.plusHours(1));
        assertThat(store.withdraw(change.changeId(), ALICE, T0)).isFalse();
    }

    @Test
    void 生效_只有待生效并且生效时间已到的才改得动() {
        ParamChangeStore store = store();
        ParamChange change = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE);
        LocalDateTime effectiveAt = change.effectiveAt();
        // 差一毫秒也不行
        assertThat(store.activate(change.changeId(), effectiveAt.minusNanos(1_000_000), 1)).isFalse();
        assertThat(store.find(change.changeId()).orElseThrow().status())
                .isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);

        assertThat(store.activate(change.changeId(), effectiveAt, 3)).isTrue();
        ParamChange active = store.find(change.changeId()).orElseThrow();
        assertThat(active.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(active.versionNo()).isEqualTo(3);
        assertThat(active.activatedAt()).isEqualTo(effectiveAt);
        assertThat(store.activate(change.changeId(), effectiveAt.plusDays(1), 4)).isFalse();
    }

    @Test
    void 生效前撤销_只有待生效的才改得动() {
        ParamChangeStore store = store();
        ParamChange change = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(store.cancel(change.changeId(), BOB, T0.plusHours(2), "发现算错了")).isTrue();
        ParamChange cancelled = store.find(change.changeId()).orElseThrow();
        assertThat(cancelled.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(cancelled.withdrawnBy()).isEqualTo(BOB);
        assertThat(cancelled.withdrawReason()).isEqualTo("发现算错了");
        // 撤销了的到时间也不会生效
        assertThat(store.activate(change.changeId(), T0.plusDays(30), 1)).isFalse();
    }

    @Test
    void 新版本生效时_原来生效的那一条变成已被取代_新的那一条不动() {
        ParamChangeStore store = store();
        ParamChange old = inStatus(store, "disclosure.k", ParamChangeStatus.EFFECTIVE);
        ParamChange other = inStatus(store, "disclosure.nMin", ParamChangeStatus.EFFECTIVE);
        ParamChange next = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(store.activate(next.changeId(), T0.plusDays(5), 2)).isTrue();

        assertThat(store.supersede(TYPE, "disclosure.k", next.changeId(), T0.plusDays(5))).isEqualTo(1);
        ParamChange superseded = store.find(old.changeId()).orElseThrow();
        assertThat(superseded.status()).isEqualTo(ParamChangeStatus.SUPERSEDED);
        assertThat(superseded.supersededAt()).isEqualTo(T0.plusDays(5));
        assertThat(superseded.supersededBy()).isEqualTo(next.changeId());
        assertThat(store.find(next.changeId()).orElseThrow().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(store.find(other.changeId()).orElseThrow().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(store.supersede(TYPE, "disclosure.k", next.changeId(), T0.plusDays(6))).isZero();
    }

    /** 每个状态上，哪些动作改得动。除了表里列的，别的一律改不动：这就是“每个不允许的转换”。 */
    @Test
    void 每个状态上_不允许的转换一律改不动() {
        for (ParamChangeStatus status : ParamChangeStatus.values()) {
            for (String action : List.of("approve", "reject", "withdraw", "cancel", "activate")) {
                boolean allowed = switch (status) {
                    case IN_REVIEW -> Set.of("approve", "reject", "withdraw").contains(action);
                    case PENDING_EFFECTIVE -> Set.of("cancel", "activate").contains(action);
                    default -> false;
                };
                if (allowed) {
                    continue;
                }
                ParamChangeStore store = store();
                ParamChange change = inStatus(store, "disclosure.k", status);
                long id = change.changeId();
                LocalDateTime late = T0.plusDays(60);
                boolean changed = switch (action) {
                    case "approve" -> store.approve(id, BOB, late, null, late);
                    case "reject" -> store.reject(id, BOB, late, "x");
                    case "withdraw" -> store.withdraw(id, ALICE, late);
                    case "cancel" -> store.cancel(id, BOB, late, "x");
                    case "activate" -> store.activate(id, late, 9);
                    default -> throw new AssertionError(action);
                };
                assertThat(changed).as(status + " 上做 " + action).isFalse();
                ParamChange after = store.find(id).orElseThrow();
                assertThat(after.status()).as(status + " 上做 " + action + " 以后状态不变").isEqualTo(status);
                assertThat(after.versionNo()).isEqualTo(change.versionNo());
                assertThat(after.reviewedAt()).isEqualTo(change.reviewedAt());
                assertThat(after.withdrawnAt()).isEqualTo(change.withdrawnAt());
            }
        }
    }

    @Test
    void 到了生效时间的待生效变更_先到的在前_没到的和别的状态的不在里面() {
        ParamChangeStore store = store();
        ParamChange late = draft("a.late", ParamChangeStatus.PENDING_EFFECTIVE, T0.plusHours(3));
        ParamChange early = draft("a.early", ParamChangeStatus.PENDING_EFFECTIVE, T0.plusHours(1));
        ParamChange future = draft("a.future", ParamChangeStatus.PENDING_EFFECTIVE, T0.plusDays(9));
        ParamChange reviewing = draft("a.reviewing", ParamChangeStatus.IN_REVIEW, T0.plusHours(1));
        for (ParamChange change : List.of(late, early, future, reviewing)) {
            store.insert(change);
        }
        assertThat(store.findDue(T0.plusHours(4), 10)).extracting(ParamChange::objectKey)
                .containsExactly("a.early", "a.late");
        assertThat(store.findDue(T0.plusHours(4), 1)).extracting(ParamChange::objectKey).containsExactly("a.early");
        assertThat(store.findDue(T0, 10)).isEmpty();
    }

    @Test
    void 一个类型下在途的变更() {
        ParamChangeStore store = store();
        inStatus(store, "a.reviewing", ParamChangeStatus.IN_REVIEW);
        inStatus(store, "a.pending", ParamChangeStatus.PENDING_EFFECTIVE);
        inStatus(store, "a.rejected", ParamChangeStatus.REJECTED);
        inStatus(store, "a.effective", ParamChangeStatus.EFFECTIVE);
        store.insert(draft("a.other", ParamChangeStatus.IN_REVIEW, null).toBuilder().paramType("PLATFORM_PARAM_X")
                .build());
        assertThat(store.findInFlightOfType(TYPE)).extracting(ParamChange::objectKey)
                .containsExactly("a.pending", "a.reviewing");
    }

    @Test
    void 生效过的版本_新的在前_没生效过的不算() {
        ParamChangeStore store = store();
        ParamChange v1 = inStatus(store, "disclosure.k", ParamChangeStatus.EFFECTIVE);
        ParamChange v2 = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE);
        store.activate(v2.changeId(), T0.plusDays(2), 2);
        store.supersede(TYPE, "disclosure.k", v2.changeId(), T0.plusDays(2));
        inStatus(store, "disclosure.k", ParamChangeStatus.REJECTED);
        inStatus(store, "disclosure.k", ParamChangeStatus.IN_REVIEW);
        inStatus(store, "disclosure.nMin", ParamChangeStatus.EFFECTIVE);

        List<ParamChange> versions = store.versions(TYPE, "disclosure.k");
        assertThat(versions).extracting(ParamChange::changeId).containsExactly(v2.changeId(), v1.changeId());
        assertThat(versions).extracting(ParamChange::status)
                .containsExactly(ParamChangeStatus.EFFECTIVE, ParamChangeStatus.SUPERSEDED);
        assertThat(versions).extracting(ParamChange::versionNo).containsExactly(2, 1);
    }

    @Test
    void 列表_新的在前_按条件筛_翻页不重不漏() {
        ParamChangeStore store = store();
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            ParamChange change = draft("a.obj" + i, ParamChangeStatus.IN_REVIEW, null);
            if (i % 2 == 1) {
                change = change.toBuilder().submitter(BOB).build();
            }
            store.insert(change);
            ids.add(change.changeId());
        }
        store.insert(draft("b.other", ParamChangeStatus.IN_REVIEW, null).toBuilder().paramType("OTHER_TYPE").build());
        assertThat(store.reject(ids.get(0), BOB, T0, "x")).isTrue();

        Filter all = new Filter(Set.of(TYPE), null, null, null, null);
        List<Long> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            KeysetPage<ParamChange> page = store.list(all, cursor, 3);
            page.items().forEach(change -> seen.add(change.changeId()));
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);
        assertThat(pages).isEqualTo(3);
        List<Long> newestFirst = new ArrayList<>(ids);
        Collections.reverse(newestFirst);
        assertThat(seen).containsExactlyElementsOf(newestFirst);

        assertThat(store.list(new Filter(Set.of(TYPE), null, ParamChangeStatus.REJECTED, null, null), null, 10).items())
                .extracting(ParamChange::changeId).containsExactly(ids.get(0));
        assertThat(store.list(new Filter(Set.of(TYPE), null, null, BOB.id(), null), null, 10).items())
                .extracting(ParamChange::changeId).containsExactly(ids.get(5), ids.get(3), ids.get(1));
        assertThat(store.list(new Filter(Set.of(TYPE), null, ParamChangeStatus.IN_REVIEW, null, BOB.id()), null, 10)
                .items()).extracting(ParamChange::changeId).containsExactly(ids.get(6), ids.get(4), ids.get(2));
        assertThat(store.list(new Filter(Set.of(TYPE), "a.obj4", null, null, null), null, 10).items())
                .extracting(ParamChange::changeId).containsExactly(ids.get(4));
        assertThat(store.list(new Filter(Set.of(TYPE, "OTHER_TYPE"), null, null, null, null), null, 10).items())
                .hasSize(8);
        assertThat(store.list(new Filter(Set.of(), null, null, null, null), null, 10).items()).isEmpty();
    }

    // ---------------------------------------------------------------- 待发通知的标记

    @Test
    void 待发通知的标记_和变更一起写进去_发完才清_只清自己那一种() {
        ParamChangeStore store = store();
        ParamChange plain = draft("n.plain", ParamChangeStatus.IN_REVIEW, null);
        ParamChange noticed = draft("n.review", ParamChangeStatus.IN_REVIEW, null);
        store.insert(plain);
        store.insert(noticed, ParamNotice.Kind.REVIEW_PENDING);

        assertThat(store.noticePending(plain.changeId())).isEmpty();
        assertThat(store.noticePending(noticed.changeId())).contains(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(store.noticePending(-1L)).isEmpty();
        assertThat(store.findNoticePending(10)).hasSize(1);
        assertThat(store.findNoticePending(10).get(0).kind()).isEqualTo(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(store.findNoticePending(10).get(0).change().changeId()).isEqualTo(noticed.changeId());
        assertThat(store.findNoticePending(10).get(0).change().objectKey()).isEqualTo("n.review");

        // 标记不是这一种的清不掉
        assertThat(store.clearNotice(noticed.changeId(), ParamNotice.Kind.ANNOUNCEMENT, T0)).isFalse();
        assertThat(store.clearNotice(plain.changeId(), ParamNotice.Kind.REVIEW_PENDING, T0)).isFalse();
        assertThat(store.noticePending(noticed.changeId())).contains(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(store.clearNotice(noticed.changeId(), ParamNotice.Kind.REVIEW_PENDING, T0)).isTrue();
        assertThat(store.clearNotice(noticed.changeId(), ParamNotice.Kind.REVIEW_PENDING, T0)).isFalse();
        assertThat(store.noticePending(noticed.changeId())).isEmpty();
        assertThat(store.findNoticePending(10)).isEmpty();
        // 清标记不动状态
        assertThat(store.find(noticed.changeId()).orElseThrow().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 待发通知的标记_复核通过时换成新的_驳回撤回撤销时清掉_生效时不动() {
        ParamChangeStore store = store();
        ParamChange toAnnounce = draft("n.a", ParamChangeStatus.IN_REVIEW, T0.plusDays(1));
        ParamChange toNothing = draft("n.b", ParamChangeStatus.IN_REVIEW, T0.plusDays(1));
        ParamChange toReject = draft("n.c", ParamChangeStatus.IN_REVIEW, null);
        ParamChange toWithdraw = draft("n.d", ParamChangeStatus.IN_REVIEW, null);
        ParamChange toCancel = draft("n.e", ParamChangeStatus.IN_REVIEW, T0.plusDays(1));
        for (ParamChange change : List.of(toAnnounce, toNothing, toReject, toWithdraw, toCancel)) {
            store.insert(change, ParamNotice.Kind.REVIEW_PENDING);
        }
        assertThat(store.findNoticePending(3)).hasSize(3);
        assertThat(store.findNoticePending(10)).hasSize(5);

        assertThat(store.approve(toAnnounce.changeId(), BOB, T0, null, T0.plusDays(1), ParamNotice.Kind.ANNOUNCEMENT))
                .isTrue();
        assertThat(store.approve(toNothing.changeId(), BOB, T0, null, T0.plusDays(1), null)).isTrue();
        assertThat(store.reject(toReject.changeId(), BOB, T0, "不同意")).isTrue();
        assertThat(store.withdraw(toWithdraw.changeId(), ALICE, T0)).isTrue();
        assertThat(store.approve(toCancel.changeId(), BOB, T0, null, T0.plusDays(1), ParamNotice.Kind.ANNOUNCEMENT))
                .isTrue();
        assertThat(store.cancel(toCancel.changeId(), ALICE, T0, "再议")).isTrue();

        assertThat(store.noticePending(toAnnounce.changeId())).contains(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(store.noticePending(toNothing.changeId())).isEmpty();
        assertThat(store.noticePending(toReject.changeId())).isEmpty();
        assertThat(store.noticePending(toWithdraw.changeId())).isEmpty();
        assertThat(store.noticePending(toCancel.changeId())).isEmpty();
        // 没改到状态的复核不动标记
        ParamChange own = draft("n.f", ParamChangeStatus.IN_REVIEW, T0.plusDays(1));
        store.insert(own, ParamNotice.Kind.REVIEW_PENDING);
        assertThat(store.approve(own.changeId(), ALICE, T0, null, T0.plusDays(1), ParamNotice.Kind.ANNOUNCEMENT))
                .isFalse();
        assertThat(store.noticePending(own.changeId())).contains(ParamNotice.Kind.REVIEW_PENDING);

        // 公告没发完变更就生效了：标记还在，还要发
        assertThat(store.activate(toAnnounce.changeId(), T0.plusDays(1), 1)).isTrue();
        assertThat(store.noticePending(toAnnounce.changeId())).contains(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(store.findNoticePending(10)).extracting(pending -> pending.change().changeId())
                .containsExactly(toAnnounce.changeId(), own.changeId());
    }
}
