package com.sdp.app.biz.session;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.LoginSessions;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前会话和显式切换身份（契约 contracts/openapi/sdp-biz-api.yaml）。
 *
 * <p>会话只用来决定页面上显示什么，不是权限的依据。两个接口都只要登录：没有任何角色的人也要能看到自己是谁。
 */
@RestController
@Tag(name = "session")
public class SessionController {

    private final LoginSessions loginSessions;
    private final UpstreamContextProvider upstreamContextProvider;

    public SessionController(LoginSessions loginSessions, UpstreamContextProvider upstreamContextProvider) {
        this.loginSessions = loginSessions;
        this.upstreamContextProvider = upstreamContextProvider;
    }

    @RequireLogin
    @GetMapping("/api/biz/session")
    @Operation(operationId = "getSession", summary = "取当前会话")
    public ApiResponse<SessionView> getSession(@Parameter(hidden = true) LoginSession session) {
        return ApiResponse.ok(view(session));
    }

    @RequireLogin
    @PostMapping("/api/biz/session/switch-portal")
    @Operation(operationId = "switchPortal", summary = "显式切换身份")
    public ApiResponse<SessionView> switchPortal(@Parameter(hidden = true) LoginSession session,
            @Valid @RequestBody SwitchPortalRequest request) {
        return ApiResponse.ok(view(loginSessions.switchPortal(session, request.portal().side())));
    }

    private SessionView view(LoginSession session) {
        LoginAccount account = session.account();
        List<String> roles = session.roles().stream().map(Role::code).toList();
        String roleName = session.roles().isEmpty() ? null
                : session.roles().stream().map(Role::displayName).distinct().collect(Collectors.joining("、"));
        UpstreamContextView upstream = session.side() == PortalSide.UPSTREAM
                ? upstreamContextProvider.resolve(account.enterpriseId()) : null;
        return new SessionView(account.userName(), account.account(), account.orgName(), account.orgShortName(),
                PortalCode.of(session.side()), account.sides().stream().map(PortalCode::of).toList(), roles,
                roleName, upstream, null);
    }
}
