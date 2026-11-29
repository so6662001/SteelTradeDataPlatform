package com.sdp.common.auth.web;

import com.sdp.common.auth.LoginSession;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 让控制器方法可以直接写一个 {@link LoginSession} 参数，拿到这个请求的登录会话（账号、企业名称、当前所在的端、生效的角色）。
 * 只要企业标识、用户标识的用 {@code RequestContext} 就够了。
 */
public class LoginSessionArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return LoginSession.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Object session = webRequest.getAttribute(AccessInterceptor.SESSION_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (session == null) {
            throw new BizException(CommonErrorCode.UNAUTHENTICATED);
        }
        return session;
    }
}
