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

    /** 找待发通知时用的“现在”：够晚，排了发出时间的公告都到了。 */
    protected static final LocalDateTime FAR = T0.plusYears(1);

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
            case CANCEL_REVIEW -> {
                assertThat(store.approve(id, BOB, T0, null, T0.plusDays(1))).isTrue();
                assertThat(store.requestCancel(id, ALICE, T0, "再议")).isTrue();
            }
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
        List<String> actions = List.of("approve", "reject", "withdraw", "cancel", "requestCancel", "approveCancel",
                "rejectCancel", "activate", "activateInCancelReview");
        for (ParamChangeStatus status : ParamChangeStatus.values()) {
            for (String action : actions) {
                boolean allowed = switch (status) {
                    case IN_REVIEW -> Set.of("approve", "reject", "withdraw").contains(action);
                    case PENDING_EFFECTIVE -> Set.of("cancel", "requestCancel", "activate").contains(action);
                    case CANCEL_REVIEW -> Set.of("approveCancel", "rejectCancel", "activateInCancelReview")
                            .contains(action);
                    default -> false;
                };
                ParamChangeStore store = store();
                ParamChange change = inStatus(store, "disclosure.k", status);
                long id = change.changeId();
                LocalDateTime late = T0.plusDays(60);
                boolean changed = switch (action) {
                    case "approve" -> store.approve(id, BOB, late, null, late);
                    case "reject" -> store.reject(id, BOB, late, "x");
                    case "withdraw" -> store.withdraw(id, ALICE, late);
                    case "cancel" -> store.cancel(id, BOB, late, "x");
                    case "requestCancel" -> store.requestCancel(id, BOB, late, "x");
                    case "approveCancel" -> store.approveCancel(id, BOB, late, "x");
                    case "rejectCancel" -> store.rejectCancel(id, BOB, late, "x");
                    case "activate" -> store.activate(id, ParamChangeStatus.PENDING_EFFECTIVE, late, 9, null);
                    case "activateInCancelReview" -> store.activate(id, ParamChangeStatus.CANCEL_REVIEW, late, 9,
                            null);
                    default -> throw new AssertionError(action);
                };
                assertThat(changed).as(status + " 上做 " + action).isEqualTo(allowed);
                if (allowed) {
                    continue;
                }
                ParamChange after = store.find(id).orElseThrow();
                assertThat(after.status()).as(status + " 上做 " + action + " 以后状态不变").isEqualTo(status);
                assertThat(after.versionNo()).isEqualTo(change.versionNo());
                assertThat(after.reviewedAt()).isEqualTo(change.reviewedAt());
                assertThat(after.withdrawnAt()).isEqualTo(change.withdrawnAt());
                assertThat(after.cancelRequest()).isEqualTo(change.cancelRequest());
            }
        }
    }

    @Test
    void 生效只认待生效和撤销待复核这两个出发状态() {
        ParamChangeStore store = store();
        ParamChange change = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE);
        for (ParamChangeStatus from : ParamChangeStatus.values()) {
            if (from.awaitingEffect()) {
                continue;
            }
            assertThatThrownBy(() -> store.activate(change.changeId(), from, T0.plusDays(2), 1, null)).as(from.name())
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(store.find(change.changeId()).orElseThrow().status())
                .isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
    }

    // ---------------------------------------------------------------- 生效前撤销要另一人复核

    @Test
    void 申请撤销_记下申请人时间原因_变更仍然在途_到了时间仍在到期的清单里() {
        ParamChangeStore store = store();
        long id = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE).changeId();

        assertThat(store.requestCancel(id, ALICE, T0.plusHours(1), "再议")).isTrue();

        ParamChange change = store.find(id).orElseThrow();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        assertThat(change.cancelRequest()).isEqualTo(new ParamCancelRequest(ParamCancelStatus.APPLIED, ALICE,
                T0.plusHours(1), "再议", null, null, null));
        assertThat(change.withdrawnAt()).isNull();
        assertThat(change.withdrawnBy()).isNull();
        assertThat(change.effectiveAt()).isEqualTo(T0.plusDays(1));
        // 还占着这个对象：新的变更进不来
        assertThat(store.findInFlight(TYPE, "disclosure.k").orElseThrow().changeId()).isEqualTo(id);
        assertThatThrownBy(() -> store.insert(draft("disclosure.k", ParamChangeStatus.IN_REVIEW, null)))
                .isInstanceOf(InFlightConflictException.class);
        // 到了生效时间照常在到期的清单里
        assertThat(store.findDue(T0.plusDays(1), 10)).extracting(ParamChange::changeId).containsExactly(id);
        // 已经在撤销待复核，不能再申请一次
        assertThat(store.requestCancel(id, BOB, T0.plusHours(2), "又来")).isFalse();
        assertThat(store.find(id).orElseThrow().cancelRequest().applicant()).isEqualTo(ALICE);
    }

    @Test
    void 复核撤销_申请人自己的改不到_另一人通过以后已撤回_撤销人记申请人_在途的位置放开() {
        ParamChangeStore store = store();
        long id = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE).changeId();
        assertThat(store.requestCancel(id, ALICE, T0.plusHours(1), "再议")).isTrue();

        assertThat(store.approveCancel(id, ALICE, T0.plusHours(2), "自己通过")).isFalse();
        assertThat(store.rejectCancel(id, ALICE, T0.plusHours(2), "自己驳回")).isFalse();
        assertThat(store.find(id).orElseThrow().status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);

        assertThat(store.approveCancel(id, BOB, T0.plusHours(3), "同意撤销")).isTrue();
        ParamChange change = store.find(id).orElseThrow();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(change.withdrawnBy()).isEqualTo(ALICE);
        assertThat(change.withdrawReason()).isEqualTo("再议");
        assertThat(change.withdrawnAt()).isEqualTo(T0.plusHours(3));
        assertThat(change.cancelRequest()).isEqualTo(new ParamCancelRequest(ParamCancelStatus.APPROVED, ALICE,
                T0.plusHours(1), "再议", BOB, T0.plusHours(3), "同意撤销"));
        assertThat(store.findInFlight(TYPE, "disclosure.k")).isEmpty();
        assertThat(store.findDue(T0.plusDays(2), 10)).isEmpty();
        assertThat(store.approveCancel(id, BOB, T0.plusHours(4), "再来")).isFalse();
        assertThat(store.activate(id, ParamChangeStatus.CANCEL_REVIEW, T0.plusDays(2), 1, null)).isFalse();
        store.insert(draft("disclosure.k", ParamChangeStatus.IN_REVIEW, null));
    }

    @Test
    void 驳回撤销_回到待生效_生效时间不动_可以再申请_新的申请盖掉上一次的() {
        ParamChangeStore store = store();
        long id = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE).changeId();
        assertThat(store.requestCancel(id, ALICE, T0.plusHours(1), "再议")).isTrue();

        assertThat(store.rejectCancel(id, BOB, T0.plusHours(2), "不同意撤销")).isTrue();
        ParamChange rejected = store.find(id).orElseThrow();
        assertThat(rejected.status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(rejected.effectiveAt()).isEqualTo(T0.plusDays(1));
        assertThat(rejected.withdrawnAt()).isNull();
        assertThat(rejected.cancelRequest()).isEqualTo(new ParamCancelRequest(ParamCancelStatus.REJECTED, ALICE,
                T0.plusHours(1), "再议", BOB, T0.plusHours(2), "不同意撤销"));
        assertThat(store.findInFlight(TYPE, "disclosure.k")).isPresent();

        assertThat(store.requestCancel(id, BOB, T0.plusHours(3), "再申请一次")).isTrue();
        assertThat(store.find(id).orElseThrow().cancelRequest()).isEqualTo(new ParamCancelRequest(
                ParamCancelStatus.APPLIED, BOB, T0.plusHours(3), "再申请一次", null, null, null));
        // 这回申请人是 BOB，他自己复核不了
        assertThat(store.approveCancel(id, BOB, T0.plusHours(4), null)).isFalse();
        assertThat(store.approveCancel(id, ALICE, T0.plusHours(4), null)).isTrue();
        assertThat(store.find(id).orElseThrow().withdrawnBy()).isEqualTo(BOB);
    }

    @Test
    void 撤销待复核时到了生效时间_照常生效_撤销申请关闭() {
        ParamChangeStore store = store();
        long id = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE).changeId();
        assertThat(store.requestCancel(id, ALICE, T0.plusHours(1), "再议")).isTrue();

        // 没到时间不生效；按“待生效”出发的那一条语句改不到它
        assertThat(store.activate(id, ParamChangeStatus.CANCEL_REVIEW, T0.plusHours(2), 1, null)).isFalse();
        assertThat(store.activate(id, ParamChangeStatus.PENDING_EFFECTIVE, T0.plusDays(1), 1, null)).isFalse();

        assertThat(store.activate(id, ParamChangeStatus.CANCEL_REVIEW, T0.plusDays(1), 4, null)).isTrue();
        ParamChange change = store.find(id).orElseThrow();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(change.versionNo()).isEqualTo(4);
        assertThat(change.activatedAt()).isEqualTo(T0.plusDays(1));
        assertThat(change.withdrawnAt()).isNull();
        assertThat(change.cancelRequest()).isEqualTo(new ParamCancelRequest(ParamCancelStatus.CLOSED, ALICE,
                T0.plusHours(1), "再议", null, T0.plusDays(1), ParamCancelStatus.CLOSED_NOTE));
        assertThat(store.findInFlight(TYPE, "disclosure.k")).isEmpty();
        // 生效以后撤销复核不了
        assertThat(store.approveCancel(id, BOB, T0.plusDays(2), null)).isFalse();
        assertThat(store.rejectCancel(id, BOB, T0.plusDays(2), "x")).isFalse();
        assertThat(store.find(id).orElseThrow().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
    }

    @Test
    void 撤销申请的通知_申请以后待发_通知过不再发_再申请一次又待发_申请时间对不上的不记() {
        ParamChangeStore store = store();
        long id = inStatus(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE).changeId();
        assertThat(store.cancelNoticePending(id)).isFalse();
        assertThat(store.cancelNoticePending(-1L)).isFalse();

        assertThat(store.requestCancel(id, ALICE, T0.plusHours(1), "再议")).isTrue();
        assertThat(store.cancelNoticePending(id)).isTrue();
        // 不记在标记上
        assertThat(store.noticePending(id)).isEmpty();
        assertThat(store.findNoticePending(FAR, 10)).hasSize(1).allSatisfy(pending -> {
            assertThat(pending.kind()).isEqualTo(ParamNotice.Kind.CANCEL_REVIEW_PENDING);
            assertThat(pending.change().changeId()).isEqualTo(id);
        });
        assertThatThrownBy(() -> store.clearNotice(id, ParamNotice.Kind.CANCEL_REVIEW_PENDING, T0))
                .isInstanceOf(IllegalArgumentException.class);

        // 通知发出去的工夫里，申请被驳回又重新申请了一次：按上一次的申请时间记不上
        assertThat(store.markCancelNotified(id, T0.plusHours(9), T0.plusHours(2))).isFalse();
        assertThat(store.cancelNoticePending(id)).isTrue();
        assertThat(store.markCancelNotified(id, T0.plusHours(1), T0.plusHours(2))).isTrue();
        assertThat(store.markCancelNotified(id, T0.plusHours(1), T0.plusHours(2))).isFalse();
        assertThat(store.cancelNoticePending(id)).isFalse();
        assertThat(store.findNoticePending(FAR, 10)).isEmpty();

        assertThat(store.rejectCancel(id, BOB, T0.plusHours(3), "不同意")).isTrue();
        assertThat(store.cancelNoticePending(id)).isFalse();
        assertThat(store.requestCancel(id, ALICE, T0.plusHours(4), "再申请")).isTrue();
        assertThat(store.cancelNoticePending(id)).isTrue();
        assertThat(store.markCancelNotified(id, T0.plusHours(1), T0.plusHours(5))).isFalse();
        assertThat(store.markCancelNotified(id, T0.plusHours(4), T0.plusHours(5))).isTrue();
        // 撤销通过以后没发的也不用发了
        assertThat(store.rejectCancel(id, BOB, T0.plusHours(6), "不同意")).isTrue();
        assertThat(store.requestCancel(id, ALICE, T0.plusHours(7), "第三次")).isTrue();
        assertThat(store.approveCancel(id, BOB, T0.plusHours(8), null)).isTrue();
        assertThat(store.cancelNoticePending(id)).isFalse();
        assertThat(store.findNoticePending(FAR, 10)).isEmpty();
    }

    // ---------------------------------------------------------------- 生效前公告的发出时间

    /** 一条开着提前公告的待复核变更：生效时间 T0 加 8 天，提前 7 天，公告在 T0 加 1 天发。 */
    private ParamChange announcing(String objectKey) {
        return draft(objectKey, ParamChangeStatus.IN_REVIEW, T0.plusDays(8)).toBuilder().announceDays(7)
                .announceAt(T0.plusDays(1)).build();
    }

    @Test
    void 公告的天数_关闭的原因_发出时间写进去读得回来() {
        ParamChangeStore store = store();
        ParamChange on = announcing("a.on");
        ParamChange off = draft("a.off", ParamChangeStatus.IN_REVIEW, T0.plusDays(1)).toBuilder()
                .announceOffReason("按监管要求尽快收紧").build();
        store.insert(on);
        store.insert(off);

        ParamChange readOn = store.find(on.changeId()).orElseThrow();
        assertThat(readOn.announceDays()).isEqualTo(7);
        assertThat(readOn.announceAt()).isEqualTo(T0.plusDays(1));
        assertThat(readOn.announceOn()).isTrue();
        assertThat(readOn.announceOff()).isFalse();
        assertThat(readOn.announceOffReason()).isNull();
        assertThat(readOn.announceStartedAt()).isNull();
        assertThat(readOn.announcedAt()).isNull();
        ParamChange readOff = store.find(off.changeId()).orElseThrow();
        assertThat(readOff.announceDays()).isZero();
        assertThat(readOff.announceOff()).isTrue();
        assertThat(readOff.announceOn()).isFalse();
        assertThat(readOff.announceOffReason()).isEqualTo("按监管要求尽快收紧");
        assertThat(readOff.announceAt()).isNull();
    }

    @Test
    void 生效前公告_没到发出时间找不到_到了才找得到_认领一次算开始发_发完记下时间() {
        ParamChangeStore store = store();
        ParamChange change = announcing("disclosure.k");
        store.insert(change, ParamNotice.Kind.REVIEW_PENDING);
        long id = change.changeId();
        // 标记不是公告的时候认领不了
        assertThat(store.startAnnouncement(id, T0)).isFalse();
        assertThat(store.approve(id, BOB, T0, null, T0.plusDays(8), ParamNotice.Kind.ANNOUNCEMENT)).isTrue();

        assertThat(store.noticePending(id)).contains(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(store.findNoticePending(T0, 10)).isEmpty();
        assertThat(store.findNoticePending(T0.plusDays(1).minusSeconds(1), 10)).isEmpty();
        assertThat(store.findNoticePending(T0.plusDays(1), 10)).extracting(pending -> pending.change().changeId())
                .containsExactly(id);
        assertThat(store.findNoticePending(T0.plusDays(3), 10)).hasSize(1);

        assertThat(store.startAnnouncement(id, T0.plusDays(1))).isTrue();
        assertThat(store.startAnnouncement(id, T0.plusDays(2))).isFalse();
        ParamChange started = store.find(id).orElseThrow();
        assertThat(started.announceStartedAt()).isEqualTo(T0.plusDays(1));
        assertThat(started.announcedAt()).isNull();
        // 开始发了、还没发完：标记还在，下一轮还找得到
        assertThat(store.findNoticePending(T0.plusDays(1), 10)).hasSize(1);

        assertThat(store.clearNotice(id, ParamNotice.Kind.ANNOUNCEMENT, T0.plusDays(1).plusMinutes(1))).isTrue();
        ParamChange done = store.find(id).orElseThrow();
        assertThat(done.announcedAt()).isEqualTo(T0.plusDays(1).plusMinutes(1));
        assertThat(done.announceStartedAt()).isEqualTo(T0.plusDays(1));
        assertThat(store.noticePending(id)).isEmpty();
        assertThat(store.findNoticePending(FAR, 10)).isEmpty();
        assertThat(store.startAnnouncement(id, T0.plusDays(2))).isFalse();
    }

    @Test
    void 没排发出时间的公告_老数据_随时找得到() {
        ParamChangeStore store = store();
        ParamChange change = draft("disclosure.k", ParamChangeStatus.IN_REVIEW, T0.plusDays(8)).toBuilder()
                .announceDays(7).build();
        store.insert(change);
        assertThat(store.approve(change.changeId(), BOB, T0, null, T0.plusDays(8), ParamNotice.Kind.ANNOUNCEMENT))
                .isTrue();
        assertThat(store.findNoticePending(T0, 10)).hasSize(1);
    }

    @Test
    void 撤销成了_公告开始发了的记上公告作废并算发过_没开始发的排着的公告作废什么都不记() {
        ParamChangeStore store = store();
        // 一、公告开始发了（还没发完）以后复核通过撤销
        ParamChange started = announcing("a.started");
        store.insert(started);
        long startedId = started.changeId();
        assertThat(store.approve(startedId, BOB, T0, null, T0.plusDays(8), ParamNotice.Kind.ANNOUNCEMENT)).isTrue();
        assertThat(store.startAnnouncement(startedId, T0.plusDays(1))).isTrue();
        assertThat(store.requestCancel(startedId, ALICE, T0.plusDays(2), "再议")).isTrue();
        // 申请撤销不动标记：变更还会生效，公告没发完的接着发
        assertThat(store.noticePending(startedId)).contains(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(store.approveCancel(startedId, BOB, T0.plusDays(3), null)).isTrue();
        assertThat(store.noticePending(startedId)).contains(ParamNotice.Kind.ANNOUNCE_VOID);
        assertThat(store.find(startedId).orElseThrow().announcedAt()).isEqualTo(T0.plusDays(1));
        assertThat(store.findNoticePending(FAR, 10)).hasSize(1).allSatisfy(pending -> {
            assertThat(pending.kind()).isEqualTo(ParamNotice.Kind.ANNOUNCE_VOID);
            assertThat(pending.change().changeId()).isEqualTo(startedId);
        });
        assertThat(store.clearNotice(startedId, ParamNotice.Kind.ANNOUNCE_VOID, T0.plusDays(3))).isTrue();
        assertThat(store.noticePending(startedId)).isEmpty();
        // 作废通知发完不改公告发出的时间
        assertThat(store.find(startedId).orElseThrow().announcedAt()).isEqualTo(T0.plusDays(1));

        // 二、公告发完了以后撤销：发出时间不变
        ParamChange sent = announcing("a.sent");
        store.insert(sent);
        long sentId = sent.changeId();
        assertThat(store.approve(sentId, BOB, T0, null, T0.plusDays(8), ParamNotice.Kind.ANNOUNCEMENT)).isTrue();
        assertThat(store.startAnnouncement(sentId, T0.plusDays(1))).isTrue();
        assertThat(store.clearNotice(sentId, ParamNotice.Kind.ANNOUNCEMENT, T0.plusDays(1).plusMinutes(5))).isTrue();
        assertThat(store.requestCancel(sentId, ALICE, T0.plusDays(2), "再议")).isTrue();
        assertThat(store.rejectCancel(sentId, BOB, T0.plusDays(2), "不同意")).isTrue();
        assertThat(store.noticePending(sentId)).isEmpty();
        assertThat(store.requestCancel(sentId, ALICE, T0.plusDays(2), "再议")).isTrue();
        assertThat(store.approveCancel(sentId, BOB, T0.plusDays(3), null)).isTrue();
        assertThat(store.noticePending(sentId)).contains(ParamNotice.Kind.ANNOUNCE_VOID);
        assertThat(store.find(sentId).orElseThrow().announcedAt()).isEqualTo(T0.plusDays(1).plusMinutes(5));

        // 三、公告还没到发出时间就撤销了：排着的公告作废，不通知下游
        ParamChange waiting = announcing("a.waiting");
        store.insert(waiting);
        long waitingId = waiting.changeId();
        assertThat(store.approve(waitingId, BOB, T0, null, T0.plusDays(8), ParamNotice.Kind.ANNOUNCEMENT)).isTrue();
        assertThat(store.requestCancel(waitingId, ALICE, T0.plusHours(5), "再议")).isTrue();
        assertThat(store.approveCancel(waitingId, BOB, T0.plusHours(6), null)).isTrue();
        assertThat(store.noticePending(waitingId)).isEmpty();
        assertThat(store.find(waitingId).orElseThrow().announcedAt()).isNull();

        // 四、不须复核的变更一个人撤销，规矩一样
        ParamChange single = announcing("a.single");
        store.insert(single);
        long singleId = single.changeId();
        assertThat(store.approve(singleId, BOB, T0, null, T0.plusDays(8), ParamNotice.Kind.ANNOUNCEMENT)).isTrue();
        assertThat(store.startAnnouncement(singleId, T0.plusDays(1))).isTrue();
        assertThat(store.cancel(singleId, ALICE, T0.plusDays(2), "再议")).isTrue();
        assertThat(store.noticePending(singleId)).contains(ParamNotice.Kind.ANNOUNCE_VOID);
        assertThat(store.find(singleId).orElseThrow().announcedAt()).isEqualTo(T0.plusDays(1));
    }

    @Test
    void 生效时给了通知就记上_撤销待复核时生效也一样_没给的不动原来的标记() {
        ParamChangeStore store = store();
        long plain = inStatus(store, "a.plain", ParamChangeStatus.PENDING_EFFECTIVE).changeId();
        assertThat(store.activate(plain, ParamChangeStatus.PENDING_EFFECTIVE, T0.plusDays(1), 1,
                ParamNotice.Kind.EFFECTIVE_NOTICE)).isTrue();
        assertThat(store.noticePending(plain)).contains(ParamNotice.Kind.EFFECTIVE_NOTICE);

        long inCancel = inStatus(store, "a.cancel", ParamChangeStatus.CANCEL_REVIEW).changeId();
        assertThat(store.activate(inCancel, ParamChangeStatus.CANCEL_REVIEW, T0.plusDays(1), 1,
                ParamNotice.Kind.EFFECTIVE_NOTICE)).isTrue();
        assertThat(store.noticePending(inCancel)).contains(ParamNotice.Kind.EFFECTIVE_NOTICE);
        // 生效了，撤销申请的通知不用再发
        assertThat(store.cancelNoticePending(inCancel)).isFalse();

        long none = inStatus(store, "a.none", ParamChangeStatus.PENDING_EFFECTIVE).changeId();
        assertThat(store.activate(none, ParamChangeStatus.PENDING_EFFECTIVE, T0.plusDays(1), 1, null)).isTrue();
        assertThat(store.noticePending(none)).isEmpty();

        assertThat(store.findNoticePending(FAR, 10)).extracting(pending -> pending.change().changeId())
                .containsExactly(plain, inCancel);
        assertThat(store.clearNotice(plain, ParamNotice.Kind.EFFECTIVE_NOTICE, T0.plusDays(1))).isTrue();
        assertThat(store.noticePending(plain)).isEmpty();
    }

    // ---------------------------------------------------------------- 列表：撤销待复核

    @Test
    void 列表_按待生效筛带出撤销待复核_按撤销待复核筛只出它自己() {
        ParamChangeStore store = store();
        long review = inStatus(store, "l.review", ParamChangeStatus.IN_REVIEW).changeId();
        long pending = inStatus(store, "l.pending", ParamChangeStatus.PENDING_EFFECTIVE).changeId();
        long cancelling = inStatus(store, "l.cancelling", ParamChangeStatus.CANCEL_REVIEW).changeId();
        long effective = inStatus(store, "l.effective", ParamChangeStatus.EFFECTIVE).changeId();

        assertThat(store.list(new Filter(Set.of(TYPE), null, ParamChangeStatus.PENDING_EFFECTIVE, null, null), null,
                10).items()).extracting(ParamChange::changeId).containsExactly(cancelling, pending);
        assertThat(store.list(new Filter(Set.of(TYPE), null, ParamChangeStatus.CANCEL_REVIEW, null, null), null,
                10).items()).extracting(ParamChange::changeId).containsExactly(cancelling);
        assertThat(store.list(new Filter(Set.of(TYPE), null, null, null, null), null, 10).items())
                .extracting(ParamChange::changeId).containsExactly(effective, cancelling, pending, review);
        // 两种情形合起来翻页：一页一条，不重不漏
        KeysetPage<ParamChange> first = store.list(new Filter(Set.of(TYPE), null,
                ParamChangeStatus.PENDING_EFFECTIVE, null, null), null, 1);
        assertThat(first.items()).extracting(ParamChange::changeId).containsExactly(cancelling);
        assertThat(first.nextCursor()).isNotNull();
        KeysetPage<ParamChange> second = store.list(new Filter(Set.of(TYPE), null,
                ParamChangeStatus.PENDING_EFFECTIVE, null, null), first.nextCursor(), 1);
        assertThat(second.items()).extracting(ParamChange::changeId).containsExactly(pending);
        if (second.nextCursor() != null) {
            assertThat(store.list(new Filter(Set.of(TYPE), null, ParamChangeStatus.PENDING_EFFECTIVE, null, null),
                    second.nextCursor(), 1).items()).isEmpty();
        }
    }

    @Test
    void 列表_等我复核的_待复核里不是我提交的_撤销待复核里不是我申请撤销的() {
        ParamChangeStore store = store();
        // ALICE 提交的待复核
        long aliceSubmitted = inStatus(store, "t.a", ParamChangeStatus.IN_REVIEW).changeId();
        // ALICE 提交、ALICE 申请撤销
        long aliceCancels = inStatus(store, "t.b", ParamChangeStatus.CANCEL_REVIEW).changeId();
        // ALICE 提交、BOB 申请撤销
        long bobCancels = inStatus(store, "t.c", ParamChangeStatus.PENDING_EFFECTIVE).changeId();
        assertThat(store.requestCancel(bobCancels, BOB, T0, "再议")).isTrue();
        // 不相干的状态
        inStatus(store, "t.d", ParamChangeStatus.PENDING_EFFECTIVE);
        inStatus(store, "t.e", ParamChangeStatus.EFFECTIVE);

        Set<String> types = Set.of(TYPE);
        assertThat(store.list(new Filter(types, null, null, null, null, BOB.id()), null, 10).items())
                .extracting(ParamChange::changeId).containsExactly(aliceCancels, aliceSubmitted);
        // ALICE 自己提交的待复核不归她复核；BOB 申请撤销的那一条归她（提交人可以复核别人提出的撤销）
        assertThat(store.list(new Filter(types, null, null, null, null, ALICE.id()), null, 10).items())
                .extracting(ParamChange::changeId).containsExactly(bobCancels);
        assertThat(store.list(new Filter(types, null, ParamChangeStatus.IN_REVIEW, null, null, BOB.id()), null, 10)
                .items()).extracting(ParamChange::changeId).containsExactly(aliceSubmitted);
        assertThat(store.list(new Filter(types, null, ParamChangeStatus.CANCEL_REVIEW, null, null, BOB.id()), null,
                10).items()).extracting(ParamChange::changeId).containsExactly(aliceCancels);
        assertThat(store.list(new Filter(types, null, ParamChangeStatus.EFFECTIVE, null, null, BOB.id()), null, 10)
                .items()).isEmpty();
        // 再带上“我提交的”：BOB 没提交过
        assertThat(store.list(new Filter(types, null, null, BOB.id(), null, ALICE.id()), null, 10).items())
                .isEmpty();
        assertThat(store.list(new Filter(types, null, null, ALICE.id(), null, ALICE.id()), null, 10).items())
                .extracting(ParamChange::changeId).containsExactly(bobCancels);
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
        assertThat(store.findNoticePending(FAR, 10)).hasSize(1);
        assertThat(store.findNoticePending(FAR, 10).get(0).kind()).isEqualTo(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(store.findNoticePending(FAR, 10).get(0).change().changeId()).isEqualTo(noticed.changeId());
        assertThat(store.findNoticePending(FAR, 10).get(0).change().objectKey()).isEqualTo("n.review");

        // 标记不是这一种的清不掉
        assertThat(store.clearNotice(noticed.changeId(), ParamNotice.Kind.ANNOUNCEMENT, T0)).isFalse();
        assertThat(store.clearNotice(plain.changeId(), ParamNotice.Kind.REVIEW_PENDING, T0)).isFalse();
        assertThat(store.noticePending(noticed.changeId())).contains(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(store.clearNotice(noticed.changeId(), ParamNotice.Kind.REVIEW_PENDING, T0)).isTrue();
        assertThat(store.clearNotice(noticed.changeId(), ParamNotice.Kind.REVIEW_PENDING, T0)).isFalse();
        assertThat(store.noticePending(noticed.changeId())).isEmpty();
        assertThat(store.findNoticePending(FAR, 10)).isEmpty();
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
        assertThat(store.findNoticePending(FAR, 3)).hasSize(3);
        assertThat(store.findNoticePending(FAR, 10)).hasSize(5);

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
        assertThat(store.findNoticePending(FAR, 10)).extracting(pending -> pending.change().changeId())
                .containsExactly(toAnnounce.changeId(), own.changeId());
    }

    // ---------------------------------------------------------------- 两项一起改（一张变更单两条变更）

    private static final String PAIR_K = "disclosure.k";
    private static final String PAIR_BATCH = "disclosure.minBackfillBatch";

    /** 一张变更单的两条草稿：主的一条在前，两条的 pairId 都是主的一条的变更标识，申请编号是同一个。 */
    protected List<ParamChange> pairDrafts(LocalDateTime effectiveAt) {
        ParamChange lead = draft(PAIR_K, ParamChangeStatus.IN_REVIEW, effectiveAt);
        ParamChange companion = draft(PAIR_BATCH, ParamChangeStatus.IN_REVIEW, effectiveAt);
        return List.of(lead.toBuilder().pairId(lead.changeId()).build(),
                companion.toBuilder().pairId(lead.changeId()).changeNo(lead.changeNo()).build());
    }

    /** 整张单的生效前撤销走完两步：by 申请，另一人复核通过。申请这一步没改到就返回 0。 */
    private static int cancelPair(ParamChangeStore store, long pairId, Actor by, LocalDateTime at, String reason) {
        if (store.requestCancelPair(pairId, by, at, reason) == 0) {
            return 0;
        }
        return store.approveCancelPair(pairId, by.equals(ALICE) ? BOB : ALICE, at, null);
    }

    private List<ParamChange> insertedPair(ParamChangeStore store, LocalDateTime effectiveAt) {
        List<ParamChange> drafts = pairDrafts(effectiveAt);
        store.insertPair(drafts.get(0), List.of(drafts.get(1)), ParamNotice.Kind.REVIEW_PENDING);
        return drafts;
    }

    /** 把一张变更单摆到指定的状态上（只到待复核、待生效、已驳回、已撤回）。 */
    private List<ParamChange> pairInStatus(ParamChangeStore store, ParamChangeStatus status) {
        List<ParamChange> pair = insertedPair(store, T0.plusDays(1));
        long pairId = pair.get(0).changeId();
        switch (status) {
            case IN_REVIEW -> {
            }
            case PENDING_EFFECTIVE -> assertThat(store.approvePair(pairId, BOB, T0, null, T0.plusDays(1), null))
                    .isEqualTo(2);
            case REJECTED -> assertThat(store.rejectPair(pairId, BOB, T0, "不同意")).isEqualTo(2);
            case WITHDRAWN -> assertThat(store.withdrawPair(pairId, ALICE, T0)).isEqualTo(2);
            case EFFECTIVE -> {
                assertThat(store.approvePair(pairId, BOB, T0, null, T0.plusDays(1), null)).isEqualTo(2);
                assertThat(store.activate(pair.get(1).changeId(), T0.plusDays(1), 1)).isTrue();
                assertThat(store.activate(pairId, T0.plusDays(1), 1)).isTrue();
            }
            default -> throw new AssertionError(status);
        }
        assertThat(store.findPair(pairId)).extracting(ParamChange::status).containsExactly(status, status);
        return store.findPair(pairId);
    }

    @Test
    void 一起改_两条一起写进去_读回来都带着变更单标识_主的一条在前_通知只记在主的一条上() {
        ParamChangeStore store = store();
        ParamChange single = draft("disclosure.nMin", ParamChangeStatus.IN_REVIEW, null);
        store.insert(single, ParamNotice.Kind.REVIEW_PENDING);
        List<ParamChange> drafts = insertedPair(store, T0.plusDays(3));
        long pairId = drafts.get(0).changeId();
        long companionId = drafts.get(1).changeId();

        List<ParamChange> read = store.findPair(pairId);
        assertThat(read).extracting(ParamChange::changeId).containsExactly(pairId, companionId);
        assertThat(read).extracting(ParamChange::objectKey).containsExactly(PAIR_K, PAIR_BATCH);
        assertThat(read).allSatisfy(change -> {
            assertThat(change.pairId()).isEqualTo(pairId);
            assertThat(change.paired()).isTrue();
            assertThat(change.status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
            assertThat(change.submitter()).isEqualTo(ALICE);
            assertThat(change.submittedAt()).isEqualTo(T0);
            assertThat(change.effectiveAt()).isEqualTo(T0.plusDays(3));
            assertThat(change.afterValue()).isEqualTo("6");
            assertThat(change.reviewRequired()).isTrue();
        });
        assertThat(read.get(0).pairLead()).isTrue();
        assertThat(read.get(1).pairLead()).isFalse();
        assertThat(store.find(companionId).orElseThrow().pairId()).isEqualTo(pairId);
        assertThat(store.findInFlight(TYPE, PAIR_K).orElseThrow().changeId()).isEqualTo(pairId);
        assertThat(store.findInFlight(TYPE, PAIR_BATCH).orElseThrow().changeId()).isEqualTo(companionId);

        assertThat(store.noticePending(pairId)).contains(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(store.noticePending(companionId)).isEmpty();

        // 单项变更没有变更单标识；按变更单标识找不到它，也找不到不存在的
        assertThat(store.find(single.changeId()).orElseThrow().pairId()).isNull();
        assertThat(store.find(single.changeId()).orElseThrow().paired()).isFalse();
        assertThat(store.findPair(single.changeId())).isEmpty();
        assertThat(store.findPair(companionId)).isEmpty();
        assertThat(store.findPair(-1L)).isEmpty();
    }

    @Test
    void 一起改_两个对象里任何一个已有在途的变更_两条都写不进去() {
        for (String taken : List.of(PAIR_K, PAIR_BATCH)) {
            ParamChangeStore store = store();
            ParamChange existing = draft(taken, ParamChangeStatus.IN_REVIEW, null);
            store.insert(existing);
            List<ParamChange> drafts = pairDrafts(null);

            assertThatThrownBy(() -> store.insertPair(drafts.get(0), List.of(drafts.get(1)), ParamNotice.Kind.REVIEW_PENDING))
                    .as(taken).isInstanceOf(InFlightConflictException.class);

            assertThat(store.find(drafts.get(0).changeId())).as(taken).isEmpty();
            assertThat(store.find(drafts.get(1).changeId())).as(taken).isEmpty();
            assertThat(store.findPair(drafts.get(0).changeId())).isEmpty();
            assertThat(store.findInFlightOfType(TYPE)).extracting(ParamChange::changeId)
                    .containsExactly(existing.changeId());
            assertThat(store.findNoticePending(FAR, 10)).isEmpty();
        }
    }

    @Test
    void 一起改_在途的时候两个对象都占着_单项的和另一张都进不来_结束了才放开() {
        ParamChangeStore store = store();
        List<ParamChange> pair = insertedPair(store, null);
        long pairId = pair.get(0).changeId();

        assertThatThrownBy(() -> store.insert(draft(PAIR_K, ParamChangeStatus.IN_REVIEW, null)))
                .isInstanceOf(InFlightConflictException.class);
        assertThatThrownBy(() -> store.insert(draft(PAIR_BATCH, ParamChangeStatus.IN_REVIEW, null)))
                .isInstanceOf(InFlightConflictException.class);
        List<ParamChange> second = pairDrafts(null);
        assertThatThrownBy(() -> store.insertPair(second.get(0), List.of(second.get(1)), null))
                .isInstanceOf(InFlightConflictException.class);
        assertThat(store.find(second.get(0).changeId())).isEmpty();
        assertThat(store.find(second.get(1).changeId())).isEmpty();

        // 待生效的时候同样占着
        assertThat(store.approvePair(pairId, BOB, T0, null, T0.plusDays(1), null)).isEqualTo(2);
        assertThatThrownBy(() -> store.insert(draft(PAIR_BATCH, ParamChangeStatus.IN_REVIEW, null)))
                .isInstanceOf(InFlightConflictException.class);
        // 撤销以后两个对象都放开
        assertThat(cancelPair(store, pairId, BOB, T0, "再议")).isEqualTo(2);
        assertThat(store.findInFlightOfType(TYPE)).isEmpty();
        List<ParamChange> third = pairDrafts(null);
        store.insertPair(third.get(0), List.of(third.get(1)), null);
        assertThat(store.findInFlightOfType(TYPE)).hasSize(2);
    }

    @Test
    void 一起改_申请编号撞了_两条都写不进去() {
        ParamChangeStore store = store();
        ParamChange existing = draft("disclosure.nMin", ParamChangeStatus.IN_REVIEW, null);
        store.insert(existing);
        List<ParamChange> drafts = pairDrafts(null).stream()
                .map(draft -> draft.toBuilder().changeNo(existing.changeNo()).build()).toList();
        assertThatThrownBy(() -> store.insertPair(drafts.get(0), List.of(drafts.get(1)), null))
                .isInstanceOf(ChangeNoConflictException.class);
        assertThat(store.find(drafts.get(0).changeId())).isEmpty();
        assertThat(store.find(drafts.get(1).changeId())).isEmpty();
        assertThat(store.findInFlightOfType(TYPE)).hasSize(1);
    }

    @Test
    void 一起改_两条的变更单标识要对得上才收() {
        ParamChangeStore store = store();
        List<ParamChange> drafts = pairDrafts(null);
        ParamChange lead = drafts.get(0);
        ParamChange companion = drafts.get(1);
        // 主的一条的标识不是它自己；随行的一条没有标识、指着别的；两条是同一条
        assertThatThrownBy(() -> store.insertPair(lead.toBuilder().pairId(companion.changeId()).build(), List.of(companion),
                null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.insertPair(lead.toBuilder().pairId(null).build(), List.of(companion), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.insertPair(lead, List.of(companion.toBuilder().pairId(null).build()), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.insertPair(lead, List.of(companion.toBuilder().pairId(companion.changeId()).build()),
                null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.insertPair(lead, List.of(lead), null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(store.findInFlightOfType(TYPE)).isEmpty();
    }

    @Test
    void 一起改_复核通过_提交人自己的一行都改不到_别人的两行一起改_公告只记在主的一条上() {
        ParamChangeStore store = store();
        List<ParamChange> pair = insertedPair(store, T0.plusDays(3));
        long pairId = pair.get(0).changeId();
        long companionId = pair.get(1).changeId();

        assertThat(store.approvePair(pairId, ALICE, T0.plusHours(1), "自己", T0.plusDays(3),
                ParamNotice.Kind.ANNOUNCEMENT)).isZero();
        assertThat(store.findPair(pairId)).extracting(ParamChange::status)
                .containsExactly(ParamChangeStatus.IN_REVIEW, ParamChangeStatus.IN_REVIEW);
        assertThat(store.noticePending(pairId)).contains(ParamNotice.Kind.REVIEW_PENDING);
        // 按随行的那一条的标识改不到（变更单标识是主的一条的）
        assertThat(store.approvePair(companionId, BOB, T0, null, T0.plusDays(3), null)).isZero();

        assertThat(store.approvePair(pairId, BOB, T0.plusHours(1), "同意", T0.plusDays(3),
                ParamNotice.Kind.ANNOUNCEMENT)).isEqualTo(2);
        assertThat(store.findPair(pairId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
            assertThat(change.reviewer()).isEqualTo(BOB);
            assertThat(change.reviewedAt()).isEqualTo(T0.plusHours(1));
            assertThat(change.reviewComment()).isEqualTo("同意");
            assertThat(change.effectiveAt()).isEqualTo(T0.plusDays(3));
        });
        assertThat(store.noticePending(pairId)).contains(ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(store.noticePending(companionId)).isEmpty();
        assertThat(store.findNoticePending(FAR, 10)).extracting(pending -> pending.change().changeId())
                .containsExactly(pairId);
        // 再来一次改不到
        assertThat(store.approvePair(pairId, BOB, T0, null, T0.plusDays(3), null)).isZero();
        assertThat(store.noticePending(pairId)).contains(ParamNotice.Kind.ANNOUNCEMENT);
    }

    @Test
    void 一起改_驳回撤回撤销_两行一起改_在途的位置和没发的通知一起清掉() {
        ParamChangeStore store = store();
        List<ParamChange> rejected = insertedPair(store, null);
        long rejectedId = rejected.get(0).changeId();
        assertThat(store.rejectPair(rejectedId, ALICE, T0, "自己驳回")).isZero();
        assertThat(store.rejectPair(rejectedId, BOB, T0.plusHours(1), "不同意")).isEqualTo(2);
        assertThat(store.findPair(rejectedId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.REJECTED);
            assertThat(change.reviewer()).isEqualTo(BOB);
            assertThat(change.reviewComment()).isEqualTo("不同意");
            assertThat(change.reviewedAt()).isEqualTo(T0.plusHours(1));
        });
        assertThat(store.noticePending(rejectedId)).isEmpty();
        assertThat(store.findInFlightOfType(TYPE)).isEmpty();

        List<ParamChange> withdrawn = insertedPair(store, null);
        long withdrawnId = withdrawn.get(0).changeId();
        assertThat(store.withdrawPair(withdrawnId, BOB, T0)).isZero();
        assertThat(store.withdrawPair(withdrawnId, ALICE, T0.plusHours(2))).isEqualTo(2);
        assertThat(store.findPair(withdrawnId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
            assertThat(change.withdrawnBy()).isEqualTo(ALICE);
            assertThat(change.withdrawnAt()).isEqualTo(T0.plusHours(2));
        });
        assertThat(store.noticePending(withdrawnId)).isEmpty();
        assertThat(store.findInFlightOfType(TYPE)).isEmpty();

        List<ParamChange> cancelled = insertedPair(store, T0.plusDays(1));
        long cancelledId = cancelled.get(0).changeId();
        assertThat(cancelPair(store, cancelledId, BOB, T0, "还没复核")).isZero();
        assertThat(store.approvePair(cancelledId, BOB, T0, null, T0.plusDays(1), ParamNotice.Kind.ANNOUNCEMENT))
                .isEqualTo(2);
        assertThat(cancelPair(store, cancelledId, ALICE, T0.plusHours(3), "再议")).isEqualTo(2);
        assertThat(store.findPair(cancelledId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
            assertThat(change.withdrawnBy()).isEqualTo(ALICE);
            assertThat(change.withdrawReason()).isEqualTo("再议");
            assertThat(change.withdrawnAt()).isEqualTo(T0.plusHours(3));
        });
        assertThat(store.noticePending(cancelledId)).isEmpty();
        assertThat(store.findNoticePending(FAR, 10)).isEmpty();
        assertThat(store.findInFlightOfType(TYPE)).isEmpty();
        // 撤销了的到时间不生效
        assertThat(store.activate(cancelledId, T0.plusDays(1), 1)).isFalse();
        assertThat(store.findDue(T0.plusDays(2), 10)).isEmpty();
    }

    @Test
    void 一起改_每个转换只有从它的原状态出发才改得动() {
        for (ParamChangeStatus from : List.of(ParamChangeStatus.IN_REVIEW, ParamChangeStatus.PENDING_EFFECTIVE,
                ParamChangeStatus.REJECTED, ParamChangeStatus.WITHDRAWN, ParamChangeStatus.EFFECTIVE)) {
            boolean inReview = from == ParamChangeStatus.IN_REVIEW;
            boolean pending = from == ParamChangeStatus.PENDING_EFFECTIVE;

            ParamChangeStore store = store();
            long approve = pairInStatus(store, from).get(0).changeId();
            assertThat(store.approvePair(approve, BOB, T0, null, T0.plusDays(1), null)).as("复核 " + from)
                    .isEqualTo(inReview ? 2 : 0);

            store = store();
            long reject = pairInStatus(store, from).get(0).changeId();
            assertThat(store.rejectPair(reject, BOB, T0, "不同意")).as("驳回 " + from).isEqualTo(inReview ? 2 : 0);

            store = store();
            long withdraw = pairInStatus(store, from).get(0).changeId();
            assertThat(store.withdrawPair(withdraw, ALICE, T0)).as("撤回 " + from).isEqualTo(inReview ? 2 : 0);

            store = store();
            long cancel = pairInStatus(store, from).get(0).changeId();
            assertThat(cancelPair(store, cancel, ALICE, T0, "再议")).as("撤销 " + from).isEqualTo(pending ? 2 : 0);
            if (!pending) {
                assertThat(store.findPair(cancel)).extracting(ParamChange::status).containsExactly(from, from);
            }
        }
    }

    @Test
    void 一起改_只动自己这张变更单的两行_别的变更不受影响() {
        ParamChangeStore store = store();
        ParamChange single = draft("disclosure.nMin", ParamChangeStatus.IN_REVIEW, T0.plusDays(1));
        store.insert(single, ParamNotice.Kind.REVIEW_PENDING);
        List<ParamChange> pair = insertedPair(store, T0.plusDays(1));
        long pairId = pair.get(0).changeId();

        assertThat(store.approvePair(pairId, BOB, T0, null, T0.plusDays(1), null)).isEqualTo(2);
        assertThat(store.find(single.changeId()).orElseThrow().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(store.noticePending(single.changeId())).contains(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(cancelPair(store, pairId, BOB, T0, "再议")).isEqualTo(2);
        assertThat(store.find(single.changeId()).orElseThrow().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        // 按单项变更的标识调成对的方法，什么都改不到
        assertThat(store.approvePair(single.changeId(), BOB, T0, null, T0.plusDays(1), null)).isZero();
        assertThat(store.rejectPair(single.changeId(), BOB, T0, "不同意")).isZero();
        assertThat(store.withdrawPair(single.changeId(), ALICE, T0)).isZero();
        assertThat(store.find(single.changeId()).orElseThrow().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 一起改_到时间两条都在到期的清单里_各自生效各留版本() {
        ParamChangeStore store = store();
        List<ParamChange> pair = pairInStatus(store, ParamChangeStatus.PENDING_EFFECTIVE);
        long pairId = pair.get(0).changeId();
        long companionId = pair.get(1).changeId();

        assertThat(store.findDue(T0.plusDays(1).minusSeconds(1), 10)).isEmpty();
        assertThat(store.findDue(T0.plusDays(1), 10)).extracting(ParamChange::changeId)
                .containsExactlyInAnyOrder(pairId, companionId);
        assertThat(store.activate(companionId, T0.plusDays(1), 4)).isTrue();
        assertThat(store.activate(pairId, T0.plusDays(1), 2)).isTrue();
        assertThat(store.versions(TYPE, PAIR_K)).extracting(ParamChange::versionNo).containsExactly(2);
        assertThat(store.versions(TYPE, PAIR_BATCH)).extracting(ParamChange::versionNo).containsExactly(4);
        assertThat(store.versions(TYPE, PAIR_K).get(0).pairId()).isEqualTo(pairId);
        assertThat(store.versions(TYPE, PAIR_BATCH).get(0).pairId()).isEqualTo(pairId);
        assertThat(store.findInFlightOfType(TYPE)).isEmpty();
    }

    // ---------------------------------------------------------------- 一起改：三项、一个申请编号、撤销要复核

    private static final String PAIR_PRICE = "price.kPrice";

    /** 三项一起改的草稿：k 在前，后面是 k_价、最小回补批量；三行同一个申请编号。 */
    private List<ParamChange> tripleDrafts(LocalDateTime effectiveAt) {
        ParamChange lead = draft(PAIR_K, ParamChangeStatus.IN_REVIEW, effectiveAt);
        ParamChange price = draft(PAIR_PRICE, ParamChangeStatus.IN_REVIEW, effectiveAt);
        ParamChange batch = draft(PAIR_BATCH, ParamChangeStatus.IN_REVIEW, effectiveAt);
        return List.of(lead.toBuilder().pairId(lead.changeId()).build(),
                price.toBuilder().pairId(lead.changeId()).changeNo(lead.changeNo()).build(),
                batch.toBuilder().pairId(lead.changeId()).changeNo(lead.changeNo()).build());
    }

    private List<ParamChange> insertedTriple(ParamChangeStore store, LocalDateTime effectiveAt) {
        List<ParamChange> drafts = tripleDrafts(effectiveAt);
        store.insertPair(drafts.get(0), drafts.subList(1, 3), ParamNotice.Kind.REVIEW_PENDING);
        return drafts;
    }

    @Test
    void 一起改_三项_整张单一个申请编号_只有主的一行占着编号() {
        ParamChangeStore store = store();
        List<ParamChange> drafts = insertedTriple(store, T0.plusDays(3));
        long pairId = drafts.get(0).changeId();
        String changeNo = drafts.get(0).changeNo();

        List<ParamChange> read = store.findPair(pairId);
        assertThat(read).extracting(ParamChange::objectKey).containsExactly(PAIR_K, PAIR_PRICE, PAIR_BATCH);
        assertThat(read).extracting(ParamChange::changeNo).containsOnly(changeNo);
        assertThat(read).extracting(ParamChange::pairId).containsOnly(pairId);
        assertThat(read).extracting(ParamChange::pairLead).containsExactly(true, false, false);
        // 三行算一个编号：当天的序号只往下走一个
        String prefix = changeNo.substring(0, changeNo.lastIndexOf('-') + 1);
        assertThat(store.countByNoPrefix(prefix)).isEqualTo(1);
        // 这个编号别的变更用不了；编号不一样的照常进
        assertThatThrownBy(() -> store.insert(draft("disclosure.nMin", ParamChangeStatus.IN_REVIEW, null)
                .toBuilder().changeNo(changeNo).build())).isInstanceOf(ChangeNoConflictException.class);
        store.insert(draft("disclosure.nMin", ParamChangeStatus.IN_REVIEW, null));
        assertThat(store.countByNoPrefix(prefix)).isEqualTo(2);
        // 三个对象都占着
        for (String key : List.of(PAIR_K, PAIR_PRICE, PAIR_BATCH)) {
            assertThatThrownBy(() -> store.insert(draft(key, ParamChangeStatus.IN_REVIEW, null))).as(key)
                    .isInstanceOf(InFlightConflictException.class);
        }
        assertThat(store.noticePending(pairId)).contains(ParamNotice.Kind.REVIEW_PENDING);
        assertThat(store.noticePending(read.get(1).changeId())).isEmpty();
        assertThat(store.noticePending(read.get(2).changeId())).isEmpty();
    }

    @Test
    void 一起改_随行的只收一条或两条_申请编号要和主的一条相同() {
        ParamChangeStore store = store();
        List<ParamChange> drafts = tripleDrafts(null);
        ParamChange lead = drafts.get(0);
        ParamChange extra = draft("disclosure.nMin", ParamChangeStatus.IN_REVIEW, null).toBuilder()
                .pairId(lead.changeId()).changeNo(lead.changeNo()).build();
        assertThatThrownBy(() -> store.insertPair(lead, List.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.insertPair(lead, List.of(drafts.get(1), drafts.get(2), extra), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.insertPair(lead,
                List.of(drafts.get(1), drafts.get(2).toBuilder().changeNo("CHG-20261123-999").build()), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(store.findInFlightOfType(TYPE)).isEmpty();
        // 随行的第二条撞上在途的变更：三条都不写
        ParamChange existing = draft(PAIR_BATCH, ParamChangeStatus.IN_REVIEW, null);
        store.insert(existing);
        assertThatThrownBy(() -> store.insertPair(lead, drafts.subList(1, 3), ParamNotice.Kind.REVIEW_PENDING))
                .isInstanceOf(InFlightConflictException.class);
        assertThat(store.findPair(lead.changeId())).isEmpty();
        assertThat(store.findInFlightOfType(TYPE)).extracting(ParamChange::changeId)
                .containsExactly(existing.changeId());
    }

    @Test
    void 一起改_三项一起复核通过_一起申请撤销_申请人自己复核不了_另一人通过三行一起撤销() {
        ParamChangeStore store = store();
        List<ParamChange> drafts = tripleDrafts(T0.plusDays(8)).stream()
                .map(draft -> draft.toBuilder().announceDays(7).announceAt(T0.plusDays(1)).build()).toList();
        store.insertPair(drafts.get(0), drafts.subList(1, 3), ParamNotice.Kind.REVIEW_PENDING);
        long pairId = drafts.get(0).changeId();

        // 待复核的时候申请不了撤销
        assertThat(store.requestCancelPair(pairId, ALICE, T0, "还没复核")).isZero();
        assertThat(store.approvePair(pairId, BOB, T0, "同意", T0.plusDays(8), ParamNotice.Kind.ANNOUNCEMENT))
                .isEqualTo(3);
        assertThat(store.startAnnouncement(pairId, T0.plusDays(1))).isTrue();
        // 没申请撤销的时候复核不了撤销
        assertThat(store.approveCancelPair(pairId, BOB, T0, null)).isZero();
        assertThat(store.rejectCancelPair(pairId, BOB, T0, "x")).isZero();

        assertThat(store.requestCancelPair(pairId, ALICE, T0.plusDays(2), "再议")).isEqualTo(3);
        assertThat(store.findPair(pairId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
            assertThat(change.cancelRequest()).isEqualTo(new ParamCancelRequest(ParamCancelStatus.APPLIED, ALICE,
                    T0.plusDays(2), "再议", null, null, null));
        });
        assertThat(store.findInFlightOfType(TYPE)).hasSize(3);
        // 撤销申请的通知一张单只有一条，在主的一行上
        assertThat(store.findNoticePending(FAR, 10).stream()
                .filter(pending -> pending.kind() == ParamNotice.Kind.CANCEL_REVIEW_PENDING)
                .map(pending -> pending.change().changeId())).containsExactly(pairId);
        assertThat(store.requestCancelPair(pairId, BOB, T0.plusDays(2), "又来")).isZero();

        assertThat(store.approveCancelPair(pairId, ALICE, T0.plusDays(3), "自己通过")).isZero();
        assertThat(store.rejectCancelPair(pairId, ALICE, T0.plusDays(3), "自己驳回")).isZero();
        assertThat(store.findPair(pairId)).extracting(ParamChange::status)
                .containsOnly(ParamChangeStatus.CANCEL_REVIEW);

        assertThat(store.approveCancelPair(pairId, BOB, T0.plusDays(3), "同意撤销")).isEqualTo(3);
        assertThat(store.findPair(pairId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
            assertThat(change.withdrawnBy()).isEqualTo(ALICE);
            assertThat(change.withdrawReason()).isEqualTo("再议");
            assertThat(change.withdrawnAt()).isEqualTo(T0.plusDays(3));
            assertThat(change.cancelRequest()).isEqualTo(new ParamCancelRequest(ParamCancelStatus.APPROVED, ALICE,
                    T0.plusDays(2), "再议", BOB, T0.plusDays(3), "同意撤销"));
        });
        assertThat(store.findInFlightOfType(TYPE)).isEmpty();
        assertThat(store.findDue(FAR, 10)).isEmpty();
        // 公告开始发过：作废的通知只记在主的一行上
        assertThat(store.noticePending(pairId)).contains(ParamNotice.Kind.ANNOUNCE_VOID);
        assertThat(store.noticePending(drafts.get(1).changeId())).isEmpty();
        assertThat(store.noticePending(drafts.get(2).changeId())).isEmpty();
        assertThat(store.findNoticePending(FAR, 10)).extracting(pending -> pending.change().changeId())
                .containsExactly(pairId);
    }

    @Test
    void 一起改_驳回撤销_整张单回到待生效_到时间各行照常生效() {
        ParamChangeStore store = store();
        List<ParamChange> drafts = insertedTriple(store, T0.plusDays(1));
        long pairId = drafts.get(0).changeId();
        assertThat(store.approvePair(pairId, BOB, T0, null, T0.plusDays(1), null)).isEqualTo(3);
        assertThat(store.requestCancelPair(pairId, ALICE, T0.plusHours(1), "再议")).isEqualTo(3);

        assertThat(store.rejectCancelPair(pairId, BOB, T0.plusHours(2), "不同意撤销")).isEqualTo(3);
        assertThat(store.findPair(pairId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
            assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.REJECTED);
            assertThat(change.cancelRequest().reviewer()).isEqualTo(BOB);
            assertThat(change.cancelRequest().comment()).isEqualTo("不同意撤销");
        });
        assertThat(store.findDue(T0.plusDays(1), 10)).hasSize(3);

        // 再申请一次，到了生效时间：各行照常生效，撤销申请关闭
        assertThat(store.requestCancelPair(pairId, BOB, T0.plusHours(3), "再申请")).isEqualTo(3);
        int version = 0;
        for (ParamChange member : store.findPair(pairId)) {
            assertThat(store.activate(member.changeId(), ParamChangeStatus.CANCEL_REVIEW, T0.plusDays(1), ++version,
                    null)).isTrue();
        }
        assertThat(store.findPair(pairId)).allSatisfy(change -> {
            assertThat(change.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
            assertThat(change.cancelRequest().status()).isEqualTo(ParamCancelStatus.CLOSED);
            assertThat(change.cancelRequest().applicant()).isEqualTo(BOB);
        });
        assertThat(store.approveCancelPair(pairId, ALICE, T0.plusDays(2), null)).isZero();
    }
}
