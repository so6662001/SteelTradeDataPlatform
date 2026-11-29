package com.sdp.ports.identity.stub;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.LoginSessions;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.auth.event.SecurityEventPublisher;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.ports.identity.AuthenticationResult;
import com.sdp.ports.identity.IdentityLoginAuthenticator;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedAccount;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriUtils;

/**
 * 本地替身的登录入口，只在身份端口配置成 stub 时存在。不进接口契约，不进接口文档。
 *
 * <ul>
 *   <li>GET /stub/identity/login?redirect=站内地址：列出种子账号的页面，点一个就登录。</li>
 *   <li>POST /stub/identity/login（表单：account、redirect）：登录，然后跳回 redirect。</li>
 *   <li>POST /stub/identity/logout：退出，回到登录页。</li>
 *   <li>GET /stub/identity/whoami：服务端从登录态里看到的是谁（用户、企业、当前所在的端、生效的角色）。</li>
 *   <li>GET /stub/identity/probe/upstream、/downstream、/admin：只有当前在这一端的人能访问，
 *       用来确认切换身份以后旧的一端被拒绝。业务接口做出来之前，手工验证靠它。</li>
 * </ul>
 *
 * <p>redirect 只接受站内地址（以一个 / 开头），别的一律当作 /，免得登录页被用来把人带到别的网站。
 *
 * <p>登录、退出都要留痕（写进审计库）。留痕写不进去时：
 * <ul>
 *   <li>登录：不发登录凭据，返回 5401。没有留痕的登录等于没有登录。</li>
 *   <li>退出：登录凭据照样清掉，但是返回 503 并说明这次退出没有留痕。退出只会让权限变少，
 *       不能因为留痕失败就不让人退出；也不能装作一切正常。</li>
 * </ul>
 */
@RestController
public class StubLoginController {

    static final String LOGIN_PATH = "/stub/identity/login";

    private static final MediaType HTML = new MediaType("text", "html", StandardCharsets.UTF_8);
    private static final Logger log = LoggerFactory.getLogger(StubLoginController.class);
    private static final Map<String, String> VIA_STUB = Map.of("via", "stub");

    private final StubIdentityPort identityPort;
    private final boolean cookieSecure;
    private final Optional<SecurityEventPublisher> events;
    private final Optional<LoginSessions> loginSessions;

    public StubLoginController(StubIdentityPort identityPort, boolean cookieSecure, SecurityEventPublisher events,
            LoginSessions loginSessions) {
        this.identityPort = identityPort;
        this.cookieSecure = cookieSecure;
        this.events = Optional.ofNullable(events);
        this.loginSessions = Optional.ofNullable(loginSessions);
    }

    @GetMapping(LOGIN_PATH)
    public ResponseEntity<String> loginPage(@RequestParam(name = "redirect", required = false) String redirect,
            HttpServletRequest request) {
        AuthenticationResult current = identityPort.authenticate(IdentityLoginAuthenticator.credentialsOf(request));
        return html(HttpStatus.OK, page(safeRedirect(redirect), current.authenticated() ? current.account() : null,
                null));
    }

