package com.sdp.common.auth.event;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditSide;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;

/**
 * 把身份和权限上需要留痕的事写进审计库（SEC-04、US-S13）。每种事件记成什么，见 backend/README.md“需要留痕的事”的表。
 *
 * <p>留痕写不进去时：
 * <ul>
 *   <li>登录、退出、切换身份：异常原样抛出，由触发的地方决定怎么办（登录不发登录凭据，切换身份不切换）。
 *       切换身份走 {@link #around}：动手之前先写“开始”，写不进去就不动手。</li>
 *   <li>被拒绝类的事件和角色冲突：请求本来就没有放行，留痕失败不改变这个结果，只打错误日志。
 *       不能因为审计库出了问题，把“没有权限”变成别的错误，更不能放行。</li>
 * </ul>
 *
 * <p>被拒绝类的事件量可能很大，写之前先过 {@link RejectionAuditThrottle}。
 *
 * <p>事件里本来就没有登录凭据；这里另外只往审计里放写死的文字、标识和编码，不放请求里带来的原文
 * （没有匹配到接口的地址、对方填的账号都不放）。
 */
public class AuditingSecurityEventListener implements SecurityEventListener, Ordered {

    static final String OBJECT_ACCOUNT = "ACCOUNT";
    static final String OBJECT_PORTAL = "PORTAL";
    static final String OBJECT_API = "API";

