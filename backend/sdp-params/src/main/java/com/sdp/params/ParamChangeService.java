package com.sdp.params;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.ChangeCheck;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamGroup;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.params.ParamChangeStore.ChangeNoConflictException;
import com.sdp.params.ParamChangeStore.Filter;
import com.sdp.params.ParamChangeStore.InFlightConflictException;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.ParamViews.ObjectView;
import com.sdp.params.ParamViews.ParamItemView;
import com.sdp.params.ParamViews.ParamListView;
import com.sdp.params.ParamViews.TypeView;
import com.sdp.params.ParamViews.VersionView;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 参数与规则变更的流程：提交、复核通过、驳回、撤回、生效前撤销，以及页面要的各种查询。
 * 状态和转换照 PRD 04 的 SM-26（{@link ParamTransition}）。
 *
 * <p>这里强制的规则：
 * <ul>
 *   <li>只有平台运营后台的人能用；每个对象归权限矩阵里的哪项功能管由变更类型说了算（{@link ChangeAccess}），
 *       看要“只读”，提交要“可操作 + 提交的动作”，复核、驳回要“可操作 + 复核的动作”；</li>
 *   <li>提交人不能复核（通过或驳回）自己提交的变更。按用户标识比，不看角色：同一个账号换了角色也还是同一个人。
 *       服务层先判一次，更新语句的条件里再带一次；</li>
 *   <li>改状态都是带条件的更新，改不到就是别人已经先动过了，按“当前状态不允许这个操作”报错；</li>
 *   <li>同一个对象同时只能有一条在途（待复核、待生效）的变更；</li>
 *   <li>要公告的变更，公告期从复核通过那一刻算起：复核时离生效时间不足公告天数的不能通过，只能驳回后重新提交；</li>
 *   <li>生效以后的版本不能改，要改只能再提交一条新的变更；</li>
 *   <li>“两项一起改”的变更单是连在一起的两条变更（{@link ParamPairChanges}）：对其中任何一条做复核、驳回、撤回、
 *       生效前撤销，都是两条一起，规则和上面的一样。</li>
 * </ul>
 *
 * <p>每个动作都先留痕再动手（{@link AuditLogger}），业务库的事务提交以后再发领域事件。
 */
public final class ParamChangeService {

    /** 原因、意见最长多少个字符。 */
    public static final int MAX_TEXT = 500;
    /** 内容最长多少个字符（库里是 TEXT，按最坏情况每个字符四个字节留了余量）。 */
    public static final int MAX_VALUE = 16_000;
    /** 指定的生效时间最晚是多久以后。保护性的上限，免得填错年份〔自行决定〕。 */
    public static final int MAX_EFFECTIVE_AHEAD_DAYS = 366;
    /** 列表一页最多多少条。 */
    public static final int MAX_PAGE_SIZE = 100;

    /** 列表看哪些变更。 */
    public enum Scope {
        /** 看得到的全部 */
        ALL,
        /** 待我复核：待复核、不是我提交的、我有复核的权限 */
        TO_REVIEW,
        /** 我提交的 */
        MINE
    }

    private static final int MAX_OBJECT_KEY = 64;
    static final int MAX_OBJECT_NAME = 128;
    private static final int NUMBER_ATTEMPTS = 8;
    /** 列表按权限筛掉一部分行以后不够一页时，最多再往下取几次。 */
    private static final int LIST_ROUNDS = 10;
    private static final DateTimeFormatter NUMBER_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Logger log = LoggerFactory.getLogger(ParamChangeService.class);

    private final ChangeTypeRegistry types;
    private final ParamChangeStore changes;
    private final EffectiveStores effective;
    private final IdGenerator ids;
    private final AuditLogger audit;
    private final ParamEventPublisher events;
    private final ParamActivator activator;
    private final ParamNoticeDispatcher notices;
    private final ParamClock clock;
    private final ParamPairChanges pairs;

