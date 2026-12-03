package com.sdp.params;

import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.audit.AuditValues;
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
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.params.ParamChangeService.Announce;
import com.sdp.params.ParamChangeStore.ChangeNoConflictException;
import com.sdp.params.ParamChangeStore.InFlightConflictException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * “一起改”：一张变更单调大格子阈值 k（disclosure.k），同时调大 k_价（price.kPrice）、
 * 最小回补批量（disclosure.minBackfillBatch）里的一项或两项（需求文档 21.15 至 21.17，PG-O11）。
 *
 * <p>为什么要有它：k 和这两个参数之间各有一条约束（k_价不能低于 k，最小回补批量不能小于 k），单项变更要求和对方现行的值、
 * 在途的值都满足。k 要调到对方现行的值以上，只能先单独调大对方、等它生效，再调 k，分两步。
 * 这里让一张变更单带几个新值，变更单上的各项互相按新值比，一次复核、同时生效。约束本身一条也不放宽。
 *
 * <p>怎么落的：一张变更单就是参数中心里的两条或三条平台参数变更（主的一条是 k，随行的是放进来的另外一项或两项），
 * 用 pair_id 连在一起，申请编号是同一个（只有主的一条占着编号）。各条占各的在途键，所以“同一个对象同时只能有一条
 * 在途的变更”照旧由数据库的唯一索引挡住；别的参数检查约束时照旧看得到在途的 k；版本历史、此刻生效的内容、缓存、
 * 快照都不用改。整张单一起动：提交是一条语句写几行，复核、驳回、撤回、申请撤销、复核撤销、驳回撤销是一个事务里
 * 一条语句改几行，改到的行数不对就整个不算；生效在 {@link ParamActivator} 的一个事务里。
 *
 * <p>从严读的三条（OQ-292，业务方有更正再改）：变更单必须含 k；放进去的每一项都要比现行的值大；
 * 没有放进去的那一项按它现行的值和在途的值里更严的一个参加约束检查。调小仍然走各自的单项变更和原来的规则。
 */
final class ParamPairChanges {

    /** 主的一条：格子阈值 k。 */
    static final String LEAD_KEY = PlatformParams.DISCLOSURE_K.code();
    /** 可以随着 k 放进变更单的两项，按这个顺序排：k_价、最小回补批量。 */
    static final String PRICE_KEY = PlatformParams.PRICE_K.code();
    static final String BATCH_KEY = PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.code();
    static final List<String> COMPANION_KEYS = List.of(PRICE_KEY, BATCH_KEY);
    /** 单独调大 k 被 k_价、最小回补批量的约束拦住时，接在原来的提示（写明越过的是哪一项）后面的一句。 */
    static final String SINGLE_K_HINT = "。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大";
    /** 留痕的摘要里标出是一起改的后缀。 */
    static final String AUDIT_SUFFIX = "（一起改）";

    private static final int NUMBER_ATTEMPTS = 8;
    private static final DateTimeFormatter NUMBER_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Logger log = LoggerFactory.getLogger(ParamPairChanges.class);

    /** 一张变更单的各条变更：主的一条，和随行的一条或两条。 */
    record Members(ParamChange lead, List<ParamChange> companions) {

        long pairId() {
            return lead.changeId();
        }

        /** 主的一条在前。 */
        List<ParamChange> all() {
            List<ParamChange> all = new ArrayList<>();
            all.add(lead);
            all.addAll(companions);
            return all;
        }

        int size() {
            return 1 + companions.size();
        }