    @PostMapping(path = LOGIN_PATH, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<String> login(@RequestParam(name = "account", required = false) String account,
            @RequestParam(name = "redirect", required = false) String redirect) {
        String target = safeRedirect(redirect);
        Optional<SeedAccount> seed = StubSeedAccounts.find(account);
        if (seed.isEmpty()) {
            events.ifPresent(publisher -> publisher.publish(SecurityEventType.LOGIN_REJECTED, (String) null,
                    Map.of("reason", "替身里没有这个种子账号")));
            return html(HttpStatus.BAD_REQUEST, page(target, null, "没有这个种子账号"));
        }
        // 先留痕，再发登录凭据：留痕失败会抛出来，下面的 Cookie 就不发了
        publish(SecurityEventType.LOGIN_SUCCEEDED, seed.get().toLoginAccount());
        ResponseCookie cookie = cookie(identityPort.issueCookieValue(seed.get().account()),
                Duration.ofSeconds(identityPort.cookieTtlSeconds()));
        return redirect(target, cookie);
    }

    @PostMapping(path = "/stub/identity/logout")
    public ResponseEntity<String> logout(@RequestParam(name = "redirect", required = false) String redirect,
            HttpServletRequest request) {
        AuthenticationResult current = identityPort.authenticate(IdentityLoginAuthenticator.credentialsOf(request));
        String target = safeRedirect(redirect);
        ResponseCookie cleared = cookie("", Duration.ZERO);
        if (current.authenticated()) {
            try {
                publish(SecurityEventType.LOGOUT, current.account());
            } catch (RuntimeException e) {
                log.error("退出登录没有留痕，登录凭据照样清掉：{}", e.getClass().getSimpleName());
                return htmlResponse(HttpStatus.SERVICE_UNAVAILABLE)
                        .header(HttpHeaders.SET_COOKIE, cleared.toString())
                        .body(page(target, null, "已经退出登录，但是这次退出没有留痕（操作留痕暂时不可用）"));
            }
        }
        String back = "/".equals(target) ? LOGIN_PATH
                : LOGIN_PATH + "?redirect=" + UriUtils.encodeQueryParam(target, StandardCharsets.UTF_8);
        return redirect(back, cleared);
    }

    /** 账号在本板块有身份的，事件里带上它现在在哪一端、哪些角色生效；没有任何身份的只带账号。 */
    private void publish(SecurityEventType type, LoginAccount account) {
        if (events.isEmpty()) {
            return;
        }
        Optional<LoginSession> session = loginSessions.flatMap(sessions -> sessions.resolve(account));
        if (session.isPresent()) {
            events.get().publish(type, session.get(), VIA_STUB);
        } else {
            events.get().publish(type, account, VIA_STUB);
        }
    }

    @RequireLogin
    @GetMapping("/stub/identity/whoami")
    public ApiResponse<Map<String, Object>> whoami() {
        return ApiResponse.ok(describe(RequestContext.requireUser()));
    }

    @RequirePermission(feature = Feature.UP_DEMO_DASHBOARD, level = AccessLevel.READ)
    @GetMapping("/stub/identity/probe/upstream")
    public ApiResponse<Map<String, Object>> probeUpstream() {
        return ApiResponse.ok(describe(RequestContext.requireSide(PortalSide.UPSTREAM)));
    }

    @RequirePermission(feature = Feature.DN_API_DOCS, level = AccessLevel.READ)
    @GetMapping("/stub/identity/probe/downstream")
    public ApiResponse<Map<String, Object>> probeDownstream() {
        return ApiResponse.ok(describe(RequestContext.requireSide(PortalSide.DOWNSTREAM)));
    }

    @RequirePermission(feature = Feature.OP_WORKBENCH, level = AccessLevel.READ)
    @GetMapping("/stub/identity/probe/admin")
    public ApiResponse<Map<String, Object>> probeAdmin() {
        return ApiResponse.ok(describe(RequestContext.requireSide(PortalSide.PLATFORM)));
    }

    /** 只接受站内地址：以一个 / 开头，不含反斜杠和控制字符，解析出来没有协议和主机。 */
    static String safeRedirect(String redirect) {
        if (redirect == null || redirect.isEmpty() || redirect.length() > 2000) {
            return "/";
        }
        if (redirect.charAt(0) != '/' || redirect.startsWith("//") || redirect.indexOf('\\') >= 0) {
            return "/";
        }
        for (int i = 0; i < redirect.length(); i++) {
            char c = redirect.charAt(i);
            if (c <= 0x20 || c == 0x7f) {
                return "/";
            }
        }
        try {
            URI uri = new URI(redirect);
            if (uri.isAbsolute() || uri.getRawAuthority() != null) {
                return "/";
            }
        } catch (java.net.URISyntaxException e) {
            return "/";
        }
        return redirect;
    }

    private static Map<String, Object> describe(CurrentUser user) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("userId", String.valueOf(user.userId()));
        view.put("account", user.account());
        view.put("enterpriseId", user.enterpriseId() == null ? null : String.valueOf(user.enterpriseId()));
        view.put("side", user.side().name());
        view.put("roles", new TreeSet<>(user.roles()));
        return view;
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        // SameSite=Lax：别的站点发起的 POST 不带这个 Cookie；从外面的链接点进来（GET）仍然带，不至于看起来像没登录
        return ResponseCookie.from(StubLoginCookie.NAME, value)
                .httpOnly(true).secure(cookieSecure).sameSite("Lax").path("/").maxAge(maxAge).build();
    }

