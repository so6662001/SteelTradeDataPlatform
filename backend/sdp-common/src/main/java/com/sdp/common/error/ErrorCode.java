package com.sdp.common.error;

/**
 * 一个错误码：编号、对应的 HTTP 状态、对外的提示。
 *
 * <p>各模块自己的错误码用枚举实现这个接口。编号要落在 {@link ErrorCategory} 的分段里，
 * 开放接口的编号须与原型“接口文档”页一致。对外的提示不带内部细节。
 */
public interface ErrorCode {

    int code();

    int httpStatus();

    String message();

    default ErrorCategory category() {
        return ErrorCategory.of(code());
    }
}
