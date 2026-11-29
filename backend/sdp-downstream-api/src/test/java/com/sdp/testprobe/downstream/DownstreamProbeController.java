package com.sdp.testprobe.downstream;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只给测试用的下游页面接口，业务接口做出来之前用它确认登录、权限、数据范围在下游业务服务里是生效的。
 * 放在应用的包之外，应用自己启动时扫描不到，只有测试显式引入才有。
 *
 * <p>每个方法都像真的业务接口那样写：企业只从 {@link RequestContext} 取；参数里就算有企业标识也不看。
 */
@RestController
public class DownstreamProbeController {

    @RequireLogin
    @GetMapping("/api/downstream/it-probe/whoami")
    public ApiResponse<Map<String, Object>> whoami() {
        return ApiResponse.ok(describe(RequestContext.requireUser()));
    }

    @RequirePermission(feature = Feature.DN_DAILY_SUMMARY, level = AccessLevel.READ)
    @GetMapping("/api/downstream/it-probe/summary")
    public ApiResponse<Map<String, Object>> summary(
            @RequestParam(name = "enterpriseId", required = false) String ignoredEnterpriseId) {
        RequestContext.requireSide(PortalSide.DOWNSTREAM);
        return ApiResponse.ok(Map.of("dataOfEnterprise", String.valueOf(RequestContext.requireEnterpriseId())));
    }

    @RequirePermission(feature = Feature.DN_MEMBERS, level = AccessLevel.OPERATE)
    @PostMapping("/api/downstream/it-probe/members")
    public ApiResponse<Map<String, Object>> changeMembers(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(Map.of("changedInEnterprise", String.valueOf(RequestContext.requireEnterpriseId())));
    }

    private static Map<String, Object> describe(CurrentUser user) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("userId", String.valueOf(user.userId()));
        view.put("enterpriseId", user.enterpriseId() == null ? null : String.valueOf(user.enterpriseId()));
        view.put("side", user.side().name());
        view.put("roles", new TreeSet<>(user.roles()));
        return view;
    }
}
