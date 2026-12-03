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
 * 参数与规则变更的流程：提交、复核通过、驳回、撤回、申请生效前撤销、复核撤销，以及页面要的各种查询。
 * 状态和转换照 PRD 04 的 SM-26（{@link ParamTransition}）。
 *
 * <p>这里强制的规则：
 * <ul>
 *   <li>只有平台运营后台的人能用；每个对象归权限矩阵里的哪项功能管由变更类型说了算（{@link ChangeAccess}），
 *       看要“只读”，提交、申请撤销要“可操作 + 提交的动作”，复核、驳回、复核撤销要“可操作 + 复核的动作”；</li>
 *   <li>提交人不能复核（通过或驳回）自己提交的变更。按用户标识比，不看角色：同一个账号换了角色也还是同一个人。
 *       服务层先判一次，更新语句的条件里再带一次；</li>
 *   <li>改状态都是带条件的更新，改不到就是别人已经先动过了，按“当前状态不允许这个操作”报错；</li>
 *   <li>同一个对象同时只能有一条在途（待复核、待生效、撤销待复核）的变更。待生效的要先撤销才能重新提交
 *       （业务方 2026-12-01 确认，需求文档 21.17）；</li>
 *   <li>要向下游公告的变更（业务方 2026-12-01 确认，需求文档 21.17 至 21.20）：放宽类至少提前 7 天，不能关闭；
 *       收紧类默认提前 7 天，可以关闭，关闭必须填原因。天数 1 到 60。公告到发出日（生效时间减提前天数）才发出；
 *       复核时已经过了发出日的不能通过，只能驳回后重新提交，公告期不缩短。关闭了公告的在生效时通知下游；</li>
 *   <li>生效前撤销要另一人复核（需求文档 21.18、21.19）：对这个对象有提交变更权限的人都可以申请，原因必填；
 *       申请以后变更是“撤销待复核”，仍按原定时间生效；申请撤销的人以外、有复核权限的人复核通过才算撤销，
 *       驳回的回到待生效。不须复核的变更照原来一个人就能撤销〔暂定，OQ-304〕；</li>
 *   <li>生效以后的版本不能改，要改只能再提交一条新的变更；</li>
 *   <li>“一起改”的变更单是连在一起的两条或三条变更、一个申请编号（{@link ParamPairChanges}）：对其中任何一条做复核、
 *       驳回、撤回、申请撤销、复核撤销，都是整张单一起，规则和上面的一样。</li>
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
        /** 待我复核：待复核、不是我提交的，或者撤销待复核、不是我申请撤销的；我有复核的权限 */
        TO_REVIEW,
        /** 我提交的 */
        MINE
    }

    /** 申请撤销的人想复核自己的撤销申请时，留痕的摘要后缀和给他的提示。 */
    static final String SELF_CANCEL_REVIEW_NOTE = "（申请撤销的人复核自己的撤销申请，已拒绝）";
    static final String SELF_CANCEL_REVIEW_MESSAGE = "申请撤销的人不能复核自己提出的撤销申请，要由另一人复核";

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
     * 提交一张“一起改”的变更单：调大格子阈值 k，同时调大 k_价、最小回补批量里的一项或两项，一个申请编号，
     * 一次复核、同时生效（{@link ParamPairChanges}）。返回主的那一条变更（k），{@link ChangeView#pair()} 里是别的各条。
     * 之后对其中任何一条做复核、驳回、撤回、申请撤销、复核撤销，都是整张单一起。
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
        Announce announce = announce(type, objectKey, direction, command, effectiveAt, now);
        Optional<ParamChange> inFlight = changes.findInFlight(type.code(), objectKey);
        if (inFlight.isPresent()) {
            throw new BizException(ParamErrorCode.CHANGE_IN_FLIGHT, inFlightMessage(inFlight.get(), null));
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
        // 这条变更生效时会跟着改的别的对象（只算不写），随变更单存下；生效时按那一刻的实际情况另算
        ParamChangeImpact impact = types.impactAtSubmit(type.code(), objectKey, before.orElse(null), after);
        ParamChange draft = ParamChange.builder()
                .changeId(ids.nextId())
                .paramType(type.code())
                .objectKey(objectKey)
                .objectName(limit(type.objectName(objectKey), MAX_OBJECT_NAME))
                .beforeValue(before.orElse(null))
                .afterValue(after)
                .impact(impact == null ? null : impact.toJson())
                .beforeLabel(before.map(value -> limit(type.describe(objectKey, value), MAX_TEXT)).orElse(null))
                .afterLabel(limit(type.describe(objectKey, after), MAX_TEXT))
                .direction(direction)
                .reason(reason)
                .effectiveMode(command.effectiveMode())
                .effectiveAt(effectiveAt)
                .announceDays(announce.days())
                .announceOffReason(announce.offReason())
                .announceAt(announce.announceAt())
                .reviewRequired(reviewRequired)
                .status(status)
                .submitter(Actor.of(user))
                .submittedAt(now)
                .build();

        // 要发的通知和这一行一起写进去：须复核的通知复核人；不须复核的直接待生效，开着提前公告的排上公告（到发出日才发）
        ParamNotice.Kind notice = reviewRequired ? ParamNotice.Kind.REVIEW_PENDING : announcement(draft);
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
            enteredPending(saved, user.userId(), now);
        }
        return view(type, reload(saved.changeId()), user);
    }

    /**
     * 申请编号是“前缀-日期-当日序号”，序号是当日已经用掉的编号个数加一（变更单不删，所以序号连续）。
     * 两个人同时提交可能算出同一个序号，撞了就重新数一遍再试。
     */
    private ParamChange insertWithNumber(ReviewableChangeType type, ParamChange draft, LocalDateTime now,
            ParamNotice.Kind notice) {
        String prefix = type.numberPrefix() + "-" + now.toLocalDate().format(NUMBER_DATE) + "-";
        int tried = 0;
        for (int attempt = 0; attempt < NUMBER_ATTEMPTS; attempt++) {
            int sequence = nextSequence(changes.countByNoPrefix(prefix), tried);
            tried = sequence;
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

    /**
     * 下一个要试的当日序号：已经用掉的个数加一；刚试过的那个撞了、重新数出来的还不比它大，就再往后挪一个。
     * 后一种情形是当日的序号中间有空号——老的“两项一起改”变更单并成一个申请编号以后（迁移脚本 V273），
     * 随行的一行让出来的那个编号不再用，用掉的个数比最大的序号小。不往后挪的话每次重数都是同一个撞了的号。
     *
     * @param used  当日已经用掉的编号个数
     * @param tried 这一次提交里上一个试过、撞了的序号；还没试过为 0
     */
    static int nextSequence(int used, int tried) {
        return Math.max(used + 1, tried + 1);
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

    /**
     * 一条变更的提前公告怎么定。
     *
     * @param days       提前公告的天数；关闭了公告、或者这条变更不用公告的是 0
     * @param offReason  关闭提前公告的原因；没有关闭、或者不用公告的为 null
     * @param announceAt 公告的发出日：生效时间减提前天数；不提前公告的为 null
     */
    record Announce(int days, String offReason, LocalDateTime announceAt) {

        /** 两个里面更严的一个：提前得多的。一张变更单上各项各算一遍以后取它。 */
        Announce stricter(Announce other) {
            return other.days > days ? other : this;
        }
    }

    /**
     * 算一条变更的提前公告，不合规则的拒绝（需求文档 21.17 至 21.20）：
     * <ul>
     *   <li>不用公告的变更：天数、关闭开关、关闭原因都不用填，填了拒绝；</li>
     *   <li>放宽类（{@link ReviewableChangeType#minAnnounceDays} 大于 0）：不能关闭，天数不能比要求的少，不填取要求的最少天数；</li>
     *   <li>收紧类：默认 {@link PlatformParams#TIGHTEN_ANNOUNCE_DEFAULT_DAYS} 天；可以关闭，关闭必须填原因；</li>
     *   <li>开着公告时天数 {@link PlatformParams#ANNOUNCE_MIN_DAYS} 到 {@link PlatformParams#ANNOUNCE_MAX_DAYS}，
     *       必须指定生效时间，并且离现在不少于这么多天。没有“天数填 0 当作关闭”这种填法。</li>
     * </ul>
     */
    static Announce announce(ReviewableChangeType type, String objectKey, ChangeDirection direction,
            SubmitCommand command, LocalDateTime effectiveAt, LocalDateTime now) {
        boolean off = command.announceOffRequested();
        boolean reasonGiven = command.announceOffReason() != null && !command.announceOffReason().isBlank();
        if (!type.announces(objectKey)) {
            if (command.announceDays() != null && command.announceDays() != 0) {
                throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "这项变更不需要提前公告，公告天数不用填");
            }
            if (off) {
                throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "这项变更不需要提前公告，没有公告可以关闭");
            }
            if (reasonGiven) {
                throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "这项变更不需要提前公告，关闭公告的原因不用填");
            }
            return new Announce(0, null, null);
        }
        int required = type.minAnnounceDays(objectKey, direction);
        if (off) {
            if (required > 0) {
                throw new BizException(ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT,
                        "只有收紧类的变更可以关闭提前公告，这条变更至少要提前 " + required + " 天公告");
            }
            if (command.announceDays() != null) {
                throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "关闭了提前公告，公告天数不用填");
            }
            if (!reasonGiven) {
                throw new BizException(ParamErrorCode.ANNOUNCE_OFF_REASON_REQUIRED);
            }
            return new Announce(0, checkedText(command.announceOffReason()), null);
        }
        int days = command.announceDays() != null ? command.announceDays()
                : required > 0 ? required : PlatformParams.TIGHTEN_ANNOUNCE_DEFAULT_DAYS;
        if (days < PlatformParams.ANNOUNCE_MIN_DAYS || days > PlatformParams.ANNOUNCE_MAX_DAYS) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                    "提前公告的天数要在 " + PlatformParams.ANNOUNCE_MIN_DAYS + " 到 " + PlatformParams.ANNOUNCE_MAX_DAYS
                            + " 之间；不提前公告的要关闭提前公告并填写原因，不是把天数填成 0");
        }
        if (reasonGiven) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "提前公告没有关闭，关闭公告的原因不用填");
        }
        if (days < required) {
            throw new BizException(ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT, "这条变更至少要提前 " + required + " 天公告");
        }
        if (effectiveAt == null) {
            throw new BizException(ParamErrorCode.EFFECTIVE_TIME_INVALID, "要提前公告的变更须指定生效时间");
        }
        if (effectiveAt.isBefore(now.plusDays(days))) {
            throw new BizException(ParamErrorCode.EFFECTIVE_TIME_INVALID,
                    "生效时间要在 " + days + " 天的公告期之后");
        }
        return new Announce(days, null, effectiveAt.minusDays(days));
    }

    /** 公告的发出日。老数据（补迁移以前的行）没有记的，按生效时间减提前天数现算。 */
    static LocalDateTime announceAtOf(ParamChange change) {
        if (change.announceAt() != null || !change.announceOn() || change.effectiveAt() == null) {
            return change.announceAt();
        }
        return change.effectiveAt().minusDays(change.announceDays());
    }

    /**
     * 复核通过时定生效时间：“复核通过后即生效”的就是现在；指定了时间的不变，但生效时间已经过了、或者已经过了公告的发出日的
     * 不能通过（3534），只能驳回或由提交人撤回以后重新提交，公告期不缩短、生效时间不顺延（业务方 2026-12-01 确认，OQ-305）。
     */
    static LocalDateTime effectiveAtOnApproval(ParamChange change, LocalDateTime now) {
        if (change.effectiveMode() == EffectiveMode.ON_APPROVAL) {
            return now;
        }
        LocalDateTime effectiveAt = change.effectiveAt();
        LocalDateTime announceAt = announceAtOf(change);
        if (!effectiveAt.isAfter(now) || (announceAt != null && now.isAfter(announceAt))) {
            throw new BizException(ParamErrorCode.EFFECTIVE_TIME_TOO_CLOSE);
        }
        return effectiveAt;
    }

    /**
     * 这个对象已有在途的变更时给提交的人看的话：待复核的等它处理完；待生效的要先撤销；撤销待复核的等撤销复核通过。
     *
     * @param name 对象的名称，一起改的变更单里要说明是哪一项；单项变更为 null
     */
    static String inFlightMessage(ParamChange existing, String name) {
        String subject = name == null ? "这个对象" : "“" + name + "”";
        return switch (existing.status()) {
            case PENDING_EFFECTIVE -> subject + "已有一条复核通过、还没有生效的变更，要先撤销待生效的变更再重新提交";
            case CANCEL_REVIEW -> subject + "已有一条复核通过、还没有生效的变更，它的撤销申请正在等另一人复核，撤销复核通过以后才能重新提交";
            default -> subject + "已有一条待复核的变更，要等它复核通过并生效、被驳回或者撤回以后才能提交新的";
        };
    }

    /** 这条变更现在的撤销申请是不是这个人提的。 */
    static boolean cancelAppliedBy(ParamChange change, CurrentUser user) {
        return change.cancelRequest() != null && change.cancelRequest().applicant() != null
                && change.cancelRequest().applicant().id() == user.userId();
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
        LocalDateTime effectiveAt = effectiveAtOnApproval(change, now);
        type.check(new Check(type, change.objectKey(), change.afterValue()));

        Actor reviewer = Actor.of(user);
        audit.run(ParamAudit.event(type, change, "复核通过").reason(opinion)
                .before(ParamAudit.status(change.status()))
                .after(ParamAudit.status(ParamTransition.APPROVE.to())).build(),
                operation -> {
                    if (!changes.approve(changeId, reviewer, now, opinion, effectiveAt, announcement(change))) {
                        throw lostRace(changeId, user);
                    }
                });

        ParamChange approved = reload(changeId);
        events.publish(ParamChangeEventType.APPROVED, approved, user.userId(), now);
        enteredPending(approved, user.userId(), now);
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
     * 申请生效前撤销（SM-26：申请生效前撤销，填写原因）。只能对还在待生效的申请，原因必填。
     * 对这个对象有提交变更权限的人都可以申请，不限原提交人（业务方 2026-12-01 确认，OQ-295）；只读的人不行。
     *
     * <p>须复核的变更：申请以后是“撤销待复核”，还不是已撤销，到了原定的生效时间照常生效；
     * 要申请人以外的另一人复核通过才算撤销（{@link #approveCancel}），驳回的回到待生效（{@link #rejectCancel}）。
     * 不须复核的变更：照原来一个人就能撤销，申请即撤销〔暂定，OQ-304〕。
     *
     * <p>和“到时间生效”抢同一行，谁先改到算谁的：已经生效了就撤销不了，只能再提交一条变更改回去。
     */
    public ChangeView cancel(long changeId, String reason) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ParamChange change = require(changeId);
        ReviewableChangeType type = types.require(change.paramType());
        if (change.paired()) {
            pairs.requestCancel(change, reason, user);
            return view(type, reload(changeId), user);
        }
        ChangeAccess access = type.access(change.objectKey());
        Permissions.require(access.feature(), AccessLevel.OPERATE, access.submitAction());
        if (change.status() != ParamChangeStatus.PENDING_EFFECTIVE) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        String why = requiredText(reason, "请填写撤销的原因");
        LocalDateTime now = clock.now();
        Actor by = Actor.of(user);
        if (!change.reviewRequired()) {
            audit.run(ParamAudit.event(type, change, "生效前撤销（不须复核的变更）").reason(why)
                    .before(ParamAudit.status(change.status()))
                    .after(ParamAudit.status(ParamTransition.CANCEL_WITHOUT_REVIEW.to())).build(),
                    operation -> {
                        if (!changes.cancel(changeId, by, now, why)) {
                            throw new BizException(CommonErrorCode.STATE_CONFLICT);
                        }
                    });
            ParamChange cancelled = reload(changeId);
            events.publish(ParamChangeEventType.CANCELLED, cancelled, user.userId(), now);
            return view(type, cancelled, user);
        }
        audit.run(ParamAudit.event(type, change, "申请生效前撤销").reason(why)
                .before(ParamAudit.cancel(change.status(), null, null))
                .after(ParamAudit.cancel(ParamTransition.REQUEST_CANCEL.to(), ParamCancelStatus.APPLIED, null))
                .build(),
                operation -> {
                    if (!changes.requestCancel(changeId, by, now, why)) {
                        throw new BizException(CommonErrorCode.STATE_CONFLICT);
                    }
                });
        ParamChange requested = reload(changeId);
        events.publish(ParamChangeEventType.CANCEL_REQUESTED, requested, user.userId(), now);
        notices.dispatchNow(changeId, ParamNotice.Kind.CANCEL_REVIEW_PENDING);
        return view(type, reload(changeId), user);
    }

    /**
     * 复核通过撤销（SM-26：另一人复核通过撤销）。变更这才算撤销；已经发过公告的，通知全部下游原公告作废，
     * 没发过的不通知、排着的公告不再发（需求文档 21.18、21.19）。
     */
    public ChangeView approveCancel(long changeId, String comment) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ParamChange change = require(changeId);
        ReviewableChangeType type = types.require(change.paramType());
        if (change.paired()) {
            pairs.approveCancel(change, comment, user);
            return view(type, reload(changeId), user);
        }
        requireCancelReviewer(type, change, user, "复核通过撤销");
        String opinion = optionalText(comment);
        LocalDateTime now = clock.now();
        Actor reviewer = Actor.of(user);
        audit.run(ParamAudit.event(type, change, "复核通过撤销").reason(opinion)
                .before(ParamAudit.cancel(change.status(), ParamCancelStatus.APPLIED, null))
                .after(ParamAudit.cancel(ParamTransition.APPROVE_CANCEL.to(), ParamCancelStatus.APPROVED, null))
                .build(),
                operation -> {
                    if (!changes.approveCancel(changeId, reviewer, now, opinion)) {
                        throw lostCancelRace(changeId, user);
                    }
                });
        ParamChange cancelled = reload(changeId);
        events.publish(ParamChangeEventType.CANCELLED, cancelled, user.userId(), now);
        return view(type, cancelled, user);
    }

    /** 驳回撤销（SM-26：撤销被驳回）。意见必填；变更回到待生效，生效时间不变，以后可以再次申请撤销〔暂定，OQ-304〕。 */
    public ChangeView rejectCancel(long changeId, String comment) {
        CurrentUser user = RequestContext.requireSide(PortalSide.PLATFORM);
        ParamChange change = require(changeId);
        ReviewableChangeType type = types.require(change.paramType());
        if (change.paired()) {
            pairs.rejectCancel(change, comment, user);
            return view(type, reload(changeId), user);
        }
        requireCancelReviewer(type, change, user, "驳回撤销");
        String opinion = requiredText(comment, "请填写驳回撤销的意见");
        LocalDateTime now = clock.now();
        Actor reviewer = Actor.of(user);
        audit.run(ParamAudit.event(type, change, "驳回撤销").reason(opinion)
                .before(ParamAudit.cancel(change.status(), ParamCancelStatus.APPLIED, null))
                .after(ParamAudit.cancel(ParamTransition.REJECT_CANCEL.to(), ParamCancelStatus.REJECTED, null))
                .build(),
                operation -> {
                    if (!changes.rejectCancel(changeId, reviewer, now, opinion)) {
                        throw lostCancelRace(changeId, user);
                    }
                });
        ParamChange back = reload(changeId);
        events.publish(ParamChangeEventType.CANCEL_REJECTED, back, user.userId(), now);
        return view(type, back, user);
    }

    /**
     * 复核撤销、驳回撤销共同的前提，按这个顺序判：有复核的权限；现在是撤销待复核；不是申请撤销的人自己。
     * 只排除申请撤销的人（业务方 2026-12-01 确认）：原变更的提交人、复核人都可以复核撤销。
     * 申请人想复核自己的撤销申请，这一次尝试也留痕。
     */
    private void requireCancelReviewer(ReviewableChangeType type, ParamChange change, CurrentUser user,
            String what) {
        ChangeAccess access = type.access(change.objectKey());
        Permissions.require(access.feature(), AccessLevel.OPERATE, access.reviewAction());
        if (change.status() != ParamChangeStatus.CANCEL_REVIEW) {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }
        if (cancelAppliedBy(change, user)) {
            audit.recordFailure(ParamAudit.event(type, change, what + SELF_CANCEL_REVIEW_NOTE).build(),
                    ParamErrorCode.SELF_REVIEW_FORBIDDEN);
            throw new BizException(ParamErrorCode.SELF_REVIEW_FORBIDDEN, SELF_CANCEL_REVIEW_MESSAGE);
        }
    }

    private BizException lostCancelRace(long changeId, CurrentUser user) {
        Optional<ParamChange> now = changes.find(changeId);
        if (now.isPresent() && now.get().status() == ParamChangeStatus.CANCEL_REVIEW
                && cancelAppliedBy(now.get(), user)) {
            return new BizException(ParamErrorCode.SELF_REVIEW_FORBIDDEN, SELF_CANCEL_REVIEW_MESSAGE);
        }
        return new BizException(CommonErrorCode.STATE_CONFLICT);
    }

    /** 进入待生效以后要不要排上生效前公告：开着提前公告的排上，到发出日才发。 */
    private static ParamNotice.Kind announcement(ParamChange change) {
        return change.announceOn() ? ParamNotice.Kind.ANNOUNCEMENT : null;
    }

    /**
     * 一条变更进入“待生效”以后：开着提前公告的发“公告已排定”的事件；生效时间已经到了的当场生效，不等定时任务。
     * 给下游企业的公告不在这里发，到发出日由定时任务按变更单上的标记发（{@link ParamNoticeDispatcher}）。
     */
    private void enteredPending(ParamChange change, long actorId, LocalDateTime now) {
        if (change.announceOn()) {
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
     * 变更记录，新的在前。只返回当前的人有查看权限的对象的变更；“待我复核”只返回有复核权限的，
     * 里面有等复核的变更，也有等复核的撤销申请。按“待生效”筛的时候把“撤销待复核”的一起带出来：它仍排在待生效的变更里。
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
        if (toReview && status != null && status != ParamChangeStatus.IN_REVIEW
                && status != ParamChangeStatus.CANCEL_REVIEW) {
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
        Filter filter = new Filter(typeCodes, objectKey, status,
                effectiveScope == Scope.MINE ? user.userId() : null, null, toReview ? user.userId() : null);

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
        boolean canSubmit = access != null && access.canSubmit();
        ParamViews.PairView pair = pairs.viewOf(change);
        // 公告发没发只记在主的一条上；一起改的变更单要每一项都有权限才能动
        ParamChange noticeRow = change;
        if (pair != null) {
            for (ParamChange partner : pair.partners()) {
                ChangeAccess other = access(type, partner);
                canReview &= other != null && other.canReview();
                canSubmit &= other != null && other.canSubmit();
                if (partner.pairLead()) {
                    noticeRow = partner;
                }
            }
        }
        return new ChangeView(change, type.label(), mine,
                change.status() == ParamChangeStatus.IN_REVIEW && !mine && canReview,
                change.status() == ParamChangeStatus.IN_REVIEW && mine,
                change.status() == ParamChangeStatus.PENDING_EFFECTIVE && canSubmit,
                pair,
                change.status() == ParamChangeStatus.CANCEL_REVIEW && !cancelAppliedBy(change, user) && canReview,
                announceAtOf(change), noticeRow.announceStartedAt());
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
