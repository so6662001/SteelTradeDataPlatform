package com.sdp.masterdata.dict.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.testsupport.env.SdpIntegrationTest;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 自己写的最小 Redis 客户端连真的 Redis（共用测试环境里的那一个，7.4）：认证、存、取、到期、选库、出错。
 * 键都在 it:dic:rsc: 下面，跑完删掉。
 */
@SdpIntegrationTest
class RedisDictSharedCacheIT {

    private static final String PREFIX = RedisIt.prefix("rsc");
    private static RedisDictSharedCache cache;

    @BeforeAll
    static void connect() {
        cache = new RedisDictSharedCache(RedisIt.settings());
    }

    @AfterAll
    static void cleanUp() {
        try (RedisDictSharedCache other = new RedisDictSharedCache(new RedisDictSharedCache.Settings(RedisIt.host(),
                RedisIt.port(), null, RedisIt.password(), 1, Duration.ofSeconds(2)))) {
            RedisIt.deleteAll(other, PREFIX);
            assertThat(RedisIt.keys(other, PREFIX)).as("1 号库里没有留下键").isEmpty();
        }
        RedisIt.deleteAll(cache, PREFIX);
        assertThat(RedisIt.keys(cache, RedisIt.LINE_PREFIX + "rsc:")).as("跑完没有留下键").isEmpty();
        cache.close();
    }

    @Test
    void 连的是真的_Redis() {
        assertThat(cache.command("PING")).isEqualTo("PONG");
        assertThat((String) cache.command("INFO", "server")).contains("redis_version:7.");
    }

    @Test
    void 存进去取得出来_中文_换行_引号原样() {
        String value = "{\"name\":\"建筑钢材\",\"note\":\"第一行\\n第二行\"}\r\n$5\r\n尾巴 \u0000 \uD83D\uDE00";

        cache.put(PREFIX + "a", value, Duration.ofSeconds(30));

        assertThat(cache.get(PREFIX + "a")).contains(value);
        assertThat(cache.get(PREFIX + "none")).isEmpty();
    }

    @Test
    void 一兆多的值存取都对() {
        String value = "分段字典".repeat(100_000) + "尾";

        cache.put(PREFIX + "big", value, Duration.ofSeconds(30));

        assertThat(cache.get(PREFIX + "big").orElseThrow()).hasSize(value.length()).isEqualTo(value);
    }

    @Test
    void 再存一次是盖掉_到期时间按新的() {
        cache.put(PREFIX + "b", "1", Duration.ofSeconds(100));
        cache.put(PREFIX + "b", "2", Duration.ofSeconds(10));

        assertThat(cache.get(PREFIX + "b")).contains("2");
        assertThat(RedisIt.pttl(cache, PREFIX + "b")).isBetween(1L, 10_000L);
    }

    @Test
    void 存的时候带到期时间_到期自己没了() throws InterruptedException {
        cache.put(PREFIX + "ttl", "v", Duration.ofMillis(300));

        assertThat(RedisIt.pttl(cache, PREFIX + "ttl")).isBetween(1L, 300L);
        assertThat(cache.get(PREFIX + "ttl")).contains("v");
        Thread.sleep(600);
        assertThat(cache.get(PREFIX + "ttl")).isEmpty();
        assertThat(RedisIt.pttl(cache, PREFIX + "ttl")).isEqualTo(-2);
    }

    @Test
    void 配了几号库就用几号库() {
        try (RedisDictSharedCache one = new RedisDictSharedCache(new RedisDictSharedCache.Settings(RedisIt.host(),
                RedisIt.port(), null, RedisIt.password(), 1, Duration.ofSeconds(2)))) {
            one.put(PREFIX + "db", "在 1 号库", Duration.ofSeconds(30));

            assertThat(one.get(PREFIX + "db")).contains("在 1 号库");
            assertThat(cache.get(PREFIX + "db")).as("0 号库里没有").isEmpty();
        }
    }

    @Test
    void 密码不对_没给密码_都被拒绝_不是悄悄当成没有() {
        try (RedisDictSharedCache wrong = new RedisDictSharedCache(new RedisDictSharedCache.Settings(RedisIt.host(),
                RedisIt.port(), null, "wrong-" + "password", 0, Duration.ofSeconds(2)));
                RedisDictSharedCache none = new RedisDictSharedCache(new RedisDictSharedCache.Settings(
                        RedisIt.host(), RedisIt.port(), null, null, 0, Duration.ofSeconds(2)))) {
            assertThatThrownBy(() -> wrong.get(PREFIX + "a")).isInstanceOf(RedisReplyException.class)
                    .hasMessageContaining("WRONGPASS");
            assertThatThrownBy(() -> none.get(PREFIX + "a")).isInstanceOf(RedisReplyException.class)
                    .hasMessageContaining("NOAUTH");
            assertThatThrownBy(() -> none.put(PREFIX + "x", "v", Duration.ofSeconds(5)))
                    .isInstanceOf(RedisReplyException.class);
        }
        assertThat(cache.get(PREFIX + "x")).isEmpty();
    }

    @Test
    void 端口上没有人听_很快报错() {
        try (RedisDictSharedCache dead = new RedisDictSharedCache(new RedisDictSharedCache.Settings(RedisIt.host(), 1,
                null, RedisIt.password(), 0, Duration.ofMillis(500)))) {
            long start = System.nanoTime();
            assertThatThrownBy(() -> dead.get(PREFIX + "a")).isInstanceOf(UncheckedIOException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
        }
    }

    @Test
    void 命令出错以后连接接着用() {
        assertThatThrownBy(() -> cache.command("NOSUCHCOMMAND")).isInstanceOf(RedisReplyException.class);
        cache.put(PREFIX + "after", "ok", Duration.ofSeconds(30));
        assertThat(cache.get(PREFIX + "after")).contains("ok");
    }

    @Test
    void 八个线程同时存取_各取到各的() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int t = 0; t < 8; t++) {
                int thread = t;
                Callable<Integer> work = () -> {
                    int ok = 0;
                    for (int i = 0; i < 50; i++) {
                        String key = PREFIX + "c:" + thread + ":" + i;
                        String value = "线程" + thread + "第" + i + "次" + "x".repeat(i * 37);
                        cache.put(key, value, Duration.ofSeconds(30));
                        if (cache.get(key).orElse("").equals(value)) {
                            ok++;
                        }
                    }
                    return ok;
                };
                results.add(pool.submit(work));
            }
            for (Future<Integer> result : results) {
                assertThat(result.get(30, TimeUnit.SECONDS)).isEqualTo(50);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(RedisIt.keys(cache, PREFIX + "c:")).hasSize(400);
    }
}
