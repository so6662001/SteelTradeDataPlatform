package com.sdp.masterdata.dict.redis;

import com.sdp.testsupport.env.SdpTestEnv;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 连共用测试环境里真的 Redis 的测试用的几样东西。约定：6A 线（T-M1-06）写的键都以 {@value #LINE_PREFIX} 开头，
 * 每个测试类再加自己的一段和一段随机数；跑完按前缀找出来逐个删，不用 FLUSHDB、FLUSHALL。
 */
public final class RedisIt {

    public static final String LINE_PREFIX = "it:dic:";

    private static final SdpTestEnv ENV = SdpTestEnv.get();

    private RedisIt() {
    }

    public static String host() {
        return ENV.host();
    }

    public static int port() {
        return Integer.parseInt(ENV.value("REDIS_PORT"));
    }

    public static String address() {
        return host() + ":" + port();
    }

    public static String password() {
        return ENV.value("REDIS_PASSWORD");
    }

    public static RedisDictSharedCache.Settings settings() {
        return new RedisDictSharedCache.Settings(host(), port(), null, password(), 0, Duration.ofSeconds(2));
    }

    /** 这个测试类这一次运行用的键前缀。 */
    public static String prefix(String tag) {
        return LINE_PREFIX + tag + ":" + Long.toHexString(ThreadLocalRandom.current().nextLong(1L << 40)) + ":";
    }

    /** 这个前缀下面现在有哪些键。 */
    public static List<String> keys(RedisDictSharedCache cache, String prefix) {
        requireOwn(prefix);
        List<String> keys = new ArrayList<>();
        String cursor = "0";
        do {
            List<?> reply = (List<?>) cache.command("SCAN", cursor, "MATCH", prefix + "*", "COUNT", "1000");
            cursor = (String) reply.get(0);
            for (Object key : (List<?>) reply.get(1)) {
                keys.add((String) key);
            }
        } while (!"0".equals(cursor));
        keys.sort(null);
        return keys;
    }

    /** 这个键还有多少毫秒到期；没有这个键是 -2，没有设到期时间是 -1。 */
    public static long pttl(RedisDictSharedCache cache, String key) {
        return (Long) cache.command("PTTL", key);
    }

    /** 原样放一个值进去（测试往共用缓存里放坏内容用）。 */
    public static void setRaw(RedisDictSharedCache cache, String key, String value, Duration ttl) {
        requireOwn(key);
        cache.command("SET", key, value, "PX", Long.toString(ttl.toMillis()));
    }

    /** 删掉这个前缀下面的键，返回删了几个。 */
    public static int deleteAll(RedisDictSharedCache cache, String prefix) {
        int deleted = 0;
        for (String key : keys(cache, prefix)) {
            deleted += ((Long) cache.command("DEL", key)).intValue();
        }
        return deleted;
    }

    private static void requireOwn(String key) {
        if (!key.startsWith(LINE_PREFIX) || key.length() <= LINE_PREFIX.length()) {
            throw new IllegalArgumentException("测试只能动 " + LINE_PREFIX + " 开头的键，不能动 " + key);
        }
    }
}
