package com.sdp.common.auth.event;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.Role;
import com.sdp.common.context.RequestContext;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 身份和权限上需要留痕的事，全部从这里发出去。这是和审计组件之间唯一的接缝：
 * 要知道有哪些留痕的点，查这个类的方法被谁调用；要接审计组件，登记一个 {@link SecurityEventListener}。
 */
public class SecurityEventPublisher {

    private final List<SecurityEventListener> listeners;
    private final Clock clock;

    public SecurityEventPublisher(List<SecurityEventListener> listeners, Clock clock) {
        this.listeners = List.copyOf(listeners);
        this.clock = clock;
    }

    /** 当事人是已经解析出来的登录会话。 */
    public void publish(SecurityEventType type, LoginSession session, Map<String, String> detail) {
        publish(new SecurityEvent(type, clock.instant(), RequestContext.requestId(), session.account().userId(),
                session.account().account(), session.account().enterpriseId(), session.side(),
                session.roles().stream().map(Role::code).collect(Collectors.toSet()), detail));
    }

    /** 当事人是登录态里的账号，还没有（或不需要）确定在哪一端。 */
    public void publish(SecurityEventType type, LoginAccount account, Map<String, String> detail) {
        publish(new SecurityEvent(type, clock.instant(), RequestContext.requestId(), account.userId(),
                account.account(), account.enterpriseId(), null, null, detail));
    }

    /** 不知道当事人是谁，或者只知道账号。 */
    public void publish(SecurityEventType type, String account, Map<String, String> detail) {
        publish(new SecurityEvent(type, clock.instant(), RequestContext.requestId(), null, account, null, null,
                null, detail));
    }

    public void publish(SecurityEvent event) {
        for (SecurityEventListener listener : listeners) {
            listener.onEvent(event);
        }
    }
}
