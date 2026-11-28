package com.sdp.common.error;

/**
 * 业务异常。统一异常处理把它转成对应错误码的响应。
 *
 * <p>message 会原样返回给调用方，不要放内部细节；上游接口的提示里不要带企业名称和数量。
 * 需要留给排查用的信息放 cause，或者单独打日志。
 */
public class BizException extends RuntimeException {

    private final transient ErrorCode errorCode;

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.message(), null);
    }

    public BizException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public BizException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
