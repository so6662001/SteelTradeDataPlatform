package com.sdp.app.gateway.redis;

/**
 * 发一条 Redis 命令、拿到应答。单独抽出来是为了在不连 Redis 的测试里换成替身。
 */
public interface RedisCommands {

    /**
     * @return 应答：简单字符串和批量字符串是 String，整数是 Long，数组是 List，空是 null
     * @throws RedisClient.RedisErrorReply Redis 返回了错误应答
     * @throws GatewayStoreException       连不上、超时、通信出错
     */
    Object command(String... args);
}
