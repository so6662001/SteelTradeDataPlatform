package com.sdp.ports.identity;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginAuthenticator;
import com.sdp.common.auth.event.SecurityEventPublisher;
import com.sdp.common.auth.event.SecurityEventType;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 把身份端口接到页面接口的登录检查上：从请求里取出 Cookie 和请求头交给端口，只有验证通过才算登录。
 *
 * <p>sdp-common 的登录检查只认 {@link LoginAuthenticator}，不认识端口；这个类是两者之间的那一小段。
 */
public class IdentityLoginAuthenticator implements LoginAuthenticator {

    private static final Logger log = LoggerFactory.getLogger(IdentityLoginAuthenticator.class);

    private final ObjectProvider<IdentityPort> identityPort;
    private final ObjectProvider<SecurityEventPublisher> events;

    public IdentityLoginAuthenticator(ObjectProvider<IdentityPort> identityPort,
            ObjectProvider<SecurityEventPublisher> events) {
        this.identityPort = identityPort;
        this.events = events;
    }

    @Override
    public Optional<LoginAccount> authenticate(HttpServletRequest request) {
        AuthenticationResult result = identityPort.getObject().authenticate(credentialsOf(request));
        if (result.authenticated()) {
            return Optional.of(result.account());
        }
        if (result.status() == AuthenticationResult.Status.REJECTED) {
            log.warn("登录凭据验证不过：{}", result.rejectReason());
            SecurityEventPublisher publisher = events.getIfAvailable();
            if (publisher != null) {
                publisher.publish(SecurityEventType.CREDENTIAL_REJECTED, (String) null,
                        Map.of("reason", result.rejectReason().name()));
            }
        }
        return Optional.empty();
    }

    /** 从请求里取出可能含有登录凭据的 Cookie 和请求头。 */
    public static LoginCredentials credentialsOf(HttpServletRequest request) {
        Map<String, String> cookies = new LinkedHashMap<>();
        Cookie[] requestCookies = request.getCookies();
        if (requestCookies != null) {
            for (Cookie cookie : requestCookies) {
                cookies.putIfAbsent(cookie.getName(), cookie.getValue());
            }
        }
        Map<String, String> headers = new LinkedHashMap<>();
        Enumeration<String> names = request.getHeaderNames();
        while (names != null && names.hasMoreElements()) {
            String name = names.nextElement();
            headers.putIfAbsent(name, request.getHeader(name));
        }
        return new LoginCredentials(cookies, headers);
    }
}
