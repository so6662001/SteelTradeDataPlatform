package com.sdp.common.error;

/**
 * 各应用共用的错误码。
 *
 * <p>2002、2003、2004、4001、5001、5002 的编号、HTTP 状态和提示照原型“接口文档”页。
 * 11xx、21xx、31xx 是页面接口用的，原型没有列，编号避开了原型里开放接口已经占用的号。
 * 开放接口专用的错误码（签名、粒度冲突等）在网关模块里定义。
 */
public enum CommonErrorCode implements ErrorCode {

    SUCCESS(0, 200, "成功"),

    UNAUTHENTICATED(1101, 401, "未登录或登录已失效"),
    FORBIDDEN(1102, 403, "没有权限执行这个操作"),

    REQUIRED_FIELD_MISSING(2002, 400, "必填字段缺失"),
    INVALID_FIELD_FORMAT(2003, 400, "字段类型或格式错误"),
    MALFORMED_JSON(2004, 400, "请求体不是合法的 JSON"),
    ENDPOINT_NOT_FOUND(2101, 404, "请求的地址不存在"),
    METHOD_NOT_ALLOWED(2102, 405, "不支持这种请求方法"),
    UNSUPPORTED_MEDIA_TYPE(2103, 415, "不支持这种内容类型"),

    RESOURCE_NOT_FOUND(3101, 404, "数据不存在"),
    STATE_CONFLICT(3102, 409, "当前状态不允许这个操作"),

    TOO_MANY_REQUESTS(4001, 429, "调用过于频繁"),

    INTERNAL_ERROR(5001, 500, "平台内部错误"),
    SERVICE_UNAVAILABLE(5002, 503, "服务暂不可用");

    private final int code;
    private final int httpStatus;
    private final String message;

    CommonErrorCode(int code, int httpStatus, String message) {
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
