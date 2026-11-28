package com.sdp.common.web;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;

/**
 * 只知道 HTTP 状态、不知道具体原因时，用哪个错误码。
 */
final class HttpStatusMapping {

    private HttpStatusMapping() {
    }

    static ErrorCode errorCodeOf(int status) {
        return switch (status) {
            case 401 -> CommonErrorCode.UNAUTHENTICATED;
            case 403 -> CommonErrorCode.FORBIDDEN;
            case 404 -> CommonErrorCode.ENDPOINT_NOT_FOUND;
            case 405 -> CommonErrorCode.METHOD_NOT_ALLOWED;
            case 406, 415 -> CommonErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case 429 -> CommonErrorCode.TOO_MANY_REQUESTS;
            case 503 -> CommonErrorCode.SERVICE_UNAVAILABLE;
            default -> status >= 400 && status < 500
                    ? CommonErrorCode.INVALID_FIELD_FORMAT
                    : CommonErrorCode.INTERNAL_ERROR;
        };
    }
}