        boolean allIn(ParamChangeStatus status) {
            return all().stream().allMatch(change -> change.status() == status);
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
        // 变更单上有哪几项：k 必含，另外两项给了新值的才放进来
        Map<String, String> raw = new LinkedHashMap<>();
        raw.put(LEAD_KEY, command.kValue());
        if (command.kPriceValue() != null) {
            raw.put(PRICE_KEY, command.kPriceValue());
        }
        if (command.minBackfillBatchValue() != null) {
            raw.put(BATCH_KEY, command.minBackfillBatchValue());
        }
        for (String key : raw.keySet()) {
            ChangeAccess access = type.access(key);
            Permissions.require(access.feature(), AccessLevel.OPERATE, access.submitAction());
        }

        String reason = ParamChangeService.requiredText(command.reason(), "请填写变更原因");
        if (raw.size() < 2) {
            requiredValue(command.kValue(), "请填写格子阈值 k 的新值");
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING,
                    "一起改除了格子阈值 k，还要放进 k_价、最小回补批量里的至少一项；只调大 k 请提交 k 的单项变更");
        }
        if (command.effectiveMode() == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "请选择生效方式");
        }
        Map<String, String> before = new LinkedHashMap<>();
        Map<String, String> after = new LinkedHashMap<>();
        for (Map.Entry<String, String> item : raw.entrySet()) {
            String key = item.getKey();
            String name = itemName(key);
            after.put(key, type.normalize(key, requiredValue(item.getValue(), "请填写" + name + "的新值")));
            before.put(key, currentValue(type, key));
        }

        // 只用于调大。方向照参数自己的定义判（三个参数都是调大为收紧），不在这里另写一套比大小
        Map<String, ChangeDirection> directions = new HashMap<>();
        for (String key : after.keySet()) {
            ChangeDirection direction = type.direction(key, before.get(key), after.get(key));
            directions.put(key, direction);
            if (direction == ChangeDirection.TIGHTEN) {
                continue;
            }
            String name = itemName(key);
            if (LEAD_KEY.equals(key)) {
                throw new BizException(ParamErrorCode.PAIR_NOT_TIGHTENING,
                        "一起改只用于调大格子阈值 k：k 的新值要大于现行的值。调小 k 请提交 k 的单项变更");
            }
            if (before.get(key).equals(after.get(key))) {
                throw new BizException(ParamErrorCode.VALUE_UNCHANGED,
                        name + "的新值和现行的值一样：放进一起改的每一项都要调大，不调的这一项不要放进变更单");
            }
            throw new BizException(ParamErrorCode.PAIR_NOT_TIGHTENING,
                    "一起改里" + name + "的新值不能小于现行的值。调小" + name + "请提交它的单项变更");
        }

        LocalDateTime now = clock.now();
        LocalDateTime effectiveAt = null;
        Announce announce = null;
        for (String key : after.keySet()) {
            SubmitCommand single = new SubmitCommand(type.code(), key, after.get(key), reason,
                    command.effectiveMode(), command.effectiveAt(), command.announceDays(),
                    command.announceOffReason(), command.announceOff());
            effectiveAt = ParamChangeService.effectiveAt(single, now);
            // 公告各项各按各的规则算，取最严的：哪一项也不比它单独提交时公告得少。三项都是收紧类，算出来是一样的
            Announce one = ParamChangeService.announce(type, key, directions.get(key), single, effectiveAt, now);
            announce = announce == null ? one : announce.stricter(one);
        }

        for (String key : after.keySet()) {
            Optional<ParamChange> inFlight = changes.findInFlight(type.code(), key);
            if (inFlight.isPresent()) {
                throw inFlight(inFlight.get(), null);
            }
        }
        check(type, after);

        ParamChangeStatus status = ParamTransition.SUBMIT.to();
        long pairId = ids.nextId();
        List<ParamChange> drafts = new ArrayList<>();
        for (String key : after.keySet()) {
            drafts.add(ParamChange.builder()
                    .changeId(LEAD_KEY.equals(key) ? pairId : ids.nextId())
                    .paramType(type.code())
                    .objectKey(key)
                    .objectName(ParamChangeService.limit(type.objectName(key), ParamChangeService.MAX_OBJECT_NAME))
                    .beforeValue(before.get(key))
                    .afterValue(after.get(key))
                    .beforeLabel(ParamChangeService.limit(type.describe(key, before.get(key)),
                            ParamChangeService.MAX_TEXT))
                    .afterLabel(ParamChangeService.limit(type.describe(key, after.get(key)),
                            ParamChangeService.MAX_TEXT))
                    .direction(directions.get(key))
                    .reason(reason)
                    .effectiveMode(command.effectiveMode())
                    .effectiveAt(effectiveAt)
                    .announceDays(announce.days())
                    .announceOffReason(announce.offReason())
                    .announceAt(announce.announceAt())
                    // 一张变更单一律要另一个人复核，不看各个参数自己的设置
                    .reviewRequired(true)
                    .status(status)
                    .pairId(pairId)
                    .submitter(Actor.of(user))
                    .submittedAt(now)
                    .build());
        }

