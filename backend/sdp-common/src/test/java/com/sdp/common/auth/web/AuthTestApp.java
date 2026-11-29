package com.sdp.common.auth.web;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.AuthTestSupport;
import com.sdp.common.auth.AuthTestSupport.InMemoryActivePortalStore;
import com.sdp.common.auth.AuthTestSupport.RecordingListener;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginAuthenticator;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.LoginSessions;
import com.sdp.common.auth.RecordingAuditLogger;
import com.sdp.common.auth.RequireAnyPermission;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只给测试用的“业务后台”：应用名是 sdp-biz-api，所以身份和权限的自动配置会生效。
 * 登录凭据用一个假的请求头 X-Test-Token 代替，令牌到账号的对应写死在这里。
 */
@SpringBootApplication
public class AuthTestApp {

    static final String TOKEN_HEADER = "X-Test-Token";

    static final Map<String, LoginAccount> ACCOUNTS = Map.ofEntries(
            Map.entry("up-admin", AuthTestSupport.upstream(11L, 100L, "UP_ADMIN")),
            Map.entry("up-readonly", AuthTestSupport.upstream(12L, 100L, "UP_READONLY")),
            Map.entry("up-admin-other", AuthTestSupport.upstream(13L, 200L, "UP_ADMIN")),
            Map.entry("dn-admin", AuthTestSupport.downstream(21L, 300L, "DN_ADMIN")),
            Map.entry("dn-norole", AuthTestSupport.downstream(22L, 300L)),
            Map.entry("dual", AuthTestSupport.dual(31L, 400L, Set.of("UP_ADMIN"), Set.of("DN_ADMIN"))),
            Map.entry("op-operator", AuthTestSupport.platform(41L, "OP_OPERATOR")),
            Map.entry("op-auditor", AuthTestSupport.platform(42L, "OP_AUDITOR")),
            Map.entry("op-super", AuthTestSupport.platform(43L, "OP_SUPER")),
            Map.entry("op-conflict", AuthTestSupport.platform(44L, "OP_OPERATOR", "OP_AUDITOR")),
            Map.entry("nobody", AuthTestSupport.enterprise(51L, 500L, Map.of())));

    @Bean
    LoginAuthenticator testLoginAuthenticator() {
        return request -> Optional.ofNullable(request.getHeader(TOKEN_HEADER)).map(ACCOUNTS::get);
    }

    @Bean
    RecordingAuditLogger testAuditLogger() {
        return new RecordingAuditLogger();
    }

    @Bean
    InMemoryActivePortalStore testActivePortalStore() {
        return new InMemoryActivePortalStore();
    }

    @Bean
    RecordingListener testSecurityEventListener() {
        return new RecordingListener();
    }

