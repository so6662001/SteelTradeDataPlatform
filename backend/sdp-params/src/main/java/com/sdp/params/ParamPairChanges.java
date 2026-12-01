package com.sdp.params;

import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamConstraint;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.params.ParamChangeStore.ChangeNoConflictException;
import com.sdp.params.ParamChangeStore.InFlightConflictException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * “两项一起改”：一张变更单同时调大格子阈值 k（disclosure.k）和最小回补批量（disclosure.minBackfillBatch）。
 *
 * <p>为什么要有它：两个参数之间有约束“最小回补批量不能小于 k”，单项变更要求和对方现行的值、在途的值都满足。
 * 两个值相等的时候（默认就是 5 和 5）想把 k 调大，只能先单独调大最小回补批量、等它生效，再调 k，分两步。
 * 这里让一张变更单带两个新值，两个新值互相比，一次复核、一起生效。约束本身一条也不放宽。
 *
 * <p>怎么落的：一张变更单就是参数中心里的两条平台参数变更（主的一条是 k，随行的一条是最小回补批量），
 * 用 pair_id 连在一起。两条各占各的在途键，所以“同一个对象同时只能有一条在途的变更”照旧由数据库的唯一索引挡住；
 * 别的参数检查约束时照旧看得到在途的 k；版本历史、此刻生效的内容、缓存、快照都不用改。
 * 两条一起动：提交是一条语句写两行，复核、驳回、撤回、撤销是一个事务里一条语句改两行，改到的不是两行就整个不算；
 * 生效在 {@link ParamActivator} 的一个事务里。
 *
 * <p>只用于收紧：k 的新值要比现行的大；最小回补批量的新值要比现行的大〔自行决定：不变的不收，直接走 k 的单项变更〕，
 * 并且不小于 k 的新值。调小仍然走各自的单项变更和原来的规则（放宽要公告、要满足约束）。
 */
final class ParamPairChanges {

