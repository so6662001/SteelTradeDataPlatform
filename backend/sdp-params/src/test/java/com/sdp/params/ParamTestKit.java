package com.sdp.params;

import com.sdp.common.auth.Feature;
import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.SingleObjectChangeType;
import com.sdp.common.params.event.ParamChangeEvent;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.assertj.core.api.Assertions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 测试里搭一套参数中心：存取可以换（内存里的，或者连真库的），时钟能拨，审计和事件记在内存里。
 */
public final class ParamTestKit {

    /** 测试用的人。平台运营后台各角色各一个，再加几个特别的。 */
    public static final CurrentUser OPERATOR = user(9510031L, "op_operator", Role.OP_OPERATOR);
    public static final CurrentUser MASTER = user(9510032L, "op_master", Role.OP_MASTER);
    public static final CurrentUser QUALITY = user(9510033L, "op_quality", Role.OP_QUALITY);
    public static final CurrentUser FINANCE = user(9510034L, "op_finance", Role.OP_FINANCE);
    public static final CurrentUser AUDITOR = user(9510035L, "op_auditor", Role.OP_AUDITOR);
    public static final CurrentUser SUPER = user(9510036L, "op_super", Role.OP_SUPER);
    /** 第二个安全审计员、第二个超级管理员：同一个角色的另一个人。 */
    public static final CurrentUser AUDITOR_2 = user(9510045L, "op_auditor_2", Role.OP_AUDITOR);
    public static final CurrentUser SUPER_2 = user(9510046L, "op_super_2", Role.OP_SUPER);
    /** 上游、下游的企业管理员：不是平台运营后台的人。 */
    public static final CurrentUser UPSTREAM_ADMIN = new CurrentUser(9510051L, 9510001L, PortalSide.UPSTREAM,
            Set.of(Role.UP_ADMIN.code()), "up_admin", "上游管理员");
    public static final CurrentUser DOWNSTREAM_ADMIN = new CurrentUser(9510052L, 9510002L, PortalSide.DOWNSTREAM,
            Set.of(Role.DN_ADMIN.code()), "dn_admin", "下游管理员");

    /** 测试开始时的“现在”：2026-11-23 10:00（东八区）。 */
    public static final LocalDateTime START = LocalDateTime.of(2026, 11, 23, 10, 0);

    /**
     * 测试用的规则型变更：只有一个对象，内容要以 { 开头。归“价格数据管控”管，这一项在矩阵里的格子带限定：
     * 运营是“●（申请）”，安全审计员是“●（复核）”，数据质量专员是“●（隔离处置）”。
     * 提交要“申请”，复核要“复核”。
     */
    public static final class GateRule extends SingleObjectChangeType {

        public static final String CODE = "TEST_GATE_RULE";

        public GateRule() {
            super(CODE, "测试闸口规则", "TGR",
                    new ChangeAccess(Feature.OP_PRICE_CONTROL, FeatureAction.APPLY, FeatureAction.REVIEW));
        }

        @Override
        protected String normalize(String rawValue) {
            String text = rawValue.strip();
            if (!text.startsWith("{")) {
                throw new BizException(ParamErrorCode.VALUE_INVALID, "规则要写成 JSON 对象");
            }
            return text;
        }
    }

    /** 能拨的时钟。 */
    public static final class MutableClock extends Clock {

        private volatile Instant instant;

        MutableClock(LocalDateTime start) {
            set(start);
        }

        public void set(LocalDateTime time) {
            this.instant = time.atZone(ParamClock.ZONE).toInstant();
        }

