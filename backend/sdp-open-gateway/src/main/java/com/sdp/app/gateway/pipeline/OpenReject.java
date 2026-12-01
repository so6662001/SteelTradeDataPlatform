package com.sdp.app.gateway.pipeline;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;

/**
 * 网关拒绝了一次调用。带着对外的错误码和提示；内部原因（只进日志）和 Retry-After 可以没有。
 */
final class OpenReject extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient ErrorCode errorCode;
    private final transient GatewayErrorCode internal;
    private final Integer retryAfterSeconds;

    private OpenReject(ErrorCode errorCode, String message, GatewayErrorCode internal, Integer retryAfterSeconds,
            Throwable cause) {
        super(message, cause, false, false);
        this.errorCode = errorCode;
        this.internal = internal;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    static OpenReject of(ErrorCode errorCode) {
        return new OpenReject(errorCode, errorCode.message(), null, null, null);
    }

    static OpenReject of(ErrorCode errorCode, String message) {
        return new OpenReject(errorCode, message, null, null, null);
    }

    static OpenReject retryLater(ErrorCode errorCode, int retryAfterSeconds) {
        return new OpenReject(errorCode, errorCode.message(), null, retryAfterSeconds, null);
    }

    /** 网关依赖的东西不可用：对外是 5002，内部原因进日志。 */
    static OpenReject unavailable(GatewayErrorCode internal, Throwable cause) {
        return new OpenReject(CommonErrorCode.SERVICE_UNAVAILABLE, CommonErrorCode.SERVICE_UNAVAILABLE.message(),
                internal, 1, cause);
    }

    ErrorCode errorCode() {
        return errorCode;
    }

    GatewayErrorCode internal() {
        return internal;
    }

    Integer retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
