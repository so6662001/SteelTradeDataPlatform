package com.sdp.common.mq;

/**
 * 消息队列收发失败：连不上、超时、主题不存在、消息服务拒收。信息里不带消息内容。
 */
public class MqException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 消息服务返回的应答码；不是消息服务拒绝（连不上、超时等）是 -1。 */
    private final int responseCode;

    public MqException(String message) {
        this(message, -1, null);
    }

    public MqException(String message, Throwable cause) {
        this(message, -1, cause);
    }

    public MqException(String message, int responseCode, Throwable cause) {
        super(message, cause);
        this.responseCode = responseCode;
    }

    public int responseCode() {
        return responseCode;
    }
}