        public void advance(Duration duration) {
            this.instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ParamClock.ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    public final MutableClock clock = new MutableClock(START);
    public final ParamClock paramClock = new ParamClock(clock);
    public final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    public final List<ParamChangeEvent> events = new CopyOnWriteArrayList<>();
    /** 交到接收方手里的通知，按先后。 */
    public final List<ParamNotice> notices = new CopyOnWriteArrayList<>();
    /** 设成 true 以后接收方每次都出错，用来看“没发成的下一轮再发”。 */
    public volatile boolean noticeHandlerFails;
    public final ParamNoticeDispatcher noticeDispatcher;
    public final ParamChangeStore changes;
    public final EffectiveStores effective;
    public final ChangeTypeRegistry registry;
    public final ParamActivator activator;
    public final ParamChangeService service;

    private final AtomicLong ids;

    /** 全用内存里的存取。 */
    public ParamTestKit() {
        this(new InMemoryParamChangeStore(),
                new EffectiveStores(new InMemoryParamEffectiveStore(), new InMemoryParamEffectiveStore()),
                noTransaction(), 1000L);
    }

    /**
     * @param firstId 变更标识从哪个数起。连真库的测试各用各的一段，互不相撞
     */
    public ParamTestKit(ParamChangeStore changes, EffectiveStores effective, TransactionTemplate transaction,
            long firstId, ReviewableChangeType... extraTypes) {
        this(changes, effective, transaction, firstId, kit -> List.of(), extraTypes);
    }

    /**
     * @param followUps 变更生效时要跟着改别的内容的组件；拿得到这套东西里的审计（{@link #audit}）以后再建
     */
    public ParamTestKit(ParamChangeStore changes, EffectiveStores effective, TransactionTemplate transaction,
            long firstId, Function<ParamTestKit, List<ParamChangeFollowUp>> followUps,
            ReviewableChangeType... extraTypes) {
        this.changes = changes;
        this.effective = effective;
        this.ids = new AtomicLong(firstId);
        List<ReviewableChangeType> types = new ArrayList<>(List.of(new PlatformParamChangeType(), new GateRule()));
        types.addAll(Arrays.asList(extraTypes));
        this.registry = new ChangeTypeRegistry(types, followUps.apply(this));
        ParamEventPublisher publisher = new ParamEventPublisher(event -> events.add((ParamChangeEvent) event));
        this.activator = new ParamActivator(registry, changes, effective, audit, transaction, publisher, paramClock);
        this.noticeDispatcher = new ParamNoticeDispatcher(changes, notice -> {
            if (noticeHandlerFails) {
                throw new IllegalStateException("接收方出错（测试里故意的）");
            }
            notices.add(notice);
        }, paramClock);
        this.service = new ParamChangeService(registry, changes, effective, ids::incrementAndGet, audit, publisher,
                activator, noticeDispatcher, paramClock);
    }

    public LocalDateTime now() {
        return paramClock.now();
    }

    /**
     * 给最小回补批量放一个已经生效的版本 10（直接写进生效表，不走提交和复核，所以不留变更记录、审计和通知）。
     *
     * <p>需求文档 V0.14 起最小回补批量的默认值等于 k（都是 5），而约束是“最小回补批量不能小于 k”，
     * 所以在默认值上 k 一步也调不大（要先把最小回补批量调大并生效）。拿“把 k 调大”当例子来看提交、复核、
     * 生效这些流程的测试，先调这个方法把最小回补批量放到 V0.13 的默认值 10，给 k 留出余地；约束本身没有动。
     * 直接在默认值上的行为由 BackfillParamsReviewTest 最后一节的用例看。
     */
    public ParamTestKit withBackfillBatchHeadroom() {
        LocalDateTime since = START.minusDays(30);
        effective.platform().put(new EffectiveContent(PlatformParams.CHANGE_TYPE,
                PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.code(), 1, "10", since, 0L), since);
        return this;
    }

    /** 以某个人的身份做一件事。 */
    public <T> T as(CurrentUser user, Supplier<T> work) {
        RequestContext.setCurrentUser(user);
        try {
            return work.get();
        } finally {
            RequestContext.clear();
        }
    }

    /** 以某个人的身份做一件事，应当按这个错误码被拒绝。 */
    public BizException rejected(CurrentUser user, Supplier<?> work, ErrorCode expected) {
        BizException error = Assertions.catchThrowableOfType(BizException.class, () -> as(user, work));
        Assertions.assertThat(error).as("应当被拒绝：" + expected).isNotNull();
        Assertions.assertThat(error.errorCode()).isEqualTo(expected);
        return error;
    }

    /** 测试里关闭提前公告时填的原因。 */
    public static final String ANNOUNCE_OFF_REASON = "测试：按监管要求尽快收紧，不提前公告";

    /**
     * 提交一条平台参数的变更，指定时间生效。
     *
     * <p>收紧类的变更现在默认提前 7 天公告。测试里大量用“把 k 调大、不提前、马上生效”来看提交、复核、生效这些流程，
     * 所以这里约定：变更是要公告的收紧类、公告天数又没填（null 或 0）的，按“关闭提前公告并填了原因”提交；
     * 要看默认 7 天、看关闭公告本身的用例，自己拼 {@link SubmitCommand}，不走这里。
     */
    public SubmitCommand platform(String code, String value, LocalDateTime effectiveAt, Integer announceDays) {
        return command(code, value, EffectiveMode.AT_TIME, effectiveAt, announceDays);
    }

    /** 提交一条平台参数的变更，复核通过后即生效。收紧类的按关闭提前公告提交，见 {@link #platform}。 */
    public SubmitCommand platformNow(String code, String value) {
        return command(code, value, EffectiveMode.ON_APPROVAL, null, null);
    }

    private SubmitCommand command(String code, String value, EffectiveMode mode, LocalDateTime effectiveAt,
            Integer announceDays) {
        return command(PlatformParams.CHANGE_TYPE, code, value, "测试用的变更原因", mode, effectiveAt, announceDays);
    }

    /**
     * 拼一条提交，哪种变更类型都可以用：要公告的收紧类变更、公告天数又没填（null 或 0）的，
     * 按“关闭提前公告并填了原因”提交；别的照给的填。
     */
    public SubmitCommand command(String paramType, String objectKey, String value, String reason,
            EffectiveMode mode, LocalDateTime effectiveAt, Integer announceDays) {
        boolean off = (announceDays == null || announceDays == 0) && tightensAnnounced(paramType, objectKey, value);
        return new SubmitCommand(paramType, objectKey, value, reason, mode, effectiveAt,
                off ? null : announceDays, off ? ANNOUNCE_OFF_REASON : null, off ? Boolean.TRUE : null);
    }

    /** 这条变更是不是要公告的收紧类。说不清的（对象不存在、取值不合要求）按不是，让被测的代码自己去拒绝。 */
    private boolean tightensAnnounced(String paramType, String objectKey, String value) {
        try {
            ReviewableChangeType type = registry.require(paramType);
            if (!type.announces(objectKey)) {
                return false;
            }
            String before = effective.of(paramType).find(paramType, objectKey)
                    .map(EffectiveContent::value).or(() -> type.defaultValue(objectKey)).orElse(null);
            return type.direction(objectKey, before, type.normalize(objectKey, value)) == ChangeDirection.TIGHTEN;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 生效前撤销走完两步：applicant 申请，reviewer 复核通过。返回撤销以后的变更。 */
    public ParamViews.ChangeView cancelFully(CurrentUser applicant, CurrentUser reviewer, long changeId,
            String reason) {
        as(applicant, () -> service.cancel(changeId, reason));
        return as(reviewer, () -> service.approveCancel(changeId, null));
    }

    public SubmitCommand gateRule(String value) {
        return new SubmitCommand(GateRule.CODE, SingleObjectChangeType.OBJECT_KEY, value, "测试用的变更原因",
                EffectiveMode.ON_APPROVAL, null, null);
    }

    public List<ParamChangeEventType> eventTypes() {
        return events.stream().map(ParamChangeEvent::type).collect(Collectors.toList());
    }

    public static CurrentUser user(long id, String account, Role... roles) {
        return new CurrentUser(id, null, PortalSide.PLATFORM,
                Arrays.stream(roles).map(Role::code).collect(Collectors.toSet()), account, "测试" + account);
    }

    /** 不连库时的事务：什么都不做。 */
    public static TransactionTemplate noTransaction() {
        return new TransactionTemplate(new PlatformTransactionManager() {

            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        });
    }
}