        // 留痕一条变更一条，主的一条在最外面。申请编号要写进去以后才知道，先按没有编号记“开始”，写进去以后再补上
        Map<Long, AuditOperation> operations = new HashMap<>();
        List<Members> holder = new ArrayList<>();
        Runnable work = () -> {
            Members inserted = insertWithNumber(type, drafts, now);
            String pairNo = inserted.lead().changeNo();
            for (ParamChange change : inserted.all()) {
                AuditOperation operation = operations.get(change.changeId());
                operation.refNo(pairNo);
                operation.after(ParamAudit.after(type, change, status, null, pairNo));
            }
            holder.add(inserted);
        };
        for (int i = drafts.size() - 1; i >= 0; i--) {
            ParamChange draft = drafts.get(i);
            Runnable inner = work;
            work = () -> audit.run(
                    pairEvent(type, draft, "提交变更").reason(reason)
                            .before(ParamAudit.before(type, draft, null))
                            .after(ParamAudit.after(type, draft, status, null)).build(),
                    operation -> {
                        operations.put(draft.changeId(), operation);
                        inner.run();
                    });
        }
        work.run();
        Members saved = holder.get(0);

        for (ParamChange change : saved.all()) {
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

    /** 提示里怎么叫变更单上的这一项。 */
    private static String itemName(String key) {
        if (LEAD_KEY.equals(key)) {
            return "格子阈值 k";
        }
        return PRICE_KEY.equals(key) ? "k_价" : "最小回补批量";
    }

    /**
     * 一张变更单只用一个申请编号（业务方 2026-12-01 确认，OQ-282）：几条变更的申请编号相同，占一个当日序号。
     * 序号的算法和撞号重试照单项变更。
     */
    private Members insertWithNumber(ReviewableChangeType type, List<ParamChange> drafts, LocalDateTime now) {
        String prefix = type.numberPrefix() + "-" + now.toLocalDate().format(NUMBER_DATE) + "-";
        int tried = 0;
        for (int attempt = 0; attempt < NUMBER_ATTEMPTS; attempt++) {
            // 撞了号重新数；当日序号中间有空号时往后挪，见 ParamChangeService.nextSequence
            int sequence = ParamChangeService.nextSequence(changes.countByNoPrefix(prefix), tried);
            tried = sequence;
            String changeNo = prefix + String.format("%02d", sequence);
            List<ParamChange> numbered = drafts.stream()
                    .map(draft -> draft.toBuilder().changeNo(changeNo).build()).toList();
            ParamChange lead = numbered.get(0);
            List<ParamChange> companions = numbered.subList(1, numbered.size());
            try {
                // 待复核的通知一张变更单只发一条，记在主的一条上
                changes.insertPair(lead, companions, ParamNotice.Kind.REVIEW_PENDING);
                return new Members(lead, companions);
            } catch (ChangeNoConflictException e) {
                // 换下一个序号再试
            } catch (InFlightConflictException e) {
                throw inFlight(null, e);
            }
        }
        throw new BizException(CommonErrorCode.SERVICE_UNAVAILABLE, "现在提交的人太多，请稍后再试");
    }

    /**
     * 变更单上有一项已经有在途的变更，整张单不能提交。
     *
     * @param existing 那一条在途的变更；撞在数据库的唯一索引上、不知道是哪一条时为 null
     */
    private static BizException inFlight(ParamChange existing, Exception cause) {
        String message = existing == null
                ? "格子阈值 k、k_价或最小回补批量里放进变更单的某一项已经有一条在途的变更，要等它处理完才能提交一起改"
                : ParamChangeService.inFlightMessage(existing, existing.objectName());
        return new BizException(ParamErrorCode.CHANGE_IN_FLIGHT, message, cause);
    }

    /**
     * k 的单项变更提交时被约束拦住的，要不要在提示后面接一句“可以用一起改”（PG-O11）。只有这一种情形接：
     * 拦住它的是 k 和 k_价、或者 k 和最小回补批量之间的那一条约束（提示里已经写明越过的是哪一项；别的约束先查，
     * 先拦住的提示不动），并且对方那一项此刻没有在途的变更（有的话一起改也提交不了，不指一条走不通的路）。
     * 只改提示：拦不拦、什么错误码都照原来的。别的参数的单项变更、一起改自己的检查、复核时的再查都不经过这里。
     */
    BizException withPairHint(ReviewableChangeType type, String objectKey, BizException rejected) {
        if (!PlatformParams.CHANGE_TYPE.equals(type.code()) || !LEAD_KEY.equals(objectKey)
                || rejected.errorCode() != ParamErrorCode.CONSTRAINT_CONFLICT) {
            return rejected;
        }
        for (String companion : COMPANION_KEYS) {
            ParamDefinition definition = PlatformParams.find(companion).orElseThrow();
            for (ParamConstraint constraint : PlatformParams.constraints()) {
                if (constraint.involves(PlatformParams.DISCLOSURE_K) && constraint.involves(definition)
                        && constraint.message().equals(rejected.getMessage())
                        && changes.findInFlight(type.code(), companion).isEmpty()) {
                    return new BizException(ParamErrorCode.CONSTRAINT_CONFLICT, constraint.message() + SINGLE_K_HINT,
                            rejected);
                }
            }
        }
        return rejected;
    }

    // ---------------------------------------------------------------- 复核、驳回

    /** 复核通过：整张单一起进入待生效。 */
    void approve(ParamChange member, String comment, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        requireReviewer(type, pair, user, "复核通过");
        String opinion = ParamChangeService.optionalText(comment);
        LocalDateTime now = clock.now();
        ParamChange lead = pair.lead();
        LocalDateTime effectiveAt = ParamChangeService.effectiveAtOnApproval(lead, now);
        check(type, sheet(pair));

        Actor reviewer = Actor.of(user);
        // 生效前公告一张变更单只发一次，记在主的一条上
        ParamNotice.Kind notice = lead.announceOn() ? ParamNotice.Kind.ANNOUNCEMENT : null;
        audited(type, pair, "复核通过", opinion,
                change -> ParamAudit.status(change.status()),
                change -> ParamAudit.status(ParamTransition.APPROVE.to(), lead.changeNo()),
                () -> moveAll(pair,
                        () -> changes.approvePair(pair.pairId(), reviewer, now, opinion, effectiveAt, notice),
                        () -> lostRace(pair.pairId(), user)));

        Members approved = require(pair.pairId());
        for (ParamChange change : approved.all()) {
            events.publish(ParamChangeEventType.APPROVED, change, user.userId(), now);
        }
        enteredPending(approved, user.userId(), now);
    }

    /** 复核驳回：整张单一起驳回。 */
    void reject(ParamChange member, String comment, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        requireReviewer(type, pair, user, "复核驳回");
        String opinion = ParamChangeService.requiredText(comment, "请填写驳回的意见");
        LocalDateTime now = clock.now();
        Actor reviewer = Actor.of(user);
        audited(type, pair, "复核驳回", opinion,
                change -> ParamAudit.status(change.status()),
                change -> ParamAudit.status(ParamTransition.REJECT.to(), pair.lead().changeNo()),
                () -> moveAll(pair,
                        () -> changes.rejectPair(pair.pairId(), reviewer, now, opinion),
                        () -> lostRace(pair.pairId(), user)));
        for (ParamChange change : require(pair.pairId()).all()) {
            events.publish(ParamChangeEventType.REJECTED, change, user.userId(), now);
        }
    }

    /**
     * 复核、驳回共同的前提，和单项变更一样按这个顺序判：变更单上每一项都有复核的权限；不是提交人自己；现在是待复核。
     * 提交人想复核自己提交的变更单，这一次尝试每条变更上都留痕。
     */
    private void requireReviewer(ReviewableChangeType type, Members pair, CurrentUser user, String what) {
        requireReviewAccess(type, pair);
        if (pair.all().stream().anyMatch(change -> change.submitter().id() == user.userId())) {
            for (ParamChange change : pair.all()) {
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

    private static void requireReviewAccess(ReviewableChangeType type, Members pair) {
        for (ParamChange change : pair.all()) {
            ChangeAccess access = type.access(change.objectKey());
            Permissions.require(access.feature(), AccessLevel.OPERATE, access.reviewAction());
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

    /** 提交人撤回：整张单一起撤回。 */
    void withdraw(ParamChange member, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        for (ParamChange change : pair.all()) {
            Permissions.require(type.access(change.objectKey()).feature(), AccessLevel.READ);
        }
        if (pair.all().stream().anyMatch(change -> change.submitter().id() != user.userId())) {
            throw new BizException(CommonErrorCode.FORBIDDEN, "只有提交人可以撤回");
        }
        if (!pair.allIn(ParamChangeStatus.IN_REVIEW)) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        LocalDateTime now = clock.now();
        Actor submitter = Actor.of(user);
        audited(type, pair, "提交人撤回", null,
                change -> ParamAudit.status(change.status()),
                change -> ParamAudit.status(ParamTransition.WITHDRAW.to(), pair.lead().changeNo()),
                () -> moveAll(pair,
                        () -> changes.withdrawPair(pair.pairId(), submitter, now),
                        () -> new BizException(CommonErrorCode.STATE_CONFLICT)));
        for (ParamChange change : require(pair.pairId()).all()) {
            events.publish(ParamChangeEventType.WITHDRAWN, change, user.userId(), now);
        }
    }

    /**
     * 申请生效前撤销：整张单一起进入撤销待复核。对变更单上每一项都有提交变更的权限的人都可以申请，不限原提交人。
     * 变更单仍会按原定时间生效，要另一人复核通过才算撤销。
     */
    void requestCancel(ParamChange member, String reason, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        for (ParamChange change : pair.all()) {
            ChangeAccess access = type.access(change.objectKey());
            Permissions.require(access.feature(), AccessLevel.OPERATE, access.submitAction());
        }
        if (!pair.allIn(ParamChangeStatus.PENDING_EFFECTIVE)) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        String why = ParamChangeService.requiredText(reason, "请填写撤销的原因");
        LocalDateTime now = clock.now();
        Actor applicant = Actor.of(user);
        String pairNo = pair.lead().changeNo();
        audited(type, pair, "申请生效前撤销", why,
                change -> ParamAudit.cancel(change.status(), null, pairNo),
                change -> ParamAudit.cancel(ParamTransition.REQUEST_CANCEL.to(), ParamCancelStatus.APPLIED, pairNo),
                () -> moveAll(pair,
                        () -> changes.requestCancelPair(pair.pairId(), applicant, now, why),
                        () -> new BizException(CommonErrorCode.STATE_CONFLICT)));
        for (ParamChange change : require(pair.pairId()).all()) {
            events.publish(ParamChangeEventType.CANCEL_REQUESTED, change, user.userId(), now);
        }
        notices.dispatchNow(pair.pairId(), ParamNotice.Kind.CANCEL_REVIEW_PENDING);
    }

    /** 复核通过撤销：整张单一起撤销。 */
    void approveCancel(ParamChange member, String comment, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        requireCancelReviewer(type, pair, user, "复核通过撤销");
        String opinion = ParamChangeService.optionalText(comment);
        LocalDateTime now = clock.now();
        Actor reviewer = Actor.of(user);
        String pairNo = pair.lead().changeNo();
        audited(type, pair, "复核通过撤销", opinion,
                change -> ParamAudit.cancel(change.status(), ParamCancelStatus.APPLIED, pairNo),
                change -> ParamAudit.cancel(ParamTransition.APPROVE_CANCEL.to(), ParamCancelStatus.APPROVED, pairNo),
                () -> moveAll(pair,
                        () -> changes.approveCancelPair(pair.pairId(), reviewer, now, opinion),
                        () -> lostCancelRace(pair.pairId(), user)));
        for (ParamChange change : require(pair.pairId()).all()) {
            events.publish(ParamChangeEventType.CANCELLED, change, user.userId(), now);
        }
    }

    /** 驳回撤销：整张单一起回到待生效，生效时间不变。 */
    void rejectCancel(ParamChange member, String comment, CurrentUser user) {
        Members pair = require(member.pairId());
        ReviewableChangeType type = types.require(pair.lead().paramType());
        requireCancelReviewer(type, pair, user, "驳回撤销");
        String opinion = ParamChangeService.requiredText(comment, "请填写驳回撤销的意见");
        LocalDateTime now = clock.now();
        Actor reviewer = Actor.of(user);
        String pairNo = pair.lead().changeNo();
        audited(type, pair, "驳回撤销", opinion,
                change -> ParamAudit.cancel(change.status(), ParamCancelStatus.APPLIED, pairNo),
                change -> ParamAudit.cancel(ParamTransition.REJECT_CANCEL.to(), ParamCancelStatus.REJECTED, pairNo),
                () -> moveAll(pair,
                        () -> changes.rejectCancelPair(pair.pairId(), reviewer, now, opinion),
                        () -> lostCancelRace(pair.pairId(), user)));
        for (ParamChange change : require(pair.pairId()).all()) {
            events.publish(ParamChangeEventType.CANCEL_REJECTED, change, user.userId(), now);
        }
    }

    /**
     * 复核撤销、驳回撤销共同的前提，按这个顺序判：变更单上每一项都有复核的权限；现在是撤销待复核；不是申请撤销的人自己。
     * 只排除申请撤销的人：原变更单的提交人、复核人都可以复核撤销。申请人想复核自己的撤销申请，这一次尝试每条变更上都留痕。
     */
    private void requireCancelReviewer(ReviewableChangeType type, Members pair, CurrentUser user, String what) {
        requireReviewAccess(type, pair);
        if (!pair.allIn(ParamChangeStatus.CANCEL_REVIEW)) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        if (pair.all().stream().anyMatch(change -> ParamChangeService.cancelAppliedBy(change, user))) {
            for (ParamChange change : pair.all()) {
                audit.recordFailure(
                        pairEvent(type, change, what + ParamChangeService.SELF_CANCEL_REVIEW_NOTE).build(),
                        ParamErrorCode.SELF_REVIEW_FORBIDDEN);
            }
            throw new BizException(ParamErrorCode.SELF_REVIEW_FORBIDDEN, ParamChangeService.SELF_CANCEL_REVIEW_MESSAGE);
        }
    }

    private BizException lostCancelRace(long pairId, CurrentUser user) {
        Optional<ParamChange> now = changes.find(pairId);
        if (now.isPresent() && now.get().status() == ParamChangeStatus.CANCEL_REVIEW
                && ParamChangeService.cancelAppliedBy(now.get(), user)) {
            return new BizException(ParamErrorCode.SELF_REVIEW_FORBIDDEN,
                    ParamChangeService.SELF_CANCEL_REVIEW_MESSAGE);
        }
        return new BizException(CommonErrorCode.STATE_CONFLICT);
    }

    // ---------------------------------------------------------------- 查询用

    /** 一条变更所属的变更单，给页面看；数据不完整时为 null。 */
    ParamViews.PairView viewOf(ParamChange member) {
        Members pair = membersOf(member);
        if (pair == null) {
            return null;
        }
        List<ParamChange> partners = pair.all().stream()
                .filter(change -> change.changeId() != member.changeId()).toList();
        return new ParamViews.PairView(pair.pairId(), pair.lead().changeNo(), member.pairLead(), partners);
    }

    /** 一条变更所属的变更单；不是一起改、或者数据不完整时为 null。 */
    Members membersOf(ParamChange member) {
        if (!member.paired()) {
            return null;
        }
        List<ParamChange> members = changes.findPair(member.pairId());
        if (!complete(members)) {
            log.error("一起改的变更单 {} 的数据不完整", member.pairId());
            return null;
        }
        return new Members(members.get(0), members.subList(1, members.size()));
    }

    // ---------------------------------------------------------------- 内部

    private static Map<String, String> sheet(Members pair) {
        Map<String, String> sheet = new LinkedHashMap<>();
        pair.all().forEach(change -> sheet.put(change.objectKey(), change.afterValue()));
        return sheet;
    }

    /**
     * 约束检查。变更单上每一项各查一遍，用的还是平台参数自己的检查（{@link PlatformParamChangeType#check}），哪条约束都不少：
     * k 不能大于 N_min、k_价不能低于 k、最小回补批量不能小于 k。变更单上的各项互相按这张单上的新值比；
     * 没有放进变更单的（N_min，或者没放进来的 k_价、最小回补批量），现行的值和在途的值都要满足。
     */
    private void check(ReviewableChangeType type, Map<String, String> sheet) {
        for (String key : sheet.keySet()) {
            type.check(new ParamPairCheck(key, sheet, other -> Optional.of(currentValue(type, other)),
                    other -> inFlightValue(type, other)));
        }
    }

    private String currentValue(ReviewableChangeType type, String objectKey) {
        return effective.of(type.code()).find(type.code(), objectKey).map(EffectiveContent::value)
                .or(() -> type.defaultValue(objectKey))
                .orElseThrow(() -> new BizException(CommonErrorCode.INTERNAL_ERROR));
    }

    private Optional<String> inFlightValue(ReviewableChangeType type, String objectKey) {
        return changes.findInFlight(type.code(), objectKey).map(ParamChange::afterValue);
    }

    /**
     * 整张单进入“待生效”以后：开着提前公告的发“公告已排定”的事件；生效时间已经到了的当场生效（几条在一个事务里），
     * 不等定时任务。给下游企业的公告到发出日由定时任务发（{@link ParamNoticeDispatcher}）。
     */
    private void enteredPending(Members pair, long actorId, LocalDateTime now) {
        ParamChange lead = pair.lead();
        if (lead.announceOn()) {
            for (ParamChange change : pair.all()) {
                events.publish(ParamChangeEventType.ANNOUNCED, change, actorId, now);
            }
        }
        if (lead.effectiveAt() != null && !lead.effectiveAt().isAfter(now)) {
            // 当场生效不成不算这次复核失败：各条都已经是待生效，定时任务会再试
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
            log.error("一起改的变更单 {} 的数据不完整", pairId);
            throw new BizException(CommonErrorCode.INTERNAL_ERROR);
        }
        return new Members(members.get(0), members.subList(1, members.size()));
    }

    /** 两条或三条、都是平台参数、第一条是主的一条（k）、其余是 k_价、最小回补批量里不重复的一项或两项。 */
    static boolean complete(List<ParamChange> members) {
        if (members.size() < 2 || members.size() > 1 + COMPANION_KEYS.size()) {
            return false;
        }
        ParamChange lead = members.get(0);
        if (!lead.pairLead() || !LEAD_KEY.equals(lead.objectKey())) {
            return false;
        }
        Set<String> seen = new HashSet<>();
        for (ParamChange member : members) {
            if (!PlatformParams.CHANGE_TYPE.equals(member.paramType())) {
                return false;
            }
            if (member != lead && (member.pairLead() || !COMPANION_KEYS.contains(member.objectKey())
                    || !seen.add(member.objectKey()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 整张单一起改状态：一个事务里一条语句。改到的行数和变更单的行数一样是成了；一行都没改到是别人先动过了；
     * 只改到一部分说明各条的状态不一致，整个回滚，不留“有的动了、有的没动”。
     */
    private void moveAll(Members pair, IntSupplier update, Supplier<BizException> lost) {
        bizTransaction.executeWithoutResult(status -> {
            int changed = update.getAsInt();
            if (changed == pair.size()) {
                return;
            }
            if (changed == 0) {
                throw lost.get();
            }
            log.error("一起改的变更单 {} 有 {} 行，只改到 {} 行，已回滚", pair.lead().changeNo(), pair.size(), changed);
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        });
    }

    /** 只改状态的动作留痕：每条变更各记一条，主的一条在最外面。 */
    private void audited(ReviewableChangeType type, Members pair, String what, String reason,
            Function<ParamChange, AuditValues> before, Function<ParamChange, AuditValues> after, Runnable work) {
        Runnable all = work;
        List<ParamChange> members = pair.all();
        for (int i = members.size() - 1; i >= 0; i--) {
            ParamChange change = members.get(i);
            Runnable inner = all;
            all = () -> audit.run(pairEvent(type, change, what).reason(reason)
                    .before(before.apply(change)).after(after.apply(change)).build(), operation -> inner.run());
        }
        all.run();
    }

    static AuditEvent.Builder pairEvent(ReviewableChangeType type, ParamChange change, String what) {
        return ParamAudit.event(type, change, what + AUDIT_SUFFIX);
    }
}
