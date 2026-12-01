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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 让到了生效时间的变更生效（SM-26 的“待生效 → 已生效”和“已生效 → 已被取代”）。由系统做，不是哪个人做的。
 *
 * <p>一条变更生效是一个事务里的三件事：这条变更改成“已生效”并得到版本号；这个对象原来生效的那一条改成“已被取代”；
 * 把新内容写进“此刻生效的内容”表。三件事一起成或者一起不成，所以读参数的一方不会读到半截。
 * 第一件是带条件的更新（状态还是待生效、生效时间已经到了），多个实例同时做、或者正好有人在撤销，只有一个能成。
 *
 * <p>“两项一起改”的变更单（{@link ParamPairChanges}）是两条变更，两条在同一个事务里一起生效、各得各的版本号；
 * 任何一条改不动，两条都不生效。不会有只生效一条的时刻。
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

    /** 业务库的事务。“两项一起改”的两条变更一起改状态时也用它。 */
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
                if (activate(change.changeId())) {
                    // 两项一起改的变更单一次生效两条；轮到另一条时它已经生效了，不会再数一遍
                    activated += change.paired() ? 2 : 1;
                }
            } catch (RuntimeException e) {
                log.error("变更 {} 生效失败，下一轮再试", change.changeNo(), e);
            }
        }
        return activated;
    }

    /**
     * 让一条变更生效。还没到生效时间、已经不是待生效（被撤销了、别的实例已经做了）的不动。
     * 这一条是“两项一起改”的变更单里的一条时，两条一起生效。
     *
     * @return 是不是这一次调用让它生效的
     */
    public boolean activate(long changeId) {
        Optional<ParamChange> found = changes.find(changeId);
        if (found.isPresent() && found.get().paired()) {
            return activatePair(found.get().pairId());
        }
        LocalDateTime now = clock.now();
        if (found.isEmpty() || found.get().status() != ParamChangeStatus.PENDING_EFFECTIVE
                || found.get().effectiveAt() == null || found.get().effectiveAt().isAfter(now)) {
            return false;
        }
        ParamChange change = found.get();
        ReviewableChangeType type = types.require(change.paramType());
        ParamEffectiveStore store = effective.of(change.paramType());
        try {
            AuditActors.runAs(AuditActor.system(TASK_NAME), () -> audit.run(
                    // 版本号要到事务里才知道，先按没有版本号记“开始”，事务里再补上
                    ParamAudit.event(type, change, "变更到时间生效").reason(change.reason())
                            .before(ParamAudit.before(type, change, null))
                            .after(ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, null)).build(),
                    operation -> bizTransaction.executeWithoutResult(status -> {
                        Optional<EffectiveContent> current = store.find(change.paramType(), change.objectKey());
                        int versionNo = current.map(EffectiveContent::versionNo).orElse(0) + 1;
                        if (!changes.activate(changeId, now, versionNo)) {
                            // 刚才还是待生效，现在改不动：被撤销了，或者别的实例抢先做了
                            throw new BizException(CommonErrorCode.STATE_CONFLICT);
                        }
                        changes.supersede(change.paramType(), change.objectKey(), changeId, now);
                        store.put(new EffectiveContent(change.paramType(), change.objectKey(), versionNo,
                                change.afterValue(), now, changeId), now);
                        operation.before(ParamAudit.before(type, change, versionNo - 1));
                        operation.after(ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, versionNo));
                    })));
        } catch (BizException e) {
            if (e.errorCode() == CommonErrorCode.STATE_CONFLICT) {
                return false;
            }
            throw e;
        }
        events.publish(ParamChangeEventType.ACTIVATED, change, null, now);
        return true;
    }

    /**
     * 让一张“两项一起改”的变更单生效：一个事务里，两条变更各做单项变更生效时的那三件事。
     * 先做最小回补批量、再做格子阈值 k，和两条单项变更先后生效的顺序一样；事务外面看不到中间的样子。
     *
     * <p>动手之前在事务里再看一遍约束〔自行决定〕：按两条的新值和别的参数此刻生效的值算，已经不成立的不生效，
     * 两条都留在待生效（下一轮再试，也可以在生效前撤销）。正常情况下不会走到：提交和复核时已经对别的参数现行的值、
     * 在途的值都查过。
     */
    private boolean activatePair(long pairId) {
        List<ParamChange> members = changes.findPair(pairId);
        if (!ParamPairChanges.complete(members)) {
            log.error("两项一起改的变更单 {} 的数据不完整，不生效", pairId);
            return false;
        }
        LocalDateTime now = clock.now();
        for (ParamChange member : members) {
            if (member.status() != ParamChangeStatus.PENDING_EFFECTIVE || member.effectiveAt() == null
                    || member.effectiveAt().isAfter(now)) {
                return false;
            }
        }
        ParamChange lead = members.get(0);
        ParamChange companion = members.get(1);
        ReviewableChangeType type = types.require(lead.paramType());
        ParamEffectiveStore store = effective.of(lead.paramType());
        try {
            AuditActors.runAs(AuditActor.system(TASK_NAME), () -> audit.run(
                    pairActivationEvent(type, lead),
                    leadOperation -> audit.run(
                            pairActivationEvent(type, companion),
                            companionOperation -> bizTransaction.executeWithoutResult(status -> {
                                checkPairStillHolds(type, store, lead, companion);
                                activateMember(type, store, companion, lead.changeNo(), now, companionOperation);
                                activateMember(type, store, lead, lead.changeNo(), now, leadOperation);
                            }))));
        } catch (BizException e) {
            if (e.errorCode() == CommonErrorCode.STATE_CONFLICT) {
                return false;
            }
            throw e;
        }
        events.publish(ParamChangeEventType.ACTIVATED, companion, null, now);
        events.publish(ParamChangeEventType.ACTIVATED, lead, null, now);
        return true;
    }

    private static AuditEvent pairActivationEvent(ReviewableChangeType type, ParamChange change) {
        return ParamPairChanges.pairEvent(type, change, "变更到时间生效").reason(change.reason())
                .before(ParamAudit.before(type, change, null))
                .after(ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, null)).build();
    }

    private void activateMember(ReviewableChangeType type, ParamEffectiveStore store, ParamChange change,
            String pairNo, LocalDateTime now, AuditOperation operation) {
        Optional<EffectiveContent> current = store.find(change.paramType(), change.objectKey());
        int versionNo = current.map(EffectiveContent::versionNo).orElse(0) + 1;
        if (!changes.activate(change.changeId(), now, versionNo)) {
            // 这一条改不动（被撤销了，或者别的实例抢先做了）：抛出去，事务回滚，另一条也不生效
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        changes.supersede(change.paramType(), change.objectKey(), change.changeId(), now);
        store.put(new EffectiveContent(change.paramType(), change.objectKey(), versionNo, change.afterValue(), now,
                change.changeId()), now);
        operation.before(ParamAudit.before(type, change, versionNo - 1));
        operation.after(ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, versionNo, pairNo));
    }

    private static void checkPairStillHolds(ReviewableChangeType type, ParamEffectiveStore store, ParamChange lead,
            ParamChange companion) {
        Function<String, Optional<String>> current = other -> store.find(type.code(), other)
                .map(EffectiveContent::value).or(() -> type.defaultValue(other));
        type.check(new ParamPairCheck(lead.objectKey(), lead.afterValue(), companion.objectKey(),
                companion.afterValue(), current, other -> Optional.empty()));
        type.check(new ParamPairCheck(companion.objectKey(), companion.afterValue(), lead.objectKey(),
                lead.afterValue(), current, other -> Optional.empty()));
    }
}
