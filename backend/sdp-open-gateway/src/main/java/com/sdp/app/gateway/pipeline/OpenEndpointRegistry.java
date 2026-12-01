package com.sdp.app.gateway.pipeline;

import com.sdp.app.gateway.open.OpenApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.server.PathContainer;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.util.pattern.PathPattern;

/**
 * 所有开放接口的登记表。应用启动时从处理方法上读 {@link OpenApi}，过滤器按请求方法和路径在这里找到接口声明的检查。
 *
 * <p>启动时就检查，不合就启动失败：/openapi/ 下的处理方法必须在 /openapi/v1/ 下、写明请求方法、标了 {@link OpenApi}；
 * 别处的处理方法不许标；只有带请求体的接口（POST、PUT）才能要幂等键、数行数。
 */
public final class OpenEndpointRegistry {

    public static final String OPEN_PREFIX = "/openapi/";
    public static final String VERSION_PREFIX = "/openapi/v1";

    private final List<OpenEndpoint> endpoints;

    public OpenEndpointRegistry(Map<RequestMappingInfo, HandlerMethod> handlerMethods) {
        List<OpenEndpoint> found = new ArrayList<>();
        handlerMethods.forEach((info, handler) -> {
            OpenApi declared = handler.getMethodAnnotation(OpenApi.class);
            Set<PathPattern> patterns = info.getPathPatternsCondition() == null ? Set.of()
                    : info.getPathPatternsCondition().getPatterns();
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (PathPattern pattern : patterns) {
                String path = pattern.getPatternString();
                boolean open = path.startsWith(OPEN_PREFIX) || path.equals("/openapi");
                if (!open) {
                    if (declared != null) {
                        throw new IllegalStateException(handler + " 标了 @OpenApi，但它的路径 " + path
                                + " 不在 /openapi/v1/ 下");
                    }
                    continue;
                }
                if (declared == null) {
                    throw new IllegalStateException("开放接口 " + path + "（" + handler
                            + "）没有标 @OpenApi。/openapi/ 下的处理方法都要声明网关替它做哪些检查");
                }
                if (!path.startsWith(VERSION_PREFIX + "/")) {
                    throw new IllegalStateException("开放接口的路径要在 /openapi/v1/ 下：" + path);
                }
                if (methods.isEmpty()) {
                    throw new IllegalStateException("开放接口 " + path + " 要写明请求方法");
                }
                for (RequestMethod method : methods) {
                    boolean hasBody = method == RequestMethod.POST || method == RequestMethod.PUT;
                    if (!hasBody && (declared.idempotent() || !declared.rowsField().isEmpty())) {
                        throw new IllegalStateException("开放接口 " + method + " " + path
                                + " 没有请求体，不能声明要幂等键或数行数");
                    }
                    found.add(new OpenEndpoint(method.name(), pattern,
                            method.name() + " " + path.substring(VERSION_PREFIX.length()), declared.acceptsData(),
                            declared.idempotent(), declared.rateLimited(), declared.maxBodyBytes(),
                            declared.rowsField()));
                }
            }
        });
        this.endpoints = List.copyOf(found);
    }

    /** 是不是该由网关过滤器管的路径。 */
    public static boolean isOpenPath(String path) {
        return path.startsWith(OPEN_PREFIX) || path.equals("/openapi");
    }

    public List<OpenEndpoint> endpoints() {
        return endpoints;
    }

    /** 找接口。路径对不上任何接口返回 NOT_FOUND，路径对得上但请求方法不对返回 METHOD_NOT_ALLOWED。 */
    public Match match(String method, String path) {
        PathContainer container = PathContainer.parsePath(path);
        boolean pathMatched = false;
        for (OpenEndpoint endpoint : endpoints) {
            if (endpoint.pattern().matches(container)) {
                if (endpoint.method().equals(method)) {
                    return new Match(endpoint, false);
                }
                pathMatched = true;
            }
        }
        return new Match(null, pathMatched);
    }

    /**
     * 查找的结果。
     *
     * @param endpoint         找到的接口，没找到是 null
     * @param methodNotAllowed 没找到，而且是因为请求方法不对
     */
    public record Match(OpenEndpoint endpoint, boolean methodNotAllowed) {
    }
}
