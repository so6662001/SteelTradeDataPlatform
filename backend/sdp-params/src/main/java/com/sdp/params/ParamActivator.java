package com.sdp.params;

import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.common.params.event.ParamNotice;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 让到了生效时间的变更生效（SM-26 的“待生效 → 已生效”“撤销待复核 → 已生效”和“已生效 → 已被取代”）。由系统做，不是哪个人做的。
 *
 * <p>一条变更生效是一个事务里的三件事：这条变更改成“已生效”并得到版本号；这个对象原来生效的那一条改成“已被取代”；
 * 把新内容写进“此刻生效的内容”表。三件事一起成或者一起不成，所以读参数的一方不会读到半截。
 * 登记了 {@link ParamChangeFollowUp} 的对象还有第四件：同一个事务里把该跟着改的别的内容改掉。
 * 第一件是带条件的更新（状态没变、生效时间已经到了），多个实例同时做、或者正好有人在撤销，只有一个能成。
 *
 * <p>撤销待复核的变更到了生效时间照常生效（业务方 2026-12-01 确认，OQ-063、OQ-295）：生效的同一条语句里把撤销申请关掉，
 * 审计里多记一条“撤销申请关闭”，不通知下游。和“复核通过撤销”抢同一行，谁先改到算谁的。
 *
 * <p>关闭了提前公告的变更，生效的同一条语句里记上“生效时通知”的标记，由发通知的任务通知全部下游。
 *
 * <p>“一起改”的变更单（{@link ParamPairChanges}）是两条或三条变更，在同一个事务里一起生效、各得各的版本号；
 * 任何一条改不动，都不生效。不会有只生效一部分的时刻。
 */
public final class ParamActivator {

    /** 审计里记的任务名。 */
    public static final String TASK_NAME = "param-activation";

    private static final Logger log = LoggerFactory.getLogger(ParamActivator.class);
    private static final int BATCH = 100;

    private final ChangeTypeRegistry types;
    private final ParamChangeStore changes;
    private final EffectiveStores effective;
    private final AuditLogger audit;
    private final TransactionTemplate bizTransaction;
    private final ParamEventPublisher events;
    private final ParamClock clock;

    public ParamActivator(ChangeTypeRegistry types, ParamChangeStore changes, EffectiveStores effective,
            AuditLogger audit, TransactionTemplate bizTransaction, ParamEventPublisher events, ParamClock clock) {
        this.types = types;
        this.changes = changes;
        this.effective = effective;
        this.audit = audit;
        this.bizTransaction = bizTransaction;
        this.events = events;
        this.clock = clock;
    }

    /** 业务库的事务。“一起改”的几条变更一起改状态时也用它。 */
    TransactionTemplate bizTransaction() {
        return bizTransaction;
    }

    /**
     * 把现在到了生效时间的变更都生效掉。一条出错不影响别的，下一轮再试。
     *
     * @return 这一轮生效了几条
     */
    public int activateDue() {
        List<ParamChange> due = changes.findDue(clock.now(), BATCH);
        int activated = 0;
        for (ParamChange change : due) {
            try {
                activated += activateCount(change.changeId());
            } catch (RuntimeException e) {
                log.error("变更 {} 生效失败，下一轮再试", change.changeNo(), e);
            }
        }
        return activated;
    }

    /**
     * 让一条变更生效。还没到生效时间、已经不在等生效（被撤销了、别的实例已经做了）的不动。
     * 这一条是“一起改”的变更单里的一条时，整张单一起生效。
     *
     * @return 是不是这一次调用让它生效的
     */
    public boolean activate(long changeId) {
        return activateCount(changeId) > 0;
    }

