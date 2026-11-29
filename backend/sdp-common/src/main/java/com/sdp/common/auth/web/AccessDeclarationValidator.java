package com.sdp.common.auth.web;

import com.sdp.common.app.SdpApp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 默认拒绝的启动检查：/api/ 下的每一个页面接口都必须声明权限，地址必须在本应用的前缀之下。
 * 有一个不符合，应用就起不来；各应用的冒烟测试会因此失败，构建通不过。
 */
public class AccessDeclarationValidator implements SmartInitializingSingleton {

    private static final String API_PREFIX = "/api/";

    private final SdpApp app;
    private final ObjectProvider<RequestMappingHandlerMapping> handlerMappings;

    public AccessDeclarationValidator(SdpApp app, ObjectProvider<RequestMappingHandlerMapping> handlerMappings) {
        this.app = app;
        this.handlerMappings = handlerMappings;
    }

    @Override
    public void afterSingletonsInstantiated() {
        List<String> violations = violations();
        if (!violations.isEmpty()) {
            throw new AccessConfigurationException(
                    "应用 " + app.artifactId() + " 有 " + violations.size() + " 个页面接口不符合权限声明的规定：\n  - "
                            + String.join("\n  - ", violations),
                    "页面接口（/api/ 下的地址）必须在控制器方法或控制器类上声明权限：@RequirePermission（要某个权限点）、"
                            + "@RequireAnyPermission（几个权限点满足其一）或 @RequireLogin（只要登录）。"
                            + "地址必须以 " + app.pageApiPrefix() + " 开头。");
        }
    }

    /** 不符合规定的接口，一条一句话；都符合时为空。 */
    public List<String> violations() {
        List<String> violations = new ArrayList<>();
        handlerMappings.stream().forEach(mapping -> {
            for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mapping.getHandlerMethods().entrySet()) {
                check(entry.getKey().getPatternValues(), entry.getValue(), violations);
            }
        });
        return violations.stream().sorted().toList();
    }

    /** 这个应用里 /api/ 下的接口一共有多少个。 */
    public int pageApiCount() {
        return (int) handlerMappings.stream()
                .flatMap(mapping -> mapping.getHandlerMethods().keySet().stream())
                .filter(info -> info.getPatternValues().stream().anyMatch(pattern -> pattern.startsWith(API_PREFIX)))
                .count();
    }

    private void check(Set<String> patterns, HandlerMethod handler, List<String> violations) {
        boolean pageApi = patterns.stream().anyMatch(pattern -> pattern.startsWith(API_PREFIX));
        if (!pageApi) {
            return;
        }
        String where = handler.getBeanType().getSimpleName() + "." + handler.getMethod().getName() + " " + patterns;
        for (String pattern : patterns) {
            if (!pattern.startsWith(app.pageApiPrefix())) {
                violations.add(where + "：地址 " + pattern + " 不在本应用的前缀 " + app.pageApiPrefix() + " 之下");
            }
        }
        try {
            if (AccessDeclarations.of(handler).isEmpty()) {
                violations.add(where + "：没有声明权限");
            }
        } catch (IllegalStateException e) {
            violations.add(where + "：" + e.getMessage());
        }
    }
}
