package com.sdp.common.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.auth.AuthTestSupport;
import com.sdp.common.auth.AuthTestSupport.InMemoryActivePortalStore;
import com.sdp.common.auth.AuthTestSupport.RecordingListener;
import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginAuthenticator;
import com.sdp.common.auth.LoginSessions;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.auth.event.SecurityEventPublisher;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 默认拒绝的第二道：/api/ 下没有声明权限的接口，万一绕过了启动检查进了运行中的应用，请求到达时也被拒绝。
 * 这种接口在真的应用里起不来（见 AccessStartupTest），所以这里直接调拦截器。
 */
class AccessInterceptorDefaultDenyTest {

    static class Handlers {

        public String undeclared() {
            return "leak";
        }

        @RequireLogin
        public String declared() {
            return "ok";
        }
    }

    private final RecordingListener listener = new RecordingListener();
    private final SecurityEventPublisher events = new SecurityEventPublisher(List.of(listener), Clock.systemUTC());
    private LoginAccount loggedIn;

    private final AccessInterceptor interceptor = new AccessInterceptor(provider(), new LoginSessions(
            new InMemoryActivePortalStore(), events, Clock.systemUTC()), new CrossSiteRequestGuard(List.of()), events);

    private ObjectProvider<LoginAuthenticator> provider() {
        LoginAuthenticator authenticator = request -> Optional.ofNullable(loggedIn);
        return new ObjectProvider<>() {
            @Override
            public LoginAuthenticator getObject() {
                return authenticator;
            }
        };
    }

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    private static HandlerMethod handler(String method) throws NoSuchMethodException {
        return new HandlerMethod(new Handlers(), Handlers.class.getMethod(method));
    }

    @Test
    void api下没有声明权限的接口_没登录1101_登录了1102_并留痕() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/biz/secret");
        assertError(() -> interceptor.preHandle(request, new MockHttpServletResponse(), handler("undeclared")),
                CommonErrorCode.UNAUTHENTICATED);

        loggedIn = AuthTestSupport.platform(1L, "OP_SUPER");
        assertError(() -> interceptor.preHandle(request, new MockHttpServletResponse(), handler("undeclared")),
                CommonErrorCode.FORBIDDEN);
        assertThat(RequestContext.currentUser()).isEmpty();
        assertThat(listener.ofType(SecurityEventType.ACCESS_DENIED)).hasSize(1);
        assertThat(listener.ofType(SecurityEventType.ACCESS_DENIED).get(0).detail())
                .containsEntry("reason", "接口没有声明权限");
    }

    @Test
    void 地址的模式在api下而实际地址绕了路的_也按api下处理() throws Exception {
        loggedIn = AuthTestSupport.platform(1L, "OP_SUPER");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x/../api/biz/secret");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/biz/secret");
        assertError(() -> interceptor.preHandle(request, new MockHttpServletResponse(), handler("undeclared")),
                CommonErrorCode.FORBIDDEN);
    }

    @Test
    void api下不是控制器方法的处理器_登录了也拒绝() {
        loggedIn = AuthTestSupport.platform(1L, "OP_SUPER");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/biz/functional-route");
        assertError(() -> interceptor.preHandle(request, new MockHttpServletResponse(), new Object()),
                CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 声明了的接口登录以后放行_上下文里有人_结束时清掉() throws Exception {
        loggedIn = AuthTestSupport.downstream(7L, 300L, "DN_READONLY");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/biz/ok");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, handler("declared"))).isTrue();
        assertThat(RequestContext.requireEnterpriseId()).isEqualTo(300L);
        assertThat(request.getAttribute(AccessInterceptor.SESSION_ATTRIBUTE)).isNotNull();

        interceptor.afterCompletion(request, response, handler("declared"), null);
        assertThat(RequestContext.currentUser()).isEmpty();
        assertThat(listener.events()).isEmpty();
    }

    @Test
    void 出错后转到错误页的那一次不带登录的人() throws Exception {
        loggedIn = AuthTestSupport.downstream(7L, 300L, "DN_READONLY");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/biz/ok");
        request.setDispatcherType(DispatcherType.ERROR);
        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler("declared"))).isTrue();
        assertThat(RequestContext.currentUser()).isEmpty();
    }

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, CommonErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(code));
    }
}