    /** 同上，返回这一次调用让几条变更生效了：一起改的变更单一次生效几条；轮到别的几条时它们已经生效，不会再数一遍。 */
    private int activateCount(long changeId) {
        Optional<ParamChange> found = changes.find(changeId);
        if (found.isPresent() && found.get().paired()) {
            return activatePair(found.get().pairId());
        }
        LocalDateTime now = clock.now();
        if (found.isEmpty() || !found.get().status().awaitingEffect()
                || found.get().effectiveAt() == null || found.get().effectiveAt().isAfter(now)) {
            return 0;
        }
        ParamChange change = found.get();
        ReviewableChangeType type = types.require(change.paramType());
        ParamEffectiveStore store = effective.of(change.paramType());
        try {
            AuditActors.runAs(AuditActor.system(TASK_NAME), () -> closingCancel(type, change, null, () -> audit.run(
                    // 版本号要到事务里才知道，先按没有版本号记“开始”，事务里再补上
                    ParamAudit.event(type, change, "变更到时间生效").reason(change.reason())
                            .before(ParamAudit.before(type, change, null))
                            .after(ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, null)).build(),
                    operation -> bizTransaction.executeWithoutResult(
                            status -> activateMember(type, store, change, null, true, now, operation)))));
        } catch (BizException e) {
            if (e.errorCode() == CommonErrorCode.STATE_CONFLICT) {
                return 0;
            }
            throw e;
        }
        events.publish(ParamChangeEventType.ACTIVATED, change, null, now);
        return 1;
    }

    /**
     * 让一张“一起改”的变更单生效：一个事务里，各条变更各做单项变更生效时的那三件事。
     * 先做 k_价、最小回补批量，最后做格子阈值 k，和几条单项变更先后生效的顺序一样；事务外面看不到中间的样子。
     *
     * <p>动手之前在事务里再看一遍约束〔自行决定〕：按变更单上的新值和别的参数此刻生效的值算，已经不成立的不生效，
     * 各条都留在原来的状态（下一轮再试，也可以在生效前撤销）。正常情况下不会走到：提交和复核时已经对别的参数现行的值、
     * 在途的值都查过。
     */
    private int activatePair(long pairId) {
        List<ParamChange> members = changes.findPair(pairId);
        if (!ParamPairChanges.complete(members)) {
            log.error("一起改的变更单 {} 的数据不完整，不生效", pairId);
            return 0;
        }
        LocalDateTime now = clock.now();
        ParamChange lead = members.get(0);
        for (ParamChange member : members) {
            // 整张单的状态应当一样（都是待生效，或者都是撤销待复核）；不一样的不动
            if (!member.status().awaitingEffect() || member.status() != lead.status()
                    || member.effectiveAt() == null || member.effectiveAt().isAfter(now)) {
                return 0;
            }
        }
        ReviewableChangeType type = types.require(lead.paramType());
        ParamEffectiveStore store = effective.of(lead.paramType());
        // 随行的各条在前，主的一条（k）最后
        List<ParamChange> order = new ArrayList<>(members.subList(1, members.size()));
        order.add(lead);
        Map<Long, AuditOperation> operations = new HashMap<>();
        Runnable work = () -> bizTransaction.executeWithoutResult(status -> {
            checkPairStillHolds(type, store, members);
            for (ParamChange member : order) {
                activateMember(type, store, member, lead.changeNo(), member.pairLead(), now,
                        operations.get(member.changeId()));
            }
        });
        // 留痕一条变更一条，主的一条在最外面；撤销申请随之关闭的再各包一层
        for (ParamChange member : order) {
            Runnable inner = work;
            work = () -> closingCancel(type, member, lead.changeNo(), () -> audit.run(
                    pairActivationEvent(type, member), operation -> {
                        operations.put(member.changeId(), operation);
                        inner.run();
                    }));
        }
        try {
            AuditActors.runAs(AuditActor.system(TASK_NAME), work);
        } catch (BizException e) {
            if (e.errorCode() == CommonErrorCode.STATE_CONFLICT) {
                return 0;
            }
            throw e;
        }
        for (ParamChange member : order) {
            events.publish(ParamChangeEventType.ACTIVATED, member, null, now);
        }
        return members.size();
    }

    /**
     * 变更是从撤销待复核生效的：外面多记一条“撤销申请关闭”的留痕（业务方确认：自动关闭并记入审计，不通知下游）。
     * 关闭本身和生效在同一条语句里，这里只管留痕；里面没做成（变更刚被撤销了），这一条也记成没成。
     */
    private void closingCancel(ReviewableChangeType type, ParamChange change, String pairNo, Runnable activation) {
        if (change.status() != ParamChangeStatus.CANCEL_REVIEW) {
            activation.run();
            return;
        }
        String what = "撤销申请关闭（变更已按原定时间生效）";
        audit.run((pairNo == null ? ParamAudit.event(type, change, what) : ParamPairChanges.pairEvent(type, change, what))
                .reason(ParamCancelStatus.CLOSED_NOTE)
                .before(ParamAudit.cancel(change.status(), ParamCancelStatus.APPLIED, pairNo))
                .after(ParamAudit.cancelClosed(pairNo)).build(),
                operation -> activation.run());
    }

    private static AuditEvent pairActivationEvent(ReviewableChangeType type, ParamChange change) {
        return ParamPairChanges.pairEvent(type, change, "变更到时间生效").reason(change.reason())
                .before(ParamAudit.before(type, change, null))
                .after(ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, null)).build();
    }

    /**
     * 事务里让一条变更生效：改状态、取代原来生效的、写进此刻生效的内容。
     *
     * @param carriesNotice 待发的通知记不记在这一行上：单项变更和变更单里主的一条是，随行的各条不是
     */
    private void activateMember(ReviewableChangeType type, ParamEffectiveStore store, ParamChange change,
            String pairNo, boolean carriesNotice, LocalDateTime now, AuditOperation operation) {
        Optional<EffectiveContent> current = store.find(change.paramType(), change.objectKey());
        int versionNo = current.map(EffectiveContent::versionNo).orElse(0) + 1;
        // 关闭了提前公告的变更在生效时通知全部下游
        ParamNotice.Kind notice = carriesNotice && change.announceOff() && type.announces(change.objectKey())
                ? ParamNotice.Kind.EFFECTIVE_NOTICE : null;
        if (!changes.activate(change.changeId(), change.status(), now, versionNo, notice)) {
            // 刚才还在等生效，现在改不动：被撤销了，或者别的实例抢先做了。抛出去，事务回滚，一张单里别的各条也不生效
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        changes.supersede(change.paramType(), change.objectKey(), change.changeId(), now);
        store.put(new EffectiveContent(change.paramType(), change.objectKey(), versionNo, change.afterValue(), now,
                change.changeId()), now);
        // 同一个事务里把该跟着改的改掉（例如整周期默认值改粗，单独设得更细的大类一起变粗）：按这一刻的实际情况算
        ParamChangeImpact followedUp = types.onActivated(change, versionNo, now);
        operation.before(ParamAudit.before(type, change, versionNo - 1));
        operation.after(ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, versionNo, pairNo, followedUp));
    }

    private static void checkPairStillHolds(ReviewableChangeType type, ParamEffectiveStore store,
            List<ParamChange> members) {
        Map<String, String> sheet = new HashMap<>();
        members.forEach(member -> sheet.put(member.objectKey(), member.afterValue()));
        Function<String, Optional<String>> current = other -> store.find(type.code(), other)
                .map(EffectiveContent::value).or(() -> type.defaultValue(other));
        for (ParamChange member : members) {
            type.check(new ParamPairCheck(member.objectKey(), sheet, current, other -> Optional.empty()));
        }
    }
}
