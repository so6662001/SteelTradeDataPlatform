package com.sdp.app.gateway.pipeline;

import com.sdp.common.error.ErrorCode;

/**
 * 网关内部用的错误码（x9xx 子段的 30 至 39）：只进日志和计数，说明“服务暂不可用”具体是哪一处不可用。
 * 对外一律换成原型定的 5002（HTTP 503），这些编号不出现在任何响应里。
 */
public enum GatewayErrorCode implements ErrorCode {

    STORE_UNAVAILABLE(5930, "防重放、幂等、限流用的 Redis 不可用"),
    QUEUE_UNAVAILABLE(5931, "消息队列不可用或拒收"),
    DATABASE_UNAVAILABLE(5932, "读应用、企业状态、限流配额时业务库不可用"),
    IDEMPOTENT_IN_FLIGHT(5933, "同一个幂等键的上一次请求还在处理"),
    MASTER_KEY_MISSING(5934, "没有主密钥来源，解不开应用密钥，验不了签");

    private static final int HTTP_STATUS = 503;

    private final int code;
    private final String message;

    GatewayErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    @Override
    public int code() {
        return code;
    }

    @Override
    public int httpStatus() {
        return HTTP_STATUS;
    }

    @Override
    public String message() {
        return message;
    }
}
