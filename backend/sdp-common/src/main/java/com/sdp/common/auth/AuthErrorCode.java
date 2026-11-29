package com.sdp.common.auth;

import com.sdp.common.error.ErrorCode;

/**
 * 身份、角色与数据范围的错误码，放在各分段的 x3xx 子段。
 *
 * <p>没有登录用公共的 1101，不是这一端、没有权限点、切换到自己没有的身份用公共的 1102，这里不重复定义。
 */
public enum AuthErrorCode implements ErrorCode {

    /** 改数据的请求是从别的站点发起的（跨站请求伪造的防护）。 */
    CROSS_SITE_REQUEST(1301, 403, "请求来源不是本站，已拒绝");

    private final int code;
    private final int httpStatus;
    private final String message;

    AuthErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    @Override
    public int code() {
        return code;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }

    @Override
    public String message() {
        return message;
    }
}
