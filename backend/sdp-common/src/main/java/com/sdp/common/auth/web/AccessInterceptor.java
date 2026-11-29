package com.sdp.common.auth.web;

import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginAuthenticator;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.LoginSessions;
import com.sdp.common.auth.event.SecurityEventPublisher;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;
import org.springframework.web.util.ServletRequestPathUtils;

/**
 * 每个请求开始时解析登录态、填请求上下文、检查接口声明的权限；请求结束时清掉登录的人。
 *
 * <p>规则：
 * <ul>
 *   <li>/api/ 下的地址，以及声明了权限的接口，都要先解析登录态。企业、用户、角色只从登录态来，
 *       请求参数、请求体、请求头里写的一律不看。</li>
 *   <li>没有登录报 1101；登录了但不是这一端的人、角色没有声明的权限点，报 1102。</li>
 *   <li>默认拒绝：/api/ 下的接口没有声明权限的，登录了也报 1102（应用启动时就会因为它失败，这里是第二道）。</li>
 *   <li>改数据的请求不是本站页面发起的，报 1301。</li>
 * </ul>
 *
 * <p>放在拦截器而不是过滤器里，是为了让这里报的错和控制器里报的错走同一个出口，响应格式一致。
 */
public class AccessInterceptor implements HandlerInterceptor {

    /** 请求属性：这个请求的登录会话。 */
    public static final String SESSION_ATTRIBUTE = LoginSession.class.getName();

    private static final Logger log = LoggerFactory.getLogger(AccessInterceptor.class);
    private static final String DENIAL_RECORDED_ATTRIBUTE = AccessInterceptor.class.getName() + ".denialRecorded";
    private static final String API_PREFIX = "/api/";
    private static final String STUB_PREFIX = "/stub/";

    private final ObjectProvider<LoginAuthenticator> authenticator;
    private final LoginSessions loginSessions;
    private final CrossSiteRequestGuard crossSiteGuard;
    private final SecurityEventPublisher events;

    public AccessInterceptor(ObjectProvider<LoginAuthenticator> authenticator, LoginSessions loginSessions,
            CrossSiteRequestGuard crossSiteGuard, SecurityEventPublisher events) {
        this.authenticator = authenticator;
        this.loginSessions = loginSessions;
        this.crossSiteGuard = crossSiteGuard;
        this.events = events;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getDispatcherType() != DispatcherType.REQUEST) {
            // 出错后转到错误页的那一次：第一次已经检查过，这里不带登录的人
            return true;
        }
        String path = pathOf(request);
        boolean underApi = under(API_PREFIX, path, request);
        Optional<AccessRequirement> requirement = handler instanceof HandlerMethod handlerMethod
                ? AccessDeclarations.of(handlerMethod) : Optional.empty();
        if (!underApi && requirement.isEmpty()) {
            if (under(STUB_PREFIX, path, request)) {
                rejectCrossSite(request, path);
            }
            return true;
        }
        rejectCrossSite(request, path);

        Optional<LoginAccount> account = authenticator.getObject().authenticate(request);
        if (account.isEmpty()) {
            throw new BizException(CommonErrorCode.UNAUTHENTICATED);
        }
        Optional<LoginSession> resolved = loginSessions.resolve(account.get());
        if (resolved.isEmpty()) {
            events.publish(SecurityEventType.ACCESS_DENIED, account.get(),
                    detail(request, path, "账号在本板块没有任何身份"));
            request.setAttribute(DENIAL_RECORDED_ATTRIBUTE, Boolean.TRUE);
            throw new BizException(CommonErrorCode.FORBIDDEN, "这个账号还没有开通上下游数据板块的身份");
        }
        LoginSession session = resolved.get();

        if (requirement.isEmpty()) {
            if (handler instanceof ResourceHttpRequestHandler) {
                // /api/ 下不存在的地址：已经登录的人看到“地址不存在”，没有登录的人上面已经报了 1101
                expose(request, session);
                return true;
            }
            deny(request, path, session, "接口没有声明权限");
        } else if (!requirement.get().satisfiedBy(session)) {
            deny(request, path, session, "需要 " + requirement.get().describe());
        }
        expose(request, session);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
            Exception ex) {
        try {
            Object session = request.getAttribute(SESSION_ATTRIBUTE);
            if (session instanceof LoginSession loginSession
                    && response.getStatus() == HttpServletResponse.SC_FORBIDDEN
                    && request.getAttribute(DENIAL_RECORDED_ATTRIBUTE) == null
                    && !events.denialPublishedInCurrentRequest()) {
                // 过了入口的检查，在业务代码里被拒绝的（换了一端、数据范围不对）。
                // 业务代码自己已经发过拒绝事件的（切换到没有的身份）不再补，免得同一次拒绝留两条
                events.publish(SecurityEventType.ACCESS_DENIED, loginSession,
                        detail(request, pathOf(request), "业务代码里拒绝"));
            }
        } catch (RuntimeException e) {
            // 响应已经发出去了（403），这里出什么错都改变不了结果，也不该让它再冒出去
            log.error("请求结束时补记“访问被拒绝”失败：{}", e.getClass().getSimpleName());
        } finally {
            RequestContext.setCurrentUser(null);
        }
    }

    private void expose(HttpServletRequest request, LoginSession session) {
        request.setAttribute(SESSION_ATTRIBUTE, session);
        RequestContext.setCurrentUser(session.toCurrentUser());
    }

    private void deny(HttpServletRequest request, String path, LoginSession session, String reason) {
        events.publish(SecurityEventType.ACCESS_DENIED, session, detail(request, path, reason));
        request.setAttribute(DENIAL_RECORDED_ATTRIBUTE, Boolean.TRUE);
        throw new BizException(CommonErrorCode.FORBIDDEN);
    }

    private void rejectCrossSite(HttpServletRequest request, String path) {
        if (crossSiteGuard.rejects(request)) {
            log.warn("拒绝跨站请求 method={} path={}", request.getMethod(), path);
            events.publish(SecurityEventType.CROSS_SITE_REJECTED, (String) null,
                    detail(request, path, "请求来源不是本站"));
            throw new BizException(AuthErrorCode.CROSS_SITE_REQUEST);
        }
    }

    private static Map<String, String> detail(HttpServletRequest request, String path, String reason) {
        Map<String, String> detail = new LinkedHashMap<>();
        detail.put("method", request.getMethod());
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        // 记地址的模式而不是实际的地址：地址里可能带着别的企业的标识
        detail.put("path", pattern instanceof String matched ? matched : truncate(path));
        if (pattern instanceof String matched
                && request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod) {
            // 只有匹配到接口时才有这一项（落到静态资源的 /** 不算）。审计只认它：没匹配到的地址是对方随便填的，不往审计里放
            detail.put("pattern", matched);
        }
        detail.put("reason", reason);
        return detail;
    }

    private static String truncate(String path) {
        return path.length() <= 200 ? path : path.substring(0, 200);
    }

    private static boolean under(String prefix, String path, HttpServletRequest request) {
        if (path.startsWith(prefix)) {
            return true;
        }
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        return pattern instanceof String matched && matched.startsWith(prefix);
    }

    private static String pathOf(HttpServletRequest request) {
        if (ServletRequestPathUtils.hasCachedPath(request)) {
            return ServletRequestPathUtils.getCachedPathValue(request);
        }
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        return contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)
                ? uri.substring(contextPath.length()) : uri;
    }
}
