package com.sdp.app.gateway.redis;

import com.sdp.testsupport.env.SdpTestEnv;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 集成测试连测试环境的 Redis。只动 it:gw: 开头的键：每个测试类用自己的一段前缀，用完按前缀逐个删，不清库。
 */
public final class ItRedis implements AutoCloseable {

    public static final String IT_PREFIX = "it:gw:";

    private final String prefix;
    private final RedisClient client;

    private ItRedis(String name) {
        SdpTestEnv env = SdpTestEnv.get();
        env.requireUp();
        this.prefix = IT_PREFIX + name + ":" + UUID.randomUUID().toString().substring(0, 8) + ":";
        this.client = new RedisClient(address(), password(), 0, Duration.ofSeconds(2), Duration.ofSeconds(2), 8);
    }

    /** name 只能是小写字母和数字。 */
    public static ItRedis open(String name) {
        if (!name.matches("[a-z0-9]+")) {
            throw new IllegalArgumentException("名字只能是小写字母和数字：" + name);
        }
        return new ItRedis(name);
    }

    public static String address() {
        SdpTestEnv env = SdpTestEnv.get();
        return env.host() + ":" + env.value("REDIS_PORT");
    }

    public static String password() {
        return SdpTestEnv.get().value("REDIS_PASSWORD");
    }

    /** 这个测试类的键前缀，以 it:gw: 开头，以冒号结尾。 */
    public String prefix() {
        return prefix;
    }

    public RedisClient client() {
        return client;
    }

    /** 这段前缀下现在有哪些键。 */
    public List<String> keys() {
        return scan(prefix + "*");
    }

    /** Redis 里一个键还有多少毫秒过期；没有过期时间是 -1，键不存在是 -2。 */
    public long ttlMillis(String key) {
        return (Long) client.command("PTTL", key);
    }

    /** 删掉这段前缀下所有的键，返回删了几个。 */
    public int deleteOwnKeys() {
        List<String> keys = keys();
        for (String key : keys) {
            client.command("DEL", key);
        }
        return keys.size();
    }

    private List<String> scan(String pattern) {
        if (!pattern.startsWith(IT_PREFIX)) {
            throw new IllegalArgumentException("只能看 it:gw: 开头的键");
        }
        List<String> keys = new ArrayList<>();
        String cursor = "0";
        do {
            List<?> reply = (List<?>) client.command("SCAN", cursor, "MATCH", pattern, "COUNT", "500");
            cursor = text(reply.get(0));
            for (Object key : (List<?>) reply.get(1)) {
                keys.add(text(key));
            }
        } while (!"0".equals(cursor));
        return keys;
    }

    private static String text(Object value) {
        return value instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8)
                : String.valueOf(value);
    }

    @Override
    public void close() {
        try {
            deleteOwnKeys();
        } finally {
            client.close();
        }
    }
}