    private static final Logger log = LoggerFactory.getLogger(AuditingSecurityEventListener.class);
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,47}");
    private static final Pattern HTTP_METHOD = Pattern.compile("[A-Z]{1,10}");
    private static final String OTHER = "OTHER";
    private static final String SIDE = "所在的端";
    private static final String EFFECTIVE_ROLES = "生效的角色";

    private final Supplier<AuditLogger> auditLogger;
    private final AuditSide appSide;
    private final RejectionAuditThrottle throttle;

    /**
     * @param appSide 不知道当事人在哪一端时（没有登录、凭据无效），按这个应用所在的一端记
     */
    public AuditingSecurityEventListener(Supplier<AuditLogger> auditLogger, AuditSide appSide, Clock clock) {
        this(auditLogger, appSide, new RejectionAuditThrottle(clock, RejectionAuditThrottle.DEFAULT_WINDOW,
                RejectionAuditThrottle.DEFAULT_CAPACITY));
    }

    AuditingSecurityEventListener(Supplier<AuditLogger> auditLogger, AuditSide appSide,
            RejectionAuditThrottle throttle) {
        this.auditLogger = auditLogger;
        this.appSide = appSide;
        this.throttle = throttle;
    }

    /** 排在别的监听者前面：审计没有写进去的登录、切换，不该先在日志里留下“成功”。 */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public void onEvent(SecurityEvent event) {
        switch (event.type()) {
            case LOGIN_SUCCEEDED -> auditLogger.get().record(login(event));
            case LOGOUT -> auditLogger.get().record(logout(event));
            case PORTAL_SWITCHED -> auditLogger.get().record(portalSwitch(event));
            case ROLE_CONFLICT -> roleConflict(event);
            case LOGIN_REJECTED, CREDENTIAL_REJECTED, CROSS_SITE_REJECTED, ACCESS_DENIED, PORTAL_SWITCH_DENIED ->
                    rejected(event);
            default -> throw new IllegalStateException("安全事件 " + event.type() + " 没有定好记成哪种审计动作");
        }
    }

    @Override
    public <T> T around(SecurityEvent event, Supplier<T> work) {
        if (event.type() == SecurityEventType.PORTAL_SWITCHED) {
            return auditLogger.get().call(portalSwitch(event), operation -> work.get());
        }
        return SecurityEventListener.super.around(event, work);
    }

    private void roleConflict(SecurityEvent event) {
        Set<String> carried = new TreeSet<>(event.roles());
        carried.addAll(codes(event.detail().get("suppressed")));
        AuditEvent audit = start(AuditAction.ROLE_CONFLICT, event)
                .object(OBJECT_ACCOUNT, event.account())
                .summary("安全审计员与运营互斥：这个账号同时带了这两个角色，两个都没有生效")
                .before(AuditValues.builder().putCodes("账号带的角色", carried).build())
                .after(AuditValues.builder().putCodes(EFFECTIVE_ROLES, new TreeSet<>(event.roles())).build())
                .build();
        try {
            auditLogger.get().record(audit);
        } catch (RuntimeException e) {
            log.error("角色冲突没有写进审计，两个角色照旧不生效。原因 {}", describe(e));
        }
    }

    private void rejected(SecurityEvent event) {
        String key = throttleKey(event);
        OptionalInt carried = throttle.admit(key);
        if (carried.isEmpty()) {
            return;
        }
        try {
            auditLogger.get().recordFailure(rejection(event, carried.getAsInt()), errorCodeOf(event.type()));
        } catch (RuntimeException e) {
            throttle.notWritten(key, carried.getAsInt());
            log.error("被拒绝的事件没有写进审计，拒绝照旧。事件 {}，原因 {}", event.type(), describe(e));
        }
    }

    private AuditEvent login(SecurityEvent event) {
        return start(AuditAction.LOGIN, event).object(OBJECT_ACCOUNT, event.account()).summary("登录")
                .reason(via(event)).build();
    }

    private AuditEvent logout(SecurityEvent event) {
        return start(AuditAction.LOGOUT, event).object(OBJECT_ACCOUNT, event.account()).summary("退出登录")
                .reason(via(event)).build();
    }

    private AuditEvent portalSwitch(SecurityEvent event) {
        String from = code(event.detail().get("from"));
        String to = code(event.detail().get("to"));
        return start(AuditAction.PORTAL_SWITCH, event)
                .object(OBJECT_PORTAL, to)
                .summary("切换身份")
                .before(AuditValues.builder().put(SIDE, from)
                        .putCodes(EFFECTIVE_ROLES, new TreeSet<>(event.roles())).build())
                .after(AuditValues.builder().put(SIDE, to)
                        .putCodes(EFFECTIVE_ROLES, new TreeSet<>(codes(event.detail().get("toRoles")))).build())
                .build();
    }

    private AuditEvent rejection(SecurityEvent event, int notRecorded) {
        AuditEvent.Builder audit;
        String summary;
        switch (event.type()) {
            case LOGIN_REJECTED -> {
                audit = start(AuditAction.LOGIN, event).reason(event.detail().get("reason"));
                summary = "登录被拒绝";
            }
            case CREDENTIAL_REJECTED -> {
                audit = start(AuditAction.CREDENTIAL_REJECTED, event).reason(code(event.detail().get("reason")));
                summary = "登录凭据验证不通过";
            }
            case CROSS_SITE_REJECTED -> {
                audit = start(AuditAction.CROSS_SITE_REJECTED, event).object(OBJECT_API, apiOf(event));
                summary = "改数据的请求不是本站页面发起的";
            }
            case ACCESS_DENIED -> {
                audit = start(AuditAction.ACCESS_DENIED, event).object(OBJECT_API, apiOf(event))
                        .reason(event.detail().get("reason"));
                summary = "访问被拒绝";
            }
            case PORTAL_SWITCH_DENIED -> {
                audit = start(AuditAction.PORTAL_SWITCH, event)
                        .object(OBJECT_PORTAL, code(event.detail().get("target")))
                        .reason("账号没有要切换到的身份");
                summary = "切换身份被拒绝";
            }
            default -> throw new IllegalStateException(event.type() + " 不是被拒绝类的事件");
        }
        if (notRecorded > 0) {
            summary += "（上一条之后另有 " + notRecorded + " 次同样的拒绝没有逐条记）";
        }
        return audit.summary(summary).build();
    }

    private static ErrorCode errorCodeOf(SecurityEventType type) {
        return switch (type) {
            case LOGIN_REJECTED, CREDENTIAL_REJECTED -> CommonErrorCode.UNAUTHENTICATED;
            case CROSS_SITE_REJECTED -> AuthErrorCode.CROSS_SITE_REQUEST;
            default -> CommonErrorCode.FORBIDDEN;
        };
    }

    /**
     * 同一个键一个窗口里只记一行。键里只放个数有限的东西：
     * 知道是谁的，按人、所在的端、接口（或要切换到的端）分；不知道是谁的，只按事件的种类和原因的类别分——
     * 没有登录的人能随意改的东西（地址、来源、对方填的账号）都不进键，否则换着花样发请求就能绕过限频。
     */
    private static String throttleKey(SecurityEvent event) {
        StringBuilder key = new StringBuilder(96).append(event.type().name());
        if (event.userId() == null) {
            if (event.type() == SecurityEventType.CREDENTIAL_REJECTED) {
                key.append('|').append(code(event.detail().get("reason")));
            }
            return key.toString();
        }
        key.append("|u").append(event.userId()).append('|').append(event.side());
        if (event.type() == SecurityEventType.PORTAL_SWITCH_DENIED) {
            key.append('|').append(code(event.detail().get("target")));
        } else {
            key.append('|').append(apiOf(event));
        }
        return key.toString();
    }

    private AuditEvent.Builder start(AuditAction action, SecurityEvent event) {
        AuditEvent.Builder audit = AuditEvent.of(action).actor(actorOf(event));
        if (!inPortal(event) && event.enterpriseId() != null) {
            // 主体记成“没有登录”的时候，用被操作企业标出这件事和哪家企业有关，这家企业才能在自己的账本里看到
            audit.targetEnterprise(event.enterpriseId());
        }
        return audit;
    }

    /**
     * 当事人已经确定在某一端里的，就是登录的人；别的（没有登录、凭据无效、登录凭据有效但在本板块没有任何身份）
     * 都记成“没有登录”，端按本应用所在的一端。登录凭据有效的，账号名照样带上。
     */
    private AuditActor actorOf(SecurityEvent event) {
        if (inPortal(event)) {
            return AuditActors.of(new CurrentUser(event.userId(), event.enterpriseId(), event.side(), event.roles(),
                    event.account(), null));
        }
        if (event.userId() == null) {
            return AuditActor.anonymous(appSide);
        }
        return new AuditActor(AuditActorType.ANONYMOUS, appSide, null, null, Set.of(),
                AuditActors.accountName(event.account()));
    }

    private static boolean inPortal(SecurityEvent event) {
        return event.userId() != null && event.side() != null
                && (event.side() == PortalSide.PLATFORM || event.enterpriseId() != null);
    }

    /** 接口写成“方法 地址模式”；没有匹配到接口的请求不记地址（地址是对方随便填的）。 */
    private static String apiOf(SecurityEvent event) {
        String pattern = event.detail().get("pattern");
        if (pattern == null || pattern.isBlank()) {
            return "";
        }
        String method = event.detail().get("method");
        return (method != null && HTTP_METHOD.matcher(method).matches() ? method + " " : "") + pattern;
    }

    private static String via(SecurityEvent event) {
        return "stub".equals(event.detail().get("via")) ? "本地替身的登录页" : "";
    }

    /** 只认大写字母、数字、下划线组成的编码，别的一律记成 OTHER：免得说明里的原文混进审计。 */
    private static String code(String value) {
        return value != null && CODE.matcher(value).matches() ? value : OTHER;
    }

    private static List<String> codes(String commaSeparated) {
        if (commaSeparated == null || commaSeparated.isBlank()) {
            return List.of();
        }
        return Arrays.stream(commaSeparated.split(",")).map(AuditingSecurityEventListener::code).toList();
    }

    private static String describe(RuntimeException e) {
        return e instanceof BizException biz ? "错误码 " + biz.errorCode().code() : e.getClass().getSimpleName();
    }
}