    private static ResponseEntity<String> redirect(String location, ResponseCookie cookie) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER)
                .header(HttpHeaders.LOCATION, location)
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .cacheControl(CacheControl.noStore())
                .build();
    }

    private static ResponseEntity<String> html(HttpStatus status, String body) {
        return htmlResponse(status).body(body);
    }

    private static ResponseEntity.BodyBuilder htmlResponse(HttpStatus status) {
        return ResponseEntity.status(status)
                .contentType(HTML)
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .header("X-Frame-Options", "DENY")
                .header("Content-Security-Policy",
                        "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'");
    }

    private static String page(String redirect, LoginAccount current, String error) {
        StringBuilder html = new StringBuilder(8192);
        html.append("<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
                .append("<title>本地替身登录</title><style>")
                .append("body{font-family:sans-serif;margin:24px;color:#222}table{border-collapse:collapse}")
                .append("td,th{border:1px solid #ccc;padding:6px 10px;text-align:left;font-size:14px}")
                .append(".warn{background:#fff3cd;border:1px solid #e0c060;padding:8px 12px;margin-bottom:16px}")
                .append(".err{color:#b00020}button{cursor:pointer}form{margin:0}")
                .append("</style></head><body>")
                .append("<h1>本地替身登录</h1>")
                .append("<div class=\"warn\">这是开发和测试用的替身，不是真的货袋子登录：没有密码，点一个种子账号就以它的身份登录。")
                .append("企业和人都是虚构的。</div>");
        if (error != null) {
            html.append("<p class=\"err\">").append(escape(error)).append("</p>");
        }
        if (current != null) {
            html.append("<p>现在登录的是：").append(escape(current.account())).append("（")
                    .append(escape(current.userName())).append("，").append(escape(current.orgName())).append("）</p>")
                    .append("<form method=\"post\" action=\"/stub/identity/logout\">")
                    .append("<input type=\"hidden\" name=\"redirect\" value=\"").append(escape(redirect)).append("\">")
                    .append("<button type=\"submit\">退出登录</button></form>");
        } else {
            html.append("<p>现在没有登录。</p>");
        }
        html.append("<p>登录后回到：").append(escape(redirect)).append("</p><table><tr>");
        for (String header : StubSeedAccounts.TABLE_HEADER) {
            html.append("<th>").append(escape(header)).append("</th>");
        }
        html.append("<th></th></tr>");
        for (SeedAccount seed : StubSeedAccounts.all()) {
            html.append("<tr><td>").append(escape(seed.account())).append("</td><td>")
                    .append(escape(seed.userName())).append("</td><td>")
                    .append(escape(seed.enterprise() == null ? StubSeedAccounts.PLATFORM_DEPARTMENT
                            : seed.enterprise().name())).append("</td><td>")
                    .append(escape(StubSeedAccounts.describeSides(seed))).append("</td><td>")
                    .append(escape(StubSeedAccounts.describeRoles(seed))).append("</td><td>")
                    .append(escape(seed.note())).append("</td><td>")
                    .append("<form method=\"post\" action=\"").append(LOGIN_PATH).append("\">")
                    .append("<input type=\"hidden\" name=\"account\" value=\"").append(escape(seed.account()))
                    .append("\"><input type=\"hidden\" name=\"redirect\" value=\"").append(escape(redirect))
                    .append("\"><button type=\"submit\">以它登录</button></form></td></tr>");
        }
        html.append("</table></body></html>");
        return html.toString();
    }

    private static String escape(String text) {
        return HtmlUtils.htmlEscape(text == null ? "" : text, "UTF-8");
    }
}
