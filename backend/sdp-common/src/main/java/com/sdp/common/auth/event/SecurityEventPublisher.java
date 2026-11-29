package com.sdp.common.auth.event;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.Role;
import com.sdp.common.context.RequestContext;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 身份和权限上需要留痕的事，全部从这里发出去。要知道有哪些留痕的点，查这个类的方法被谁调用。
 * 写进审计库的是 {@link AuditingSecurityEventListener}，写进应用日志的是 {@link LoggingSecurityEventListener}。
 */
public class SecurityEventPublisher {

    private final List<SecurityEventListener> listeners;
    private final Clock clock;
    /** 这个线程上最近一次发出“被拒绝”事件的是哪个请求。一个请求从头到尾在一个线程上，用追踪号就能认出来。 */
    private final ThreadLocal<String> deniedRequestId = new ThreadLocal<>();

    public SecurityEventPublisher(List<SecurityEventListener> listeners, Clock clock) {
        this.listeners = List.copyOf(listeners);
        this.clock = clock;
    }

    /** 当事人是已经解析出来的登录会话。 */
    public void publish(SecurityEventType type, LoginSession session, Map<String, String> detail) {
        publish(eventOf(type, session, detail));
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
        rememberDenial(event);
        for (SecurityEventListener listener : listeners) {
            listener.onEvent(event);
        }
    }

    /**
     * 这件事带着一个要动手做的动作（切换身份）：把动作交给监听者包起来，
     * 审计的监听者先写“开始”、写不进去就不动手，做完再按结果写一行。排在前面的监听者包在外面。
     *
     * @return 动作的返回值
     */
    public <T> T around(SecurityEventType type, LoginSession session, Map<String, String> detail, Supplier<T> work) {
        SecurityEvent event = eventOf(type, session, detail);
        rememberDenial(event);
        Supplier<T> chain = work;
        for (int i = listeners.size() - 1; i >= 0; i--) {
            SecurityEventListener listener = listeners.get(i);
            Supplier<T> inner = chain;
            chain = () -> listener.around(event, inner);
        }
        return chain.get();
    }

    /**
     * 当前这个请求里是不是已经发过“被拒绝”的事件（没有权限、切换身份被拒绝）。
     * 请求结束时补记“业务代码里拒绝”之前先问一下，免得同一次拒绝留两条。
     */
    public boolean denialPublishedInCurrentRequest() {
        String requestId = RequestContext.requestId();
        return requestId != null && requestId.equals(deniedRequestId.get());
    }

    private void rememberDenial(SecurityEvent event) {
        if ((event.type() == SecurityEventType.ACCESS_DENIED || event.type() == SecurityEventType.PORTAL_SWITCH_DENIED)
                && event.requestId() != null) {
            deniedRequestId.set(event.requestId());
        }
    }

    private SecurityEvent eventOf(SecurityEventType type, LoginSession session, Map<String, String> detail) {
        return new SecurityEvent(type, clock.instant(), RequestContext.requestId(), session.account().userId(),
                session.account().account(), session.account().enterpriseId(), session.side(),
                session.roles().stream().map(Role::code).collect(Collectors.toSet()), detail);
    }
}
