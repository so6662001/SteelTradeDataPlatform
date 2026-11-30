package com.sdp.common.auth;

import com.sdp.common.auth.event.SecurityEventPublisher;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.time.Clock;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把登录态里的账号变成“现在在哪一端、哪些角色生效”的登录会话，以及显式切换身份。
 *
 * <p>规则：
 * <ul>
 *   <li>只有一种身份的账号，就在那一端。</li>
 *   <li>同时有上游和下游身份的账号，一个时刻只在一端：在上一次显式切换到的那一端；从来没有切换过的，先在下游经销端
 *       （下游端只有自己企业的数据，上游端能看别的企业的聚合数据，没有明确选择时进披露少的一端）。</li>
 *   <li>角色编码不在 15 个之内的、不属于当前这一端的，不生效。</li>
 *   <li>安全审计员与运营互斥（PRD 01 第 3.4 节）：同一个账号同时带了这两个角色时，两个都不生效，并记一条安全事件。
 *       这是货袋子那边角色分配出了错，本板块不替它挑一个留下。</li>
 * </ul>
 */
public class LoginSessions {

    private static final Logger log = LoggerFactory.getLogger(LoginSessions.class);

    /** 同时有上游和下游身份、从来没有切换过的账号先在哪一端。 */
    static final PortalSide DEFAULT_SIDE_OF_DUAL_ACCOUNT = PortalSide.DOWNSTREAM;

    /** 同一个账号的角色冲突多久记一次事件。每个请求都会解析登录态，不能每次都记。 */
    private static final long CONFLICT_EVENT_INTERVAL_MILLIS = 10 * 60 * 1000L;
    private static final int CONFLICT_MEMORY_LIMIT = 10_000;

    private final ActivePortalStore activePortalStore;
    private final SecurityEventPublisher events;
    private final Clock clock;
    private final Map<Long, Long> conflictReportedAt = new ConcurrentHashMap<>();

    public LoginSessions(ActivePortalStore activePortalStore, SecurityEventPublisher events, Clock clock) {
        this.activePortalStore = activePortalStore;
        this.events = events;
        this.clock = clock;
    }

    /**
     * @return 登录会话。账号在本板块没有任何身份（不是上游、不是下游、也不是平台运营人员）时为空
     */
    public Optional<LoginSession> resolve(LoginAccount account) {
        return currentSide(account).map(side -> sessionOf(account, side));
    }

    /**
     * 显式切换身份（AUTH-02）。只能切到账号已有的身份；切换以后这个账号的请求都按新的一端处理，旧的一端的接口被拒绝。
     *
     * @return 切换以后的登录会话
     */
    public LoginSession switchPortal(LoginSession current, PortalSide target) {
        LoginAccount account = current.account();
        if (target == null || !account.hasSide(target)) {
            events.publish(SecurityEventType.PORTAL_SWITCH_DENIED, current,
                    Map.of("target", String.valueOf(target)));
            throw new BizException(CommonErrorCode.FORBIDDEN, "这个账号没有要切换到的身份");
        }
        if (target == current.side()) {
            return current;
        }
        LoginSession switched = sessionOf(account, target);
        Map<String, String> detail = new LinkedHashMap<>();
        detail.put("from", current.side().name());
        detail.put("to", target.name());
        detail.put("toRoles", switched.roles().stream().map(Role::code).sorted().collect(Collectors.joining(",")));
        // 先留痕再动手：监听者里“开始”写不进去，下面这段不会执行
        return events.around(SecurityEventType.PORTAL_SWITCHED, current, detail, () -> {
            activePortalStore.save(account.enterpriseId(), account.userId(), target);
            return switched;
        });
    }

    private Optional<PortalSide> currentSide(LoginAccount account) {
        Set<PortalSide> sides = account.sides();
        if (sides.isEmpty()) {
            return Optional.empty();
        }
        if (sides.size() == 1) {
            return Optional.of(sides.iterator().next());
        }
        // 走到这里一定是同时有上游和下游身份的企业账号（平台身份不能和企业身份并存）
        Optional<PortalSide> chosen = activePortalStore.find(account.enterpriseId(), account.userId())
                .filter(account::hasSide);
        return Optional.of(chosen.orElse(DEFAULT_SIDE_OF_DUAL_ACCOUNT));
    }

    private LoginSession sessionOf(LoginAccount account, PortalSide side) {
        Set<Role> effective = EnumSet.noneOf(Role.class);
        for (String code : account.rolesBySide().get(side)) {
            Optional<Role> role = Role.fromCode(code).filter(candidate -> candidate.side() == side);
            if (role.isPresent()) {
                effective.add(role.get());
            } else {
                log.debug("账号 {} 在 {} 带了不认识或不属于这一端的角色编码，不生效", account.userId(), side);
            }
        }
        Set<Role> suppressed = EnumSet.noneOf(Role.class);
        if (effective.contains(Role.OP_OPERATOR) && effective.contains(Role.OP_AUDITOR)) {
            effective.remove(Role.OP_OPERATOR);
            effective.remove(Role.OP_AUDITOR);
            suppressed.add(Role.OP_OPERATOR);
            suppressed.add(Role.OP_AUDITOR);
        }
        LoginSession session = new LoginSession(account, side, effective, suppressed);
        if (!suppressed.isEmpty()) {
            reportConflict(session);
        }
        return session;
    }

    private void reportConflict(LoginSession session) {
        long now = clock.millis();
        long userId = session.account().userId();
        Long last = conflictReportedAt.get(userId);
        if (last != null && now - last < CONFLICT_EVENT_INTERVAL_MILLIS) {
            return;
        }
        if (conflictReportedAt.size() >= CONFLICT_MEMORY_LIMIT) {
            conflictReportedAt.clear();
        }
        conflictReportedAt.put(userId, now);
        events.publish(SecurityEventType.ROLE_CONFLICT, session,
                Map.of("suppressed", Role.OP_OPERATOR.code() + "," + Role.OP_AUDITOR.code()));
    }
}