    static Map<String, Object> describe(CurrentUser user) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("userId", user.userId());
        view.put("enterpriseId", user.enterpriseId());
        view.put("side", user.side().name());
        view.put("roles", new TreeSet<>(user.roles()));
        return view;
    }

    /** 请求体里带着企业、用户、角色的请求：这些字段不应该起任何作用。 */
    public record Tampered(Long enterpriseId, Long userId, String side, Set<String> roles, String note) {
    }

    @RestController
    static class PageApiController {

        private final LoginSessions loginSessions;

        PageApiController(LoginSessions loginSessions) {
            this.loginSessions = loginSessions;
        }

        @RequireLogin
        @GetMapping("/api/biz/t/whoami")
        ApiResponse<Map<String, Object>> whoami() {
            return ApiResponse.ok(describe(RequestContext.requireUser()));
        }

        @RequireLogin
        @GetMapping("/api/biz/t/session")
        ApiResponse<Map<String, Object>> session(LoginSession session) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("orgName", session.account().orgName());
            view.put("side", session.side().name());
            view.put("roles", session.roles().stream().map(Role::code).sorted().toList());
            return ApiResponse.ok(view);
        }

        @RequirePermission(feature = Feature.UP_DASHBOARD, level = AccessLevel.READ)
        @GetMapping("/api/biz/t/up-dashboard")
        ApiResponse<Map<String, Object>> upDashboard() {
            return ApiResponse.ok(describe(RequestContext.requireSide(PortalSide.UPSTREAM)));
        }

        @RequirePermission(feature = Feature.UP_POOL_ADJUST, level = AccessLevel.OPERATE)
        @PostMapping("/api/biz/t/up-pool-adjust")
        ApiResponse<Map<String, Object>> upPoolAdjust(@RequestBody Tampered body) {
            Map<String, Object> view = describe(RequestContext.requireUser());
            view.put("actingEnterpriseId", RequestContext.requireEnterpriseId());
            view.put("note", body.note());
            return ApiResponse.ok(view);
        }

        /** 地址里带着企业标识的接口：只能看自己企业的，换成别的企业的标识按没有权限处理。 */
        @RequirePermission(feature = Feature.UP_POOL_MEMBERS, level = AccessLevel.READ)
        @GetMapping("/api/biz/t/enterprises/{enterpriseId}/pool")
        ApiResponse<String> poolOf(@PathVariable("enterpriseId") long enterpriseId) {
            if (enterpriseId != RequestContext.requireEnterpriseId()) {
                throw new BizException(CommonErrorCode.FORBIDDEN);
            }
            return ApiResponse.ok("pool-of-" + enterpriseId);
        }

        @RequirePermission(feature = Feature.DN_WORKBENCH, level = AccessLevel.READ)
        @GetMapping("/api/biz/t/dn-workbench")
        ApiResponse<Map<String, Object>> dnWorkbench() {
            return ApiResponse.ok(describe(RequestContext.requireSide(PortalSide.DOWNSTREAM)));
        }

        @RequirePermission(feature = Feature.OP_PRICE_CONTROL, level = AccessLevel.OPERATE,
                action = FeatureAction.REVIEW)
        @PostMapping("/api/biz/t/price-review")
        ApiResponse<String> priceReview() {
            return ApiResponse.ok("reviewed");
        }

        @RequirePermission(feature = Feature.OP_PRICE_CONTROL, level = AccessLevel.OPERATE)
        @PostMapping("/api/biz/t/price-any")
        ApiResponse<String> priceAny() {
            return ApiResponse.ok("done");
        }

        @RequireAnyPermission({
                @RequirePermission(feature = Feature.UP_DASHBOARD, level = AccessLevel.READ),
                @RequirePermission(feature = Feature.OP_AUDIT_LOG, level = AccessLevel.OPERATE)})
        @GetMapping("/api/biz/t/any-of")
        ApiResponse<String> anyOf() {
            return ApiResponse.ok("ok");
        }

        /** 显式切换身份，和业务后台的切换接口是同一个调用。 */
        @RequireLogin
        @PostMapping("/api/biz/t/switch/{side}")
        ApiResponse<String> switchPortal(@PathVariable("side") PortalSide side, LoginSession session) {
            return ApiResponse.ok(loginSessions.switchPortal(session, side).side().name());
        }

        /** 入口只要登录，业务代码里再要求在上游厂家端。 */
        @RequireLogin
        @GetMapping("/api/biz/t/side-in-service")
        ApiResponse<Long> sideInService() {
            return ApiResponse.ok(RequestContext.requireSide(PortalSide.UPSTREAM).userId());
        }
    }

    /** 权限声明写在类上，对类里没有单独声明的方法生效；方法上有声明的以方法为准。 */
    @RestController
    @RequestMapping("/api/biz/t/members")
    @RequirePermission(feature = Feature.DN_MEMBERS, level = AccessLevel.OPERATE)
    static class ClassLevelController {

        @GetMapping
        ApiResponse<String> list() {
            return ApiResponse.ok("members");
        }

        @RequireLogin
        @GetMapping("/me")
        ApiResponse<String> me() {
            return ApiResponse.ok("me");
        }
    }

    /** 不在 /api/ 下的地址。 */
    @RestController
    static class OutsideApiController {

        @GetMapping("/open/ping")
        ApiResponse<Map<String, Object>> ping() {
            return ApiResponse.ok(Map.of("loggedIn", RequestContext.currentUser().isPresent()));
        }

        @PostMapping("/open/echo")
        ApiResponse<String> echo() {
            return ApiResponse.ok("echo");
        }

        @RequireLogin
        @GetMapping("/internal/declared")
        ApiResponse<Long> declared() {
            return ApiResponse.ok(RequestContext.requireUser().userId());
        }

        @PostMapping("/stub/t/form")
        ApiResponse<String> stubForm() {
            return ApiResponse.ok("stub");
        }
    }
}
