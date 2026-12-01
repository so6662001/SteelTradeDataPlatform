package com.sdp.masterdata.dict.redis;

/**
 * Redis 对一条命令回了错误，例如密码不对、内存满了不让写。提示是 Redis 给的原文，不带我们发过去的内容。
 */
public class RedisReplyException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RedisReplyException(String message) {
        super(message);
    }
}