    /** 主的一条：格子阈值 k。 */
    static final String LEAD_KEY = PlatformParams.DISCLOSURE_K.code();
    /** 随行的一条：最小回补批量。 */
    static final String COMPANION_KEY = PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.code();
    /** 单独调大 k 被“最小回补批量不能小于 k”拦住时，接在原来的提示后面的一句。 */
    static final String SINGLE_K_HINT = "。可以用“两项一起改”，在一张变更单里同时调大 k 和最小回补批量";
    /** k 和最小回补批量之间那条约束的提示，取自约束的定义，不在这里另抄一份。 */
    private static final String PAIR_CONSTRAINT_MESSAGE = PlatformParams.constraints().stream()
            .filter(constraint -> constraint.involves(PlatformParams.DISCLOSURE_K)
                    && constraint.involves(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH))
            .map(ParamConstraint::message)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("没有找到 k 和最小回补批量之间的约束"));

    private static final int NUMBER_ATTEMPTS = 8;
    private static final DateTimeFormatter NUMBER_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Logger log = LoggerFactory.getLogger(ParamPairChanges.class);

    /** 一张变更单的两条变更。 */
    record Members(ParamChange lead, ParamChange companion) {

        long pairId() {
            return lead.changeId();
        }

        List<ParamChange> both() {
            return List.of(lead, companion);
        }

        boolean allIn(ParamChangeStatus status) {
            return lead.status() == status && companion.status() == status;
        }
    }

    private final ChangeTypeRegistry types;
    private final ParamChangeStore changes;
    private final EffectiveStores effective;
    private final IdGenerator ids;
    private final AuditLogger audit;
    private final ParamEventPublisher events;
    private final ParamActivator activator;
    private final ParamNoticeDispatcher notices;
    private final ParamClock clock;
    private final TransactionTemplate bizTransaction;

    ParamPairChanges(ChangeTypeRegistry types, ParamChangeStore changes, EffectiveStores effective, IdGenerator ids,
            AuditLogger audit, ParamEventPublisher events, ParamActivator activator, ParamNoticeDispatcher notices,
            ParamClock clock) {
        this.types = types;
        this.changes = changes;
        this.effective = effective;
        this.ids = ids;
        this.audit = audit;
        this.events = events;
        this.activator = activator;
        this.notices = notices;
        this.clock = clock;
        this.bizTransaction = activator.bizTransaction();
    }

    // ---------------------------------------------------------------- 提交

    /** 提交一张变更单。返回主的一条。 */
    ParamChange submit(PairSubmitCommand command, CurrentUser user) {
        ReviewableChangeType type = types.require(PlatformParams.CHANGE_TYPE);
        for (String key : List.of(LEAD_KEY, COMPANION_KEY)) {
            ChangeAccess access = type.access(key);
            Permissions.require(access.feature(), AccessLevel.OPERATE, access.submitAction());
        }

        String reason = ParamChangeService.requiredText(command.reason(), "请填写变更原因");
        String rawLead = requiredValue(command.kValue(), "请填写格子阈值 k 的新值");
        String rawCompanion = requiredValue(command.minBackfillBatchValue(), "请填写最小回补批量的新值");
        if (command.effectiveMode() == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "请选择生效方式");
        }
        String leadAfter = type.normalize(LEAD_KEY, rawLead);
        String companionAfter = type.normalize(COMPANION_KEY, rawCompanion);
        String leadBefore = currentValue(type, LEAD_KEY);
        String companionBefore = currentValue(type, COMPANION_KEY);

        // 只用于收紧。方向照参数自己的定义判（两个参数都是调大为收紧），不在这里另写一套比大小
        ChangeDirection leadDirection = type.direction(LEAD_KEY, leadBefore, leadAfter);
        if (leadDirection != ChangeDirection.TIGHTEN) {
            throw new BizException(ParamErrorCode.PAIR_NOT_TIGHTENING,
                    "两项一起改只用于调大格子阈值 k：k 的新值要大于现行的值。调小 k 请提交 k 的单项变更");
        }
        ChangeDirection companionDirection = type.direction(COMPANION_KEY, companionBefore, companionAfter);
        if (companionBefore.equals(companionAfter)) {
            throw new BizException(ParamErrorCode.VALUE_UNCHANGED,
                    "最小回补批量的新值和现行的值一样：只调大 k 请提交 k 的单项变更");
        }
        if (companionDirection != ChangeDirection.TIGHTEN) {
            throw new BizException(ParamErrorCode.PAIR_NOT_TIGHTENING,
                    "两项一起改里最小回补批量的新值不能小于现行的值。调小最小回补批量请提交它的单项变更");
        }

        LocalDateTime now = clock.now();
        SubmitCommand leadCommand = new SubmitCommand(type.code(), LEAD_KEY, leadAfter, reason,
                command.effectiveMode(), command.effectiveAt(), command.announceDays());
        SubmitCommand companionCommand = new SubmitCommand(type.code(), COMPANION_KEY, companionAfter, reason,
                command.effectiveMode(), command.effectiveAt(), command.announceDays());
        LocalDateTime effectiveAt = ParamChangeService.effectiveAt(leadCommand, now);
        // 公告天数两条各按各的规则算，取多的那个：哪一条也不比它单独提交时公告得少
        int announceDays = Math.max(
                ParamChangeService.announceDays(type, LEAD_KEY, leadDirection, leadCommand, effectiveAt, now),
                ParamChangeService.announceDays(type, COMPANION_KEY, companionDirection, companionCommand,
                        effectiveAt, now));

        if (changes.findInFlight(type.code(), LEAD_KEY).isPresent()
                || changes.findInFlight(type.code(), COMPANION_KEY).isPresent()) {
            throw inFlight(null);
        }
        check(type, leadAfter, companionAfter);

        long pairId = ids.nextId();
        ParamChange leadDraft = draft(type, LEAD_KEY, leadBefore, leadAfter, leadDirection, pairId)
                .changeId(pairId).reason(reason).effectiveMode(command.effectiveMode()).effectiveAt(effectiveAt)
                .announceDays(announceDays).submitter(Actor.of(user)).submittedAt(now).build();
        ParamChange companionDraft = draft(type, COMPANION_KEY, companionBefore, companionAfter, companionDirection,
                pairId)
                .changeId(ids.nextId()).reason(reason).effectiveMode(command.effectiveMode())
                .effectiveAt(effectiveAt).announceDays(announceDays).submitter(Actor.of(user)).submittedAt(now)
                .build();

        ParamChangeStatus status = ParamTransition.SUBMIT.to();
        Members saved = audit.call(
                submitEvent(type, leadDraft, reason, status),
                leadOperation -> audit.call(
                        submitEvent(type, companionDraft, reason, status),
                        companionOperation -> {
                            Members inserted = insertWithNumbers(type, leadDraft, companionDraft, now);
                            String pairNo = inserted.lead().changeNo();
                            leadOperation.refNo(inserted.lead().changeNo());
                            leadOperation.after(ParamAudit.after(type, inserted.lead(), status, null, pairNo));
                            companionOperation.refNo(inserted.companion().changeNo());
                            companionOperation.after(
                                    ParamAudit.after(type, inserted.companion(), status, null, pairNo));
                            return inserted;
                        }));

        for (ParamChange change : saved.both()) {
            events.publish(ParamChangeEventType.SUBMITTED, change, user.userId(), now);
        }
        notices.dispatchNow(saved.pairId(), ParamNotice.Kind.REVIEW_PENDING);
        return saved.lead();
    }

    private static String requiredValue(String value, String missing) {
        if (value == null || value.isBlank()) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, missing);
        }
        if (value.length() > ParamChangeService.MAX_VALUE) {
            throw new BizException(ParamErrorCode.VALUE_INVALID,
                    "内容太长，最多 " + ParamChangeService.MAX_VALUE + " 个字符");
        }
        return value;
    }

    private ParamChange.Builder draft(ReviewableChangeType type, String objectKey, String before, String after,
            ChangeDirection direction, long pairId) {
        return ParamChange.builder()
                .paramType(type.code())
                .objectKey(objectKey)
                .objectName(ParamChangeService.limit(type.objectName(objectKey), ParamChangeService.MAX_OBJECT_NAME))
                .beforeValue(before)
                .afterValue(after)
                .beforeLabel(ParamChangeService.limit(type.describe(objectKey, before), ParamChangeService.MAX_TEXT))
                .afterLabel(ParamChangeService.limit(type.describe(objectKey, after), ParamChangeService.MAX_TEXT))
                .direction(direction)
                // 一张变更单一律要另一个人复核，不看两个参数各自的设置
                .reviewRequired(true)
                .status(ParamTransition.SUBMIT.to())
                .pairId(pairId);
    }

    /** 申请编号要写进去以后才知道，先按没有编号记“开始”，写进去以后再补上。 */
    private AuditEvent submitEvent(ReviewableChangeType type, ParamChange draft, String reason,
            ParamChangeStatus status) {
        return pairEvent(type, draft, "提交变更").reason(reason)
                .before(ParamAudit.before(type, draft, null))
                .after(ParamAudit.after(type, draft, status, null)).build();
    }

    /**
     * 两条变更的申请编号是当日连着的两个序号，主的一条在前；变更单编号就是主的一条的申请编号〔自行决定〕。
     * 序号的算法和撞号重试照单项变更。
     */
    private Members insertWithNumbers(ReviewableChangeType type, ParamChange leadDraft, ParamChange companionDraft,
            LocalDateTime now) {
        String prefix = type.numberPrefix() + "-" + now.toLocalDate().format(NUMBER_DATE) + "-";
        for (int attempt = 0; attempt < NUMBER_ATTEMPTS; attempt++) {
            int sequence = changes.countByNoPrefix(prefix) + 1;
            ParamChange lead = leadDraft.toBuilder().changeNo(prefix + String.format("%02d", sequence)).build();
            ParamChange companion = companionDraft.toBuilder()
                    .changeNo(prefix + String.format("%02d", sequence + 1)).build();
            try {
                // 待复核的通知一张变更单只发一条，记在主的一条上
                changes.insertPair(lead, companion, ParamNotice.Kind.REVIEW_PENDING);
                return new Members(lead, companion);
            } catch (ChangeNoConflictException e) {
                // 换下一个序号再试
            } catch (InFlightConflictException e) {
                throw inFlight(e);
            }
        }
        throw new BizException(CommonErrorCode.SERVICE_UNAVAILABLE, "现在提交的人太多，请稍后再试");
    }

    private static BizException inFlight(Exception cause) {
        return new BizException(ParamErrorCode.CHANGE_IN_FLIGHT,
                "格子阈值 k 或最小回补批量已经有一条在途的变更，要等它生效、被驳回或者撤回以后才能提交两项一起改", cause);
    }

    /**
     * k 的单项变更提交时被约束拦住的，要不要在提示后面接一句“可以用两项一起改”（PG-O11）。只有这一种情形接：
     * 拦住它的是“最小回补批量不能小于 k”这一条（别的约束先查，先拦住的提示不动），并且最小回补批量此刻没有在途的变更
     * （有的话两项一起改也提交不了，不指一条走不通的路）。只改提示：拦不拦、什么错误码都照原来的。
     * 最小回补批量的单项变更、两项一起改自己的检查、复核时的再查都不经过这里。
     */
    BizException withPairHint(ReviewableChangeType type, String objectKey, BizException rejected) {
        if (!PlatformParams.CHANGE_TYPE.equals(type.code()) || !LEAD_KEY.equals(objectKey)
                || rejected.errorCode() != ParamErrorCode.CONSTRAINT_CONFLICT
                || !PAIR_CONSTRAINT_MESSAGE.equals(rejected.getMessage())
                || changes.findInFlight(type.code(), COMPANION_KEY).isPresent()) {
            return rejected;
        }
        return new BizException(ParamErrorCode.CONSTRAINT_CONFLICT, PAIR_CONSTRAINT_MESSAGE + SINGLE_K_HINT, rejected);
    }

    // ---------------------------------------------------------------- 复核、驳回

    /** 复核通过：两条一起进入待生效。 */
    void approve(ParamChange member, String comment, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        requireReviewer(type, pair, user, "复核通过");
        String opinion = ParamChangeService.optionalText(comment);
        LocalDateTime now = clock.now();
        ParamChange lead = pair.lead();
        LocalDateTime effectiveAt;
        if (lead.effectiveMode() == EffectiveMode.ON_APPROVAL) {
            effectiveAt = now;
        } else {
            effectiveAt = lead.effectiveAt();
            if (!effectiveAt.isAfter(now) || effectiveAt.isBefore(now.plusDays(lead.announceDays()))) {
                throw new BizException(ParamErrorCode.EFFECTIVE_TIME_TOO_CLOSE);
            }
        }
        check(type, lead.afterValue(), pair.companion().afterValue());

        Actor reviewer = Actor.of(user);
        // 生效前公告一张变更单只发一次，记在主的一条上
        ParamNotice.Kind notice = announces(type) ? ParamNotice.Kind.ANNOUNCEMENT : null;
        audited(type, pair, "复核通过", opinion, ParamTransition.APPROVE.to(), () -> moveBoth(pair,
                () -> changes.approvePair(pair.pairId(), reviewer, now, opinion, effectiveAt, notice),
                () -> lostRace(pair.pairId(), user)));

        Members approved = require(pair.pairId());
        for (ParamChange change : approved.both()) {
            events.publish(ParamChangeEventType.APPROVED, change, user.userId(), now);
        }
        enteredPending(type, approved, user.userId(), now);
    }

    /** 复核驳回：两条一起驳回。 */
    void reject(ParamChange member, String comment, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        requireReviewer(type, pair, user, "复核驳回");
        String opinion = ParamChangeService.requiredText(comment, "请填写驳回的意见");
        LocalDateTime now = clock.now();
        Actor reviewer = Actor.of(user);
        audited(type, pair, "复核驳回", opinion, ParamTransition.REJECT.to(), () -> moveBoth(pair,
                () -> changes.rejectPair(pair.pairId(), reviewer, now, opinion),
                () -> lostRace(pair.pairId(), user)));
        for (ParamChange change : require(pair.pairId()).both()) {
            events.publish(ParamChangeEventType.REJECTED, change, user.userId(), now);
        }
    }

    /**
     * 复核、驳回共同的前提，和单项变更一样按这个顺序判：两个参数都有复核的权限；不是提交人自己；现在是待复核。
     * 提交人想复核自己提交的变更单，这一次尝试两条变更上都留痕。
     */
    private void requireReviewer(ReviewableChangeType type, Members pair, CurrentUser user, String what) {
        for (ParamChange change : pair.both()) {
            ChangeAccess access = type.access(change.objectKey());
            Permissions.require(access.feature(), AccessLevel.OPERATE, access.reviewAction());
        }
        if (pair.lead().submitter().id() == user.userId() || pair.companion().submitter().id() == user.userId()) {
            for (ParamChange change : pair.both()) {
                audit.recordFailure(
                        pairEvent(type, change, what + "（提交人复核自己提交的变更，已拒绝）").build(),
                        ParamErrorCode.SELF_REVIEW_FORBIDDEN);
            }
            throw new BizException(ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        }
        if (!pair.allIn(ParamChangeStatus.IN_REVIEW)) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
    }

    /** 带条件的更新没有改到行：重新读一遍，说清楚是为什么。 */
    private BizException lostRace(long pairId, CurrentUser user) {
        Optional<ParamChange> now = changes.find(pairId);
        if (now.isPresent() && now.get().status() == ParamChangeStatus.IN_REVIEW
                && now.get().submitter().id() == user.userId()) {
            return new BizException(ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        }
        return new BizException(CommonErrorCode.STATE_CONFLICT);
    }

    // ---------------------------------------------------------------- 撤回、撤销

    /** 提交人撤回：两条一起撤回。 */
    void withdraw(ParamChange member, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        for (ParamChange change : pair.both()) {
            Permissions.require(type.access(change.objectKey()).feature(), AccessLevel.READ);
        }
        if (pair.lead().submitter().id() != user.userId() || pair.companion().submitter().id() != user.userId()) {
            throw new BizException(CommonErrorCode.FORBIDDEN, "只有提交人可以撤回");
        }
        if (!pair.allIn(ParamChangeStatus.IN_REVIEW)) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        LocalDateTime now = clock.now();
        Actor submitter = Actor.of(user);
        audited(type, pair, "提交人撤回", null, ParamTransition.WITHDRAW.to(), () -> moveBoth(pair,
                () -> changes.withdrawPair(pair.pairId(), submitter, now),
                () -> new BizException(CommonErrorCode.STATE_CONFLICT)));
        for (ParamChange change : require(pair.pairId()).both()) {
            events.publish(ParamChangeEventType.WITHDRAWN, change, user.userId(), now);
        }
    }

    /** 生效前撤销：两条一起撤销。和“到时间生效”抢同样的两行，谁先改到算谁的。 */
    void cancel(ParamChange member, String reason, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        boolean canReview = true;
        for (ParamChange change : pair.both()) {
            ChangeAccess access = type.access(change.objectKey());
            Permissions.require(access.feature(), AccessLevel.READ);
            canReview &= access.canReview();
        }
        if (pair.lead().submitter().id() != user.userId() && !canReview) {
            throw new BizException(CommonErrorCode.FORBIDDEN, "只有提交人和有复核权限的人可以在生效前撤销");
        }
        if (!pair.allIn(ParamChangeStatus.PENDING_EFFECTIVE)) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        String why = ParamChangeService.requiredText(reason, "请填写撤销的原因");
        LocalDateTime now = clock.now();
        Actor by = Actor.of(user);
        audited(type, pair, "生效前撤销", why, ParamTransition.CANCEL.to(), () -> moveBoth(pair,
                () -> changes.cancelPair(pair.pairId(), by, now, why),
                () -> new BizException(CommonErrorCode.STATE_CONFLICT)));
        for (ParamChange change : require(pair.pairId()).both()) {
            events.publish(ParamChangeEventType.CANCELLED, change, user.userId(), now);
        }
    }

    // ---------------------------------------------------------------- 查询用

    /** 一条变更所属的变更单，给页面看；数据不完整（查不到另一条）时为 null。 */
    ParamViews.PairView viewOf(ParamChange member) {
        if (!member.paired()) {
            return null;
        }
        List<ParamChange> members = changes.findPair(member.pairId());
        if (!complete(members)) {
            log.error("两项一起改的变更单 {} 的数据不完整", member.pairId());
            return null;
        }
        ParamChange lead = members.get(0);
        ParamChange partner = member.changeId() == lead.changeId() ? members.get(1) : lead;
        return new ParamViews.PairView(lead.changeId(), lead.changeNo(), member.changeId() == lead.changeId(),
                partner);
    }

    // ---------------------------------------------------------------- 内部

    /**
     * 约束检查。两条各查一遍，用的还是平台参数自己的检查（{@link PlatformParamChangeType#check}），哪条约束都不少：
     * k 不能大于 N_min、k_价不能低于 k（N_min、k_价现行的值和在途的值都要满足）、最小回补批量不能小于 k。
     * 只有 k 和最小回补批量这一对，互相按这张变更单上的新值比。
     */
    private void check(ReviewableChangeType type, String leadAfter, String companionAfter) {
        type.check(new ParamPairCheck(LEAD_KEY, leadAfter, COMPANION_KEY, companionAfter,
                other -> Optional.of(currentValue(type, other)), other -> inFlightValue(type, other)));
        type.check(new ParamPairCheck(COMPANION_KEY, companionAfter, LEAD_KEY, leadAfter,
                other -> Optional.of(currentValue(type, other)), other -> inFlightValue(type, other)));
    }

    private String currentValue(ReviewableChangeType type, String objectKey) {
        return effective.of(type.code()).find(type.code(), objectKey).map(EffectiveContent::value)
                .or(() -> type.defaultValue(objectKey))
                .orElseThrow(() -> new BizException(CommonErrorCode.INTERNAL_ERROR));
    }

    private Optional<String> inFlightValue(ReviewableChangeType type, String objectKey) {
        return changes.findInFlight(type.code(), objectKey).map(ParamChange::afterValue);
    }

    private static boolean announces(ReviewableChangeType type) {
        return type.announces(LEAD_KEY) || type.announces(COMPANION_KEY);
    }

    /**
     * 两条变更进入“待生效”以后：要公告的发公告事件；生效时间已经到了的当场生效（两条在一个事务里），不等定时任务。
     */
    private void enteredPending(ReviewableChangeType type, Members pair, long actorId, LocalDateTime now) {
        for (ParamChange change : pair.both()) {
            if (type.announces(change.objectKey())) {
                events.publish(ParamChangeEventType.ANNOUNCED, change, actorId, now);
            }
        }
        ParamChange lead = pair.lead();
        if (lead.effectiveAt() != null && !lead.effectiveAt().isAfter(now)) {
            // 当场生效不成不算这次复核失败：两条都已经是待生效，定时任务会再试
            try {
                activator.activate(lead.changeId());
            } catch (RuntimeException e) {
                log.error("变更单 {} 当场生效失败，等定时任务再试", lead.changeNo(), e);
            }
        }
    }

    Members require(long pairId) {
        List<ParamChange> members = changes.findPair(pairId);
        if (!complete(members)) {
            log.error("两项一起改的变更单 {} 的数据不完整", pairId);
            throw new BizException(CommonErrorCode.INTERNAL_ERROR);
        }
        return new Members(members.get(0), members.get(1));
    }

    /** 正好两条、第一条是主的一条（k）、另一条是最小回补批量。 */
    static boolean complete(List<ParamChange> members) {
        return members.size() == 2 && members.get(0).pairLead() && !members.get(1).pairLead()
                && PlatformParams.CHANGE_TYPE.equals(members.get(0).paramType())
                && PlatformParams.CHANGE_TYPE.equals(members.get(1).paramType())
                && LEAD_KEY.equals(members.get(0).objectKey()) && COMPANION_KEY.equals(members.get(1).objectKey());
    }

    /**
     * 两条一起改状态：一个事务里一条语句。改到两行是成了；一行都没改到是别人先动过了；
     * 只改到一行说明两条的状态不一致，整个回滚，不留“一条动了、一条没动”。
     */
    private void moveBoth(Members pair, IntSupplier update, Supplier<BizException> lost) {
        bizTransaction.executeWithoutResult(status -> {
            int changed = update.getAsInt();
            if (changed == 2) {
                return;
            }
            if (changed == 0) {
                throw lost.get();
            }
            log.error("两项一起改的变更单 {} 只改到 {} 行，已回滚", pair.lead().changeNo(), changed);
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        });
    }

    /** 只改状态的动作留痕：两条变更各记一条，主的一条在外。 */
    private void audited(ReviewableChangeType type, Members pair, String what, String reason,
            ParamChangeStatus to, Runnable work) {
        String pairNo = pair.lead().changeNo();
        BiConsumer<ParamChange, Runnable> one = (change, inner) -> audit.run(
                pairEvent(type, change, what).reason(reason)
                        .before(ParamAudit.status(change.status()))
                        .after(ParamAudit.status(to, pairNo)).build(),
                operation -> inner.run());
        one.accept(pair.lead(), () -> one.accept(pair.companion(), work));
    }

    static AuditEvent.Builder pairEvent(ReviewableChangeType type, ParamChange change, String what) {
        return ParamAudit.event(type, change, what + "（两项一起改）");
    }
}
