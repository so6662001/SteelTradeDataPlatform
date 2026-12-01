package com.sdp.app.gateway.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.app.gateway.redis.GatewayStore.RateDecision;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 网关放在 Redis 里的状态，连测试环境真的 Redis（7.4）。键都在 it:gw:store:随机串: 下面，用完逐个删掉。
 */
@SdpIntegrationTest
class RedisGatewayStoreIT {

    private static ItRedis redis;
    private static RedisGatewayStore store;

    @BeforeAll
    static void connect() {
        redis = ItRedis.open("store");
        store = new RedisGatewayStore(redis.client());
    }

    @AfterAll
    static void cleanUp() {
        if (redis != null) {
            redis.close();
        }
    }

    private static String key(String name) {
        return redis.prefix() + name;
    }

    @Test
    void 不存在才写_已经有了不动原来的值_带过期时间() {
        assertThat(store.putIfAbsent(key("nonce:1"), "first", Duration.ofSeconds(30))).isTrue();
        assertThat(store.putIfAbsent(key("nonce:1"), "second", Duration.ofSeconds(30))).isFalse();

        assertThat(store.get(key("nonce:1"))).contains("first");
        assertThat(redis.ttlMillis(key("nonce:1"))).isBetween(25_000L, 30_000L);
    }

    @Test
    void 过期以后又能写() throws Exception {
        assertThat(store.putIfAbsent(key("nonce:short"), "1", Duration.ofMillis(150))).isTrue();
        assertThat(store.putIfAbsent(key("nonce:short"), "1", Duration.ofMillis(150))).isFalse();
        Thread.sleep(300);
        assertThat(store.get(key("nonce:short"))).isEmpty();
        assertThat(store.putIfAbsent(key("nonce:short"), "1", Duration.ofSeconds(30))).isTrue();
    }

