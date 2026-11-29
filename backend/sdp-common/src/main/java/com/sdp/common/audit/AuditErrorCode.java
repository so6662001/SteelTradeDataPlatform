package com.sdp.common.audit;

import com.sdp.common.error.ErrorCode;

/**
 * 审计留痕的错误码，占用 x4xx 子段（登记在 backend/README.md 的“审计留痕”一节）。
 *
 * <p>提示会返回给调用方，不带内部细节。
 */
public enum AuditErrorCode implements ErrorCode {

    /** 动手之前的那一行审计没有写进去，所以操作没有执行。 */
    AUDIT_WRITE_FAILED(5401, 503, "操作留痕暂时不可用，操作没有执行，请稍后再试"),

    /** 查询审计写不进去，或者等着写的已经堆满，这一次查询不给结果。 */
    QUERY_AUDIT_UNAVAILABLE(5402, 503, "查询留痕暂时不可用，请稍后再试");

    private final int code;
    private final int httpStatus;
    private final String message;

    AuditErrorCode(int code, int httpStatus, String message) {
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
