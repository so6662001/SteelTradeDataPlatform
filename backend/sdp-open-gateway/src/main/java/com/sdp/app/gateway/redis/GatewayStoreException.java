package com.sdp.app.gateway.redis;

/**
 * Redis 连不上、超时、返回了错误。信息里不带键和值。
 */
public class GatewayStoreException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public GatewayStoreException(String message, Throwable cause) {
        super(message, cause);
    }

    public GatewayStoreException(String message) {
        super(message);
    }
}