    @Test
    void 很多线程同时抢同一个键_只有一个抢到() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            AtomicInteger won = new AtomicInteger();
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                futures.add(pool.submit(() -> {
                    if (store.putIfAbsent(key("nonce:race"), "1", Duration.ofSeconds(30))) {
                        won.incrementAndGet();
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
            assertThat(won).hasValue(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 覆盖写_读_删_中文和长内容原样() {
        String value = "D{\"body\":\"" + "受理结果".repeat(2000) + "\"}";
        store.put(key("idem:1"), "P", Duration.ofSeconds(30));
        store.put(key("idem:1"), value, Duration.ofHours(24));

        assertThat(store.get(key("idem:1"))).contains(value);
        assertThat(redis.ttlMillis(key("idem:1"))).isBetween(86_390_000L, 86_400_000L);

        store.delete(key("idem:1"));
        assertThat(store.get(key("idem:1"))).isEmpty();
        store.delete(key("idem:1"));
    }

    @Test
    void 令牌桶_一开始是满的_取完就拒绝_告诉要等多久() {
        // 每分钟 60 个、最多攒 5 个：一秒补一个
        for (int i = 0; i < 5; i++) {
            assertThat(store.takeToken(key("rate:a"), 60, 5).allowed()).as("第 %s 次", i + 1).isTrue();
        }
        RateDecision rejected = store.takeToken(key("rate:a"), 60, 5);

        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfterMillis()).isBetween(1L, 1000L);
    }

    @Test
    void 令牌桶_按速度补_不超过容量() throws Exception {
        // 每分钟 600 个、最多攒 2 个：一百毫秒补一个
        assertThat(store.takeToken(key("rate:b"), 600, 2).allowed()).isTrue();
        assertThat(store.takeToken(key("rate:b"), 600, 2).allowed()).isTrue();
        assertThat(store.takeToken(key("rate:b"), 600, 2).allowed()).isFalse();

        Thread.sleep(130);
        assertThat(store.takeToken(key("rate:b"), 600, 2).allowed()).as("过了一百多毫秒，补了一个").isTrue();
        assertThat(store.takeToken(key("rate:b"), 600, 2).allowed()).as("只补了一个").isFalse();

        Thread.sleep(600);
        int taken = 0;
        while (store.takeToken(key("rate:b"), 600, 2).allowed()) {
            taken++;
        }
        assertThat(taken).as("歇了六百毫秒也只攒到容量那么多").isEqualTo(2);
    }

    @Test
    void 令牌桶_很多线程同时取_放行的个数不超过容量加上这段时间补的() throws Exception {
        // 每分钟 60 个、最多攒 20 个：这个测试跑不了一秒，最多再补一个
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                tasks.add(() -> store.takeToken(key("rate:c"), 60, 20).allowed());
            }
            int allowed = 0;
            for (Future<Boolean> future : pool.invokeAll(tasks)) {
                if (future.get()) {
                    allowed++;
                }
            }
            assertThat(allowed).isBetween(20, 22);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 令牌桶的键自己会过期_不用的企业不占地方() {
        store.takeToken(key("rate:d"), 1200, 20);

        // 攒满只要一秒，再留一秒
        assertThat(redis.ttlMillis(key("rate:d"))).isBetween(1L, 2000L);
    }

    @Test
    void 各个桶互不影响() {
        assertThat(store.takeToken(key("rate:prod:1"), 60, 1).allowed()).isTrue();
        assertThat(store.takeToken(key("rate:prod:1"), 60, 1).allowed()).isFalse();
        assertThat(store.takeToken(key("rate:sandbox:1"), 60, 1).allowed()).isTrue();
    }

    @Test
    void 速度和容量小于一_直接报错() {
        assertThatThrownBy(() -> store.takeToken(key("rate:f"), 0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.takeToken(key("rate:f"), 60, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 连不上Redis_每个方法都抛GatewayStoreException_很快_不卡住() {
        try (RedisClient unreachable = new RedisClient("127.0.0.1:1", null, 0, Duration.ofMillis(300),
                Duration.ofMillis(300), 2)) {
            RedisGatewayStore broken = new RedisGatewayStore(unreachable);
            long start = System.nanoTime();

            assertThatThrownBy(() -> broken.putIfAbsent(key("x"), "1", Duration.ofSeconds(1)))
                    .isInstanceOf(GatewayStoreException.class);
            assertThatThrownBy(() -> broken.get(key("x"))).isInstanceOf(GatewayStoreException.class);
            assertThatThrownBy(() -> broken.put(key("x"), "1", Duration.ofSeconds(1)))
                    .isInstanceOf(GatewayStoreException.class);
            assertThatThrownBy(() -> broken.delete(key("x"))).isInstanceOf(GatewayStoreException.class);
            assertThatThrownBy(() -> broken.takeToken(key("x"), 60, 1)).isInstanceOf(GatewayStoreException.class);

            assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(3000);
        }
    }

    @Test
    void 密码不对_抛GatewayStoreException_提示里没有密码() {
        try (RedisClient wrong = new RedisClient(ItRedis.address(), "wrong-" + "password", 0, Duration.ofSeconds(1),
                Duration.ofSeconds(1), 2)) {
            assertThatThrownBy(() -> new RedisGatewayStore(wrong).get(key("x")))
                    .isInstanceOf(GatewayStoreException.class).hasMessageNotContaining("wrong-");
        }
    }

    @Test
    void 用完以后自己的键删得干净_只动自己前缀下的() {
        try (ItRedis own = ItRedis.open("cleanup")) {
            RedisGatewayStore mine = new RedisGatewayStore(own.client());
            mine.put(own.prefix() + "a", "1", Duration.ofMinutes(5));
            mine.takeToken(own.prefix() + "rate", 60, 5);
            assertThat(own.keys()).hasSize(2);
            assertThat(own.prefix()).startsWith("it:gw:cleanup:");

            assertThat(own.deleteOwnKeys()).isEqualTo(2);
            assertThat(own.keys()).isEmpty();
        }
    }
}
