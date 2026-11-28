package com.sdp.common.api;

import com.sdp.common.context.RequestContext;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;

/**
 * 统一的响应结构：code、message、requestId、data（PRD 08 第 10.3 节）。
 *
 * @param code      0 表示成功，其余见错误码
 * @param message   提示
 * @param requestId 请求追踪号，反馈问题时带上它
 * @param data      业务数据，失败时为 null
 */
public record ApiResponse<T>(int code, String message, String requestId, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(CommonErrorCode.SUCCESS.code(), CommonErrorCode.SUCCESS.message(),
                RequestContext.requestId(), data);
    }

    public static ApiResponse<Void> ok() {
        return ok(null);
    }

    public static <T> ApiResponse<T> ok(T data, String message) {
        return new ApiResponse<>(CommonErrorCode.SUCCESS.code(), message, RequestContext.requestId(), data);
    }

    public static ApiResponse<Void> error(ErrorCode errorCode) {
        return error(errorCode, errorCode.message());
    }

    public static ApiResponse<Void> error(ErrorCode errorCode, String message) {
        return new ApiResponse<>(errorCode.code(), message, RequestContext.requestId(), null);
    }
}
