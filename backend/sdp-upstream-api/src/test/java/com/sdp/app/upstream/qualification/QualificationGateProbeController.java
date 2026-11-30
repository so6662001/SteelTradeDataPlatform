package com.sdp.app.upstream.qualification;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.context.RequestContext;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import java.util.List;
import java.util.Map;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只给测试用：像真的业务接口那样写的上游接口（在应用的包里、没有标不受资格限制），用来看资格前置生效没有、
 * 可见范围在这个应用里是怎么算的。
 * 标了 {@link TestComponent}，应用启动时扫描不到，只有测试显式引入才有。
 */
@TestComponent
@RestController
public class QualificationGateProbeController {

    private final QualificationScopeQueries scope;

    public QualificationGateProbeController(QualificationScopeQueries scope) {
        this.scope = scope;
    }

    @RequirePermission(feature = Feature.UP_DASHBOARD, level = AccessLevel.READ)
    @GetMapping("/api/upstream/it-qualification-gate/data")
    public ApiResponse<Map<String, Object>> data() {
        return ApiResponse.ok(Map.of("dataOfEnterprise", String.valueOf(RequestContext.requireEnterpriseId())));
    }

    /** 当成一个按可见范围取数的接口：返回登录企业现在的可见大类。企业标识只取登录态。 */
    @RequirePermission(feature = Feature.UP_DASHBOARD, level = AccessLevel.READ)
    @GetMapping("/api/upstream/it-qualification-gate/scope")
    public ApiResponse<Map<String, Object>> scope() {
        return ApiResponse.ok(Map.of("categoryCodes",
                List.copyOf(scope.categoryCodesOfEnterprise(RequestContext.requireEnterpriseId()))));
    }
}
