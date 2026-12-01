package com.sdp.app.gateway.redis;

import com.sdp.app.gateway.redis.RedisClient.RedisErrorReply;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * {@link GatewayStore} 在 Redis 上的实现。
 */
public final class RedisGatewayStore implements GatewayStore {

    /**
     * 令牌桶。KEYS[1] 是桶；ARGV 依次是每分钟补几个、最多攒几个、过期毫秒数。
     * 桶里记两个数：剩多少（可以是小数）、上次算到什么时候（Redis 的时钟，毫秒）。返回 {取到没有, 没取到要等几毫秒}。
     */
    static final String TOKEN_BUCKET = """
            local rate = tonumber(ARGV[1])
            local capacity = tonumber(ARGV[2])
            local time = redis.call('TIME')
            local now = time[1] * 1000 + math.floor(time[2] / 1000)
            local state = redis.call('HMGET', KEYS[1], 't', 'at')
            local tokens = tonumber(state[1])
            local at = tonumber(state[2])
            if tokens == nil or at == nil then
              tokens = capacity
              at = now
            end
            local elapsed = math.max(0, now - at)
            tokens = math.min(capacity, tokens + elapsed * rate / 60000)
            local allowed = 0
            local wait = 0
            if tokens >= 1 then
              tokens = tokens - 1
              allowed = 1
            else
              wait = math.ceil((1 - tokens) * 60000 / rate)
            end
            redis.call('HSET', KEYS[1], 't', tostring(tokens), 'at', tostring(now))
            redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[3]))
            return {allowed, wait}
            """;

    private static final String TOKEN_BUCKET_SHA = sha1(TOKEN_BUCKET);
    private static final long MIN_BUCKET_TTL_MILLIS = 2000;

    private final RedisCommands redis;

    public RedisGatewayStore(RedisCommands redis) {
        this.redis = redis;
    }

    /**
     * 连接中途断开重试时，第一次可能其实已经写进去了，重试会看到“已经有了”。这里宁可误报重复也不放过重复：
     * 随机串误报一次，对方换一个随机串重发就行；反过来放过一次重放就是漏洞。
     */
    @Override
    public boolean putIfAbsent(String key, String value, Duration ttl) {
        return "OK".equals(run("SET", key, value, "NX", "PX", String.valueOf(ttl.toMillis())));
    }

    @Override
    public void put(String key, String value, Duration ttl) {
        run("SET", key, value, "PX", String.valueOf(ttl.toMillis()));
    }

    @Override
    public Optional<String> get(String key) {
        return Optional.ofNullable((String) run("GET", key));
    }

    @Override
    public void delete(String key) {
        run("DEL", key);
    }

    @Override
    public RateDecision takeToken(String key, int ratePerMinute, int capacity) {
        if (ratePerMinute < 1 || capacity < 1) {
            throw new IllegalArgumentException("限流的速度和容量至少是 1");
        }
        long ttl = Math.max(MIN_BUCKET_TTL_MILLIS, capacity * 60_000L / ratePerMinute + 1000);
        String[] tail = {"1", key, String.valueOf(ratePerMinute), String.valueOf(capacity), String.valueOf(ttl)};
        Object reply;
        try {
            reply = redis.command(concat("EVALSHA", TOKEN_BUCKET_SHA, tail));
        } catch (RedisErrorReply e) {
            if (e.getMessage() == null || !e.getMessage().startsWith("NOSCRIPT")) {
                throw new GatewayStoreException("Redis 执行限流脚本出错");
            }
            // Redis 重启过，脚本缓存没了：带着脚本再来一次
            reply = run(concat("EVAL", TOKEN_BUCKET, tail));
        }
        List<?> result = (List<?>) reply;
        return new RateDecision(((Long) result.get(0)) == 1L, (Long) result.get(1));
    }

    private Object run(String... args) {
        try {
            return redis.command(args);
        } catch (RedisErrorReply e) {
            throw new GatewayStoreException("Redis 执行 " + args[0] + " 出错");
        }
    }

    private static String[] concat(String first, String second, String[] tail) {
        String[] all = new String[tail.length + 2];
        all[0] = first;
        all[1] = second;
        System.arraycopy(tail, 0, all, 2, tail.length);
        return all;
    }

    private static String sha1(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("运行环境没有 SHA-1", e);
        }
    }
}
