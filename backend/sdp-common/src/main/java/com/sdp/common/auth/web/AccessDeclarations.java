package com.sdp.common.auth.web;

import com.sdp.common.auth.RequireAnyPermission;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.auth.RequirePermission;
import java.lang.reflect.AnnotatedElement;
import java.util.List;
import java.util.Optional;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;

/**
 * 读接口上的访问声明。方法上有声明就用方法上的，没有再看控制器类上的。
 */
final class AccessDeclarations {

    private AccessDeclarations() {
    }

    /**
     * @return 这个接口声明的访问要求；什么都没有声明时为空
     * @throws IllegalStateException 同一个位置写了不止一种声明，或者“满足其一”的声明里一个权限点都没有
     */
    static Optional<AccessRequirement> of(HandlerMethod handler) {
        Optional<AccessRequirement> onMethod = read(handler.getMethod());
        if (onMethod.isPresent()) {
            return onMethod;
        }
        return read(handler.getBeanType());
    }

    private static Optional<AccessRequirement> read(AnnotatedElement element) {
        RequirePermission one = AnnotatedElementUtils.findMergedAnnotation(element, RequirePermission.class);
        RequireAnyPermission any = AnnotatedElementUtils.findMergedAnnotation(element, RequireAnyPermission.class);
        RequireLogin login = AnnotatedElementUtils.findMergedAnnotation(element, RequireLogin.class);
        int declared = (one != null ? 1 : 0) + (any != null ? 1 : 0) + (login != null ? 1 : 0);
        if (declared == 0) {
            return Optional.empty();
        }
        if (declared > 1) {
            throw new IllegalStateException("@RequirePermission、@RequireAnyPermission、@RequireLogin 只能写一种");
        }
        if (one != null) {
            return Optional.of(new AccessRequirement(List.of(one)));
        }
        if (any != null) {
            if (any.value().length == 0) {
                throw new IllegalStateException("@RequireAnyPermission 里至少要有一个权限点");
            }
            return Optional.of(new AccessRequirement(List.of(any.value())));
        }
        return Optional.of(AccessRequirement.ofLogin());
    }
}
