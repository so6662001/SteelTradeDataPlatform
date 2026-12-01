package com.sdp.app.gateway.pipeline;

import com.sdp.app.gateway.open.OpenCall;
import com.sdp.app.gateway.open.OpenCaller;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 让开放接口的处理方法直接把 {@link OpenCaller}、{@link OpenCall} 写成参数。
 */
final class OpenCallArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        Class<?> type = parameter.getParameterType();
        return type == OpenCaller.class || type == OpenCall.class;
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        OpenCall call = OpenCall.of(webRequest.getNativeRequest(HttpServletRequest.class));
        return parameter.getParameterType() == OpenCaller.class ? call.caller() : call;
    }
}