    public ParamChangeService(ChangeTypeRegistry types, ParamChangeStore changes, EffectiveStores effective,
            IdGenerator ids, AuditLogger audit, ParamEventPublisher events, ParamActivator activator,
            ParamNoticeDispatcher notices, ParamClock clock) {
        this.types = types;
        this.changes = changes;
        this.effective = effective;
        this.ids = ids;
        this.audit = audit;
        this.events = events;
        this.activator = activator;
        this.notices = notices;
        this.clock = clock;
        this.pairs = new ParamPairChanges(types, changes, effective, ids, audit, events, activator, notices, clock);
    }

    // ---------------------------------------------------------------- 提交

    /**
     * 提交一张“两项一起改”的变更单：同时调大格子阈值 k 和最小回补批量，一次复核、一起生效（{@link ParamPairChanges}）。
     * 返回主的那一条变更（k），{@link ChangeView#pair()} 里是另一条。之后对两条里任何一条做复核、驳回、撤回、
     * 生效前撤销，都是两条一起。
     */
    public ChangeView submitPair(PairSubmitCommand command) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ParamChange lead = pairs.submit(command, user);
        return view(types.require(lead.paramType()), reload(lead.changeId()), user);
    }

    /** 提交一条变更（SM-26：提交变更，填写原因和生效时间）。 */
    public ChangeView submit(SubmitCommand command) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ReviewableChangeType type = types.require(command.paramType());
        String objectKey = objectKey(command.objectKey());
        ChangeAccess access = type.access(objectKey);
        Permissions.require(access.feature(), AccessLevel.OPERATE, access.submitAction());

        String reason = requiredText(command.reason(), "请填写变更原因");
        if (command.value() == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "请填写变更后的内容");
        }
        if (command.value().length() > MAX_VALUE) {
            throw new BizException(ParamErrorCode.VALUE_INVALID, "内容太长，最多 " + MAX_VALUE + " 个字符");
        }
        if (command.effectiveMode() == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "请选择生效方式");
        }
        String after = type.normalize(objectKey, command.value());
        Optional<String> before = currentValue(type, objectKey);
        if (before.isPresent() && before.get().equals(after)) {
            throw new BizException(ParamErrorCode.VALUE_UNCHANGED);
        }
        ChangeDirection direction = type.direction(objectKey, before.orElse(null), after);
        boolean reviewRequired = type.reviewRequired(objectKey);
        LocalDateTime now = clock.now();
        LocalDateTime effectiveAt = effectiveAt(command, now);
        int announceDays = announceDays(type, objectKey, direction, command, effectiveAt, now);
        if (changes.findInFlight(type.code(), objectKey).isPresent()) {
            throw new BizException(ParamErrorCode.CHANGE_IN_FLIGHT);
        }
        try {
            type.check(new Check(type, objectKey, after));
        } catch (BizException e) {
            throw pairs.withPairHint(type, objectKey, e);
        }

        ParamChangeStatus status = reviewRequired ? ParamTransition.SUBMIT.to()
                : ParamTransition.SUBMIT_WITHOUT_REVIEW.to();
        if (!reviewRequired && command.effectiveMode() == EffectiveMode.ON_APPROVAL) {
            // 不须复核的没有“复核通过”这一步，提交的这一刻就是生效时间
            effectiveAt = now;
        }
        ParamChange draft = ParamChange.builder()
                .changeId(ids.nextId())
                .paramType(type.code())
                .objectKey(objectKey)
                .objectName(limit(type.objectName(objectKey), MAX_OBJECT_NAME))
                .beforeValue(before.orElse(null))
                .afterValue(after)
                .beforeLabel(before.map(value -> limit(type.describe(objectKey, value), MAX_TEXT)).orElse(null))
                .afterLabel(limit(type.describe(objectKey, after), MAX_TEXT))
                .direction(direction)
                .reason(reason)
                .effectiveMode(command.effectiveMode())
                .effectiveAt(effectiveAt)
                .announceDays(announceDays)
                .reviewRequired(reviewRequired)
                .status(status)
                .submitter(Actor.of(user))
                .submittedAt(now)
                .build();

        // 要发的通知和这一行一起写进去：须复核的通知复核人，不须复核的直接待生效，要公告的发公告
        ParamNotice.Kind notice = reviewRequired ? ParamNotice.Kind.REVIEW_PENDING : announcement(type, objectKey);
        ParamChange saved = audit.call(
                ParamAudit.event(type, draft, reviewRequired ? "提交变更" : "提交不须复核的变更").reason(reason)
                        .before(ParamAudit.before(type, draft, null))
                        .after(ParamAudit.after(type, draft, status, null)).build(),
                operation -> {
                    ParamChange inserted = insertWithNumber(type, draft, now, notice);
                    operation.refNo(inserted.changeNo());
                    return inserted;
                });

        if (reviewRequired) {
            events.publish(ParamChangeEventType.SUBMITTED, saved, user.userId(), now);
            notices.dispatchNow(saved.changeId(), ParamNotice.Kind.REVIEW_PENDING);
        } else {
            enteredPending(type, saved, user.userId(), now);
        }
        return view(type, reload(saved.changeId()), user);
    }

    /**
     * 申请编号是“前缀-日期-当日序号”，序号是当日已有的条数加一（变更单不删，所以序号连续）。
     * 两个人同时提交可能算出同一个序号，撞了就重新数一遍再试。
     */
    private ParamChange insertWithNumber(ReviewableChangeType type, ParamChange draft, LocalDateTime now,
            ParamNotice.Kind notice) {
        String prefix = type.numberPrefix() + "-" + now.toLocalDate().format(NUMBER_DATE) + "-";
        for (int attempt = 0; attempt < NUMBER_ATTEMPTS; attempt++) {
            int sequence = changes.countByNoPrefix(prefix) + 1;
            ParamChange change = draft.toBuilder().changeNo(prefix + String.format("%02d", sequence)).build();
            try {
                changes.insert(change, notice);
                return change;
            } catch (ChangeNoConflictException e) {
                // 换下一个序号再试
            } catch (InFlightConflictException e) {
                throw new BizException(ParamErrorCode.CHANGE_IN_FLIGHT, ParamErrorCode.CHANGE_IN_FLIGHT.message(), e);
            }
        }
        throw new BizException(CommonErrorCode.SERVICE_UNAVAILABLE, "现在提交的人太多，请稍后再试");
    }

    static LocalDateTime effectiveAt(SubmitCommand command, LocalDateTime now) {
        if (command.effectiveMode() == EffectiveMode.ON_APPROVAL) {
            if (command.effectiveAt() != null) {
                throw new BizException(ParamErrorCode.EFFECTIVE_TIME_INVALID, "复核通过后即生效的变更不填生效时间");
            }
            return null;
        }
        if (command.effectiveAt() == null) {
            throw new BizException(ParamErrorCode.EFFECTIVE_TIME_INVALID, "请填写生效时间");
        }
        LocalDateTime effectiveAt = command.effectiveAt().truncatedTo(ChronoUnit.MILLIS);
        if (!effectiveAt.isAfter(now)) {
            throw new BizException(ParamErrorCode.EFFECTIVE_TIME_INVALID, "生效时间要晚于现在");
        }
        if (effectiveAt.isAfter(now.plusDays(MAX_EFFECTIVE_AHEAD_DAYS))) {
            throw new BizException(ParamErrorCode.EFFECTIVE_TIME_INVALID,
                    "生效时间最晚是 " + MAX_EFFECTIVE_AHEAD_DAYS + " 天以后");
        }
        return effectiveAt;
    }

    static int announceDays(ReviewableChangeType type, String objectKey, ChangeDirection direction,
            SubmitCommand command, LocalDateTime effectiveAt, LocalDateTime now) {
        if (!type.announces(objectKey)) {
            if (command.announceDays() != null && command.announceDays() != 0) {
                throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "这项变更不需要提前公告，公告天数不用填");
            }
            return 0;
        }
        int min = type.minAnnounceDays(objectKey, direction);
        int days = command.announceDays() == null ? min : command.announceDays();
        if (days < 0 || days > PlatformParams.ANNOUNCE_MAX_DAYS) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                    "提前公告的天数要在 0 到 " + PlatformParams.ANNOUNCE_MAX_DAYS + " 之间");
        }
        if (days < min) {
            throw new BizException(ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT, "这条变更至少要提前 " + min + " 天公告");
        }
        if (days > 0) {
            if (effectiveAt == null) {
                throw new BizException(ParamErrorCode.EFFECTIVE_TIME_INVALID, "要提前公告的变更须指定生效时间");
            }
            if (effectiveAt.isBefore(now.plusDays(days))) {
                throw new BizException(ParamErrorCode.EFFECTIVE_TIME_INVALID,
                        "生效时间要在 " + days + " 天的公告期之后");
            }
        }
        return days;
    }

    // ---------------------------------------------------------------- 复核、驳回

    /** 复核通过（SM-26：另一人复核通过）。 */
    public ChangeView approve(long changeId, String comment) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ParamChange change = require(changeId);
        ReviewableChangeType type = types.require(change.paramType());
        if (change.paired()) {
            pairs.approve(change, comment, user);
            return view(type, reload(changeId), user);
        }
        requireReviewer(type, change, user, "复核通过");
        String opinion = optionalText(comment);
        LocalDateTime now = clock.now();
        LocalDateTime effectiveAt;
        if (change.effectiveMode() == EffectiveMode.ON_APPROVAL) {
            effectiveAt = now;
        } else {
            effectiveAt = change.effectiveAt();
            if (!effectiveAt.isAfter(now) || effectiveAt.isBefore(now.plusDays(change.announceDays()))) {
                throw new BizException(ParamErrorCode.EFFECTIVE_TIME_TOO_CLOSE);
            }
        }
        type.check(new Check(type, change.objectKey(), change.afterValue()));

        Actor reviewer = Actor.of(user);
        audit.run(ParamAudit.event(type, change, "复核通过").reason(opinion)
                .before(ParamAudit.status(change.status()))
                .after(ParamAudit.status(ParamTransition.APPROVE.to())).build(),
                operation -> {
                    if (!changes.approve(changeId, reviewer, now, opinion, effectiveAt,
                            announcement(type, change.objectKey()))) {
                        throw lostRace(changeId, user);
                    }
                });

        ParamChange approved = reload(changeId);
        events.publish(ParamChangeEventType.APPROVED, approved, user.userId(), now);
        enteredPending(type, approved, user.userId(), now);
        return view(type, reload(changeId), user);
    }

    /** 复核驳回（SM-26：复核驳回）。 */
    public ChangeView reject(long changeId, String comment) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ParamChange change = require(changeId);
        ReviewableChangeType type = types.require(change.paramType());
        if (change.paired()) {
            pairs.reject(change, comment, user);
            return view(type, reload(changeId), user);
        }
        requireReviewer(type, change, user, "复核驳回");
        String opinion = requiredText(comment, "请填写驳回的意见");
        LocalDateTime now = clock.now();

        Actor reviewer = Actor.of(user);
        audit.run(ParamAudit.event(type, change, "复核驳回").reason(opinion)
                .before(ParamAudit.status(change.status()))
                .after(ParamAudit.status(ParamTransition.REJECT.to())).build(),
                operation -> {
                    if (!changes.reject(changeId, reviewer, now, opinion)) {
                        throw lostRace(changeId, user);
                    }
                });

        ParamChange rejected = reload(changeId);
        events.publish(ParamChangeEventType.REJECTED, rejected, user.userId(), now);
        return view(type, rejected, user);
    }

    /**
     * 复核、驳回共同的前提，按这个顺序判：有复核的权限；不是提交人自己；现在是待复核。
     * 提交人想复核自己提交的变更，这一次尝试也留痕。
     */
    private void requireReviewer(ReviewableChangeType type, ParamChange change, CurrentUser user, String what) {
        ChangeAccess access = type.access(change.objectKey());
        Permissions.require(access.feature(), AccessLevel.OPERATE, access.reviewAction());
        if (change.submitter().id() == user.userId()) {
            audit.recordFailure(ParamAudit.event(type, change, what + "（提交人复核自己提交的变更，已拒绝）").build(),
                    ParamErrorCode.SELF_REVIEW_FORBIDDEN);
            throw new BizException(ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        }
        if (change.status() != ParamChangeStatus.IN_REVIEW) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
    }

    /** 带条件的更新没有改到行：重新读一遍，说清楚是为什么。 */
    private BizException lostRace(long changeId, CurrentUser user) {
        Optional<ParamChange> now = changes.find(changeId);
        if (now.isPresent() && now.get().status() == ParamChangeStatus.IN_REVIEW
                && now.get().submitter().id() == user.userId()) {
            return new BizException(ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        }
        return new BizException(CommonErrorCode.STATE_CONFLICT);
    }

    // ---------------------------------------------------------------- 撤回、撤销

    /** 提交人撤回（SM-26：提交人撤回）。只有提交人自己能撤回，只能撤回还在待复核的。 */
    public ChangeView withdraw(long changeId) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ParamChange change = require(changeId);
        ReviewableChangeType type = types.require(change.paramType());
        if (change.paired()) {
            pairs.withdraw(change, user);
            return view(type, reload(changeId), user);
        }
        ChangeAccess access = type.access(change.objectKey());
        Permissions.require(access.feature(), AccessLevel.READ);
        if (change.submitter().id() != user.userId()) {
            throw new BizException(CommonErrorCode.FORBIDDEN, "只有提交人可以撤回");
        }
        if (change.status() != ParamChangeStatus.IN_REVIEW) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        LocalDateTime now = clock.now();
        Actor submitter = Actor.of(user);
        audit.run(ParamAudit.event(type, change, "提交人撤回")
                .before(ParamAudit.status(change.status()))
                .after(ParamAudit.status(ParamTransition.WITHDRAW.to())).build(),
                operation -> {
                    if (!changes.withdraw(changeId, submitter, now)) {
                        throw new BizException(CommonErrorCode.STATE_CONFLICT);
                    }
                });
        ParamChange withdrawn = reload(changeId);
        events.publish(ParamChangeEventType.WITHDRAWN, withdrawn, user.userId(), now);
        return view(type, withdrawn, user);
    }

    /**
     * 生效前撤销（SM-26：生效前撤销）。只能撤销还在待生效的；提交人自己、或者有复核权限的人可以撤销，要填原因〔自行决定〕。
     * 和“到时间生效”抢同一行，谁先改到算谁的：已经生效了就撤销不了，只能再提交一条变更改回去。
     */
    public ChangeView cancel(long changeId, String reason) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ParamChange change = require(changeId);
        ReviewableChangeType type = types.require(change.paramType());
        if (change.paired()) {
            pairs.cancel(change, reason, user);
            return view(type, reload(changeId), user);
        }
        ChangeAccess access = type.access(change.objectKey());
        Permissions.require(access.feature(), AccessLevel.READ);
        if (change.submitter().id() != user.userId() && !access.canReview()) {
            throw new BizException(CommonErrorCode.FORBIDDEN, "只有提交人和有复核权限的人可以在生效前撤销");
        }
        if (change.status() != ParamChangeStatus.PENDING_EFFECTIVE) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        String why = requiredText(reason, "请填写撤销的原因");
        LocalDateTime now = clock.now();
        Actor by = Actor.of(user);
        audit.run(ParamAudit.event(type, change, "生效前撤销").reason(why)
                .before(ParamAudit.status(change.status()))
                .after(ParamAudit.status(ParamTransition.CANCEL.to())).build(),
                operation -> {
                    if (!changes.cancel(changeId, by, now, why)) {
                        throw new BizException(CommonErrorCode.STATE_CONFLICT);
                    }
                });
        ParamChange cancelled = reload(changeId);
        events.publish(ParamChangeEventType.CANCELLED, cancelled, user.userId(), now);
        return view(type, cancelled, user);
    }

    /** 进入待生效以后要不要发生效前公告。 */
    private static ParamNotice.Kind announcement(ReviewableChangeType type, String objectKey) {
        return type.announces(objectKey) ? ParamNotice.Kind.ANNOUNCEMENT : null;
    }

    /**
     * 一条变更进入“待生效”以后：要公告的发公告事件；生效时间已经到了的当场生效，不等定时任务。
     * 给下游企业的公告通知不在这里发，由定时任务按变更单上的标记发（{@link ParamNoticeDispatcher}）。
     */
    private void enteredPending(ReviewableChangeType type, ParamChange change, long actorId, LocalDateTime now) {
        if (type.announces(change.objectKey())) {
            events.publish(ParamChangeEventType.ANNOUNCED, change, actorId, now);
        }
        if (change.effectiveAt() != null && !change.effectiveAt().isAfter(now)) {
            // 当场生效不成（例如审计库这一刻写不进去）不算这次提交、复核失败：变更已经是待生效，定时任务会再试
            try {
                activator.activate(change.changeId());
            } catch (RuntimeException e) {
                log.error("变更 {} 当场生效失败，等定时任务再试", change.changeNo(), e);
            }
        }
    }

    // ---------------------------------------------------------------- 查询

    /** 一条变更。要有它那个对象的查看权限。 */
    public ChangeView get(long changeId) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ParamChange change = require(changeId);
        ReviewableChangeType type = types.require(change.paramType());
        Permissions.require(type.access(change.objectKey()).feature(), AccessLevel.READ);
        return view(type, change, user);
    }

    /**
     * 变更记录，新的在前。只返回当前的人有查看权限的对象的变更；“待我复核”只返回有复核权限的。
     *
     * @param paramType 只看这个变更类型；为 null 不限
     * @param objectKey 只看这个对象；为 null 不限。填了它就必须同时填 paramType
     * @param status    只看这个状态；为 null 不限
     */
    public KeysetPage<ChangeView> list(Scope scope, String paramType, String objectKey, ParamChangeStatus status,
            String cursor, int pageSize) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "一页的条数要在 1 到 " + MAX_PAGE_SIZE + " 之间");
        }
        if (objectKey != null && paramType == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "按对象筛选时要同时给出变更类型");
        }
        Scope effectiveScope = scope == null ? Scope.ALL : scope;
        boolean toReview = effectiveScope == Scope.TO_REVIEW;
        if (toReview && status != null && status != ParamChangeStatus.IN_REVIEW) {
            return new KeysetPage<>(List.of(), null);
        }

        Set<String> typeCodes = new TreeSet<>();
        for (ReviewableChangeType type : paramType == null ? types.all() : List.of(types.require(paramType))) {
            boolean relevant = type.accesses().stream()
                    .anyMatch(access -> toReview ? access.canReview() : access.canView());
            if (relevant) {
                typeCodes.add(type.code());
            }
        }
        if (typeCodes.isEmpty()) {
            if (paramType != null) {
                throw new BizException(CommonErrorCode.FORBIDDEN);
            }
            return new KeysetPage<>(List.of(), null);
        }
        Filter filter = new Filter(typeCodes, objectKey, toReview ? ParamChangeStatus.IN_REVIEW : status,
                effectiveScope == Scope.MINE ? user.userId() : null, toReview ? user.userId() : null);

        // 同一个类型里的对象可能归不同的功能管（平台参数就是），所以取出来以后还要按对象再筛一遍；
        // 筛掉以后不够一页就接着往下取。游标始终是“看过的最后一行”，不会漏也不会重
        List<ChangeView> items = new ArrayList<>();
        String next = cursor;
        for (int round = 0; round < LIST_ROUNDS; round++) {
            KeysetPage<ParamChange> page = changes.list(filter, next, pageSize);
            Long lastSeen = null;
            boolean cut = false;
            for (int i = 0; i < page.items().size(); i++) {
                ParamChange change = page.items().get(i);
                lastSeen = change.changeId();
                ReviewableChangeType type = types.require(change.paramType());
                ChangeAccess access = access(type, change);
                if (access != null && (toReview ? access.canReview() : access.canView())) {
                    items.add(view(type, change, user));
                }
                if (items.size() == pageSize) {
                    cut = i < page.items().size() - 1;
                    break;
                }
            }
            boolean more = cut || page.hasMore();
            next = more ? KeysetCursor.encode(List.of(lastSeen)) : null;
            if (!more || items.size() == pageSize) {
                break;
            }
        }
        return new KeysetPage<>(items, next);
    }

    /** 登记了的变更类型里，当前的人看得到的那些。 */
    public List<TypeView> types() {
        RequestContext.requireSide(PortalSide.PLATFORM);
        List<TypeView> views = new ArrayList<>();
        for (ReviewableChangeType type : types.all()) {
            Set<ChangeAccess> accesses = type.accesses();
            if (accesses.stream().noneMatch(ChangeAccess::canView)) {
                continue;
            }
            views.add(new TypeView(type.code(), type.label(), PlatformParams.CHANGE_TYPE.equals(type.code()),
                    accesses.stream().anyMatch(ChangeAccess::canSubmit),
                    accesses.stream().anyMatch(ChangeAccess::canReview)));
        }
        return views;
    }

    /**
     * 平台参数的列表：定义、此刻生效的取值、在途的变更。直接读库，不走缓存。
     * 只返回当前的人有查看权限的参数；一个都看不到按没有权限报错。
     *
     * @param group 只看这一组；为 null 是全部
     */
    public ParamListView params(ParamGroup group) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        List<ParamDefinition> visible = PlatformParams.all().stream()
                .filter(definition -> group == null || definition.group() == group)
                .filter(definition -> Permissions.has(definition.feature(), AccessLevel.READ))
                .toList();
        if (visible.isEmpty()) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        ReviewableChangeType type = types.require(PlatformParams.CHANGE_TYPE);
        List<EffectiveContent> rows = effective.platform().findAll(PlatformParams.CHANGE_TYPE);
        ParamSnapshot snapshot = ParamSnapshots.build(rows, clock.now());
        Map<String, EffectiveContent> rowByCode = new HashMap<>();
        rows.forEach(row -> rowByCode.put(row.objectKey(), row));
        Map<String, ParamChange> inFlight = new HashMap<>();
        changes.findInFlightOfType(PlatformParams.CHANGE_TYPE)
                .forEach(change -> inFlight.put(change.objectKey(), change));

        List<ParamItemView> items = new ArrayList<>();
        for (ParamDefinition definition : visible) {
            ParamChange pending = inFlight.get(definition.code());
            ChangeView pendingView = pending == null ? null : view(type, pending, user);
            boolean canSubmit = Permissions.has(definition.feature(), AccessLevel.OPERATE);
            if (snapshot.unreadableCodes().contains(definition.code())) {
                EffectiveContent row = rowByCode.get(definition.code());
                items.add(new ParamItemView(definition, row.value(), row.value(), row.versionNo(),
                        row.effectiveFrom(), false, false, pendingView, canSubmit));
            } else {
                items.add(ParamItemView.of(snapshot.get(definition), pendingView, canSubmit));
            }
        }
        return new ParamListView(snapshot.revision(), items);
    }

    /** 一个对象此刻生效的内容和在途的变更。 */
    public ObjectView object(String paramType, String objectKey) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ReviewableChangeType type = types.require(paramType);
        String key = objectKey(objectKey);
        Permissions.require(type.access(key).feature(), AccessLevel.READ);
        Optional<EffectiveContent> current = effective.of(type.code()).find(type.code(), key);
        Optional<String> value = current.map(EffectiveContent::value).or(() -> type.defaultValue(key));
        ChangeView inFlight = changes.findInFlight(type.code(), key).map(change -> view(type, change, user))
                .orElse(null);
        return new ObjectView(type.code(), key, type.objectName(key), value.orElse(null),
                value.map(text -> limit(type.describe(key, text), MAX_TEXT)).orElse(null),
                current.map(EffectiveContent::versionNo).orElse(0),
                current.map(EffectiveContent::effectiveFrom).orElse(null), inFlight);
    }

    /** 一个对象生效过的版本，新的在前。 */
    public List<VersionView> versions(String paramType, String objectKey) {
        RequestContext.requireSide(PortalSide.PLATFORM);
        ReviewableChangeType type = types.require(paramType);
        String key = objectKey(objectKey);
        Permissions.require(type.access(key).feature(), AccessLevel.READ);
        return changes.versions(type.code(), key).stream()
                .map(change -> new VersionView(change, change.afterLabel(), pairs.viewOf(change))).toList();
    }

    // ---------------------------------------------------------------- 内部

    private ChangeView view(ReviewableChangeType type, ParamChange change, CurrentUser user) {
        ChangeAccess access = access(type, change);
        boolean mine = change.submitter().id() == user.userId();
        boolean canReview = access != null && access.canReview();
        return new ChangeView(change, type.label(), mine,
                change.status() == ParamChangeStatus.IN_REVIEW && !mine && canReview,
                change.status() == ParamChangeStatus.IN_REVIEW && mine,
                change.status() == ParamChangeStatus.PENDING_EFFECTIVE && (mine || canReview),
                pairs.viewOf(change));
    }

    /** 变更的对象归哪项功能管；这个对象后来不在登记里了（参数被删掉了）时为 null，按看不到处理。 */
    private static ChangeAccess access(ReviewableChangeType type, ParamChange change) {
        try {
            return type.access(change.objectKey());
        } catch (BizException e) {
            return null;
        }
    }

    private Optional<String> currentValue(ReviewableChangeType type, String objectKey) {
        return effective.of(type.code()).find(type.code(), objectKey).map(EffectiveContent::value)
                .or(() -> type.defaultValue(objectKey));
    }

    private ParamChange require(long changeId) {
        return changes.find(changeId).orElseThrow(() -> new BizException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private ParamChange reload(long changeId) {
        return changes.find(changeId).orElseThrow(() -> new BizException(CommonErrorCode.INTERNAL_ERROR));
    }

    private static String objectKey(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "请给出变更的对象");
        }
        if (objectKey.length() > MAX_OBJECT_KEY) {
            throw new BizException(ParamErrorCode.UNKNOWN_OBJECT);
        }
        return objectKey;
    }

    static String requiredText(String text, String missing) {
        if (text == null || text.isBlank()) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, missing);
        }
        return checkedText(text);
    }

    static String optionalText(String text) {
        return text == null || text.isBlank() ? null : checkedText(text);
    }

    private static String checkedText(String text) {
        String trimmed = text.strip();
        if (trimmed.length() > MAX_TEXT) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "原因、意见最多 " + MAX_TEXT + " 个字符");
        }
        return trimmed;
    }

    static String limit(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    /** 检查一条变更和同一类里别的对象冲突不冲突时能看到的东西。 */
    private final class Check implements ChangeCheck {

        private final ReviewableChangeType type;
        private final String objectKey;
        private final String newValue;

        private Check(ReviewableChangeType type, String objectKey, String newValue) {
            this.type = type;
            this.objectKey = objectKey;
            this.newValue = newValue;
        }

        @Override
        public String objectKey() {
            return objectKey;
        }

        @Override
        public String newValue() {
            return newValue;
        }

        @Override
        public Optional<String> currentOf(String otherObjectKey) {
            return currentValue(type, otherObjectKey);
        }

        @Override
        public Optional<String> inFlightOf(String otherObjectKey) {
            return changes.findInFlight(type.code(), otherObjectKey).map(ParamChange::afterValue);
        }
    }
}
