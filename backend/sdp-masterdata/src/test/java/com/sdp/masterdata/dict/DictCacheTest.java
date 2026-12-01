package com.sdp.masterdata.dict;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictItems.CategoryItem;
import com.sdp.masterdata.dict.DictRows.CategoryRow;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 缓存的各条路径：命中、版本一致、版本不一致、失效通知、共用缓存出错、业务库出错。出处和共用缓存都是内存里的替身，
 * 钟是可以拨的。连真的 TiDB、真的 Redis 的在 DictCacheRedisIT。
 */
class DictCacheTest {

    private static final Duration TRUST = Duration.ofSeconds(1);
    private static final String PREFIX = "t:dict:";

    private final FakeDictSource source = FakeDictSource.sample();
    private final FakeSharedCache shared = new FakeSharedCache();
    private final AtomicLong nanos = new AtomicLong(1_000_000_000_000L);
    private final DictCache cache = newCache(source, 4_000_000);

    private DictCache newCache(FakeDictSource from, int maxChars) {
        return new DictCache(new DictAssembler(from, TransactionOperations.withoutTransaction()), shared,
                new DictCache.Settings(TRUST, Duration.ofSeconds(60), Duration.ofMinutes(10), maxChars,
                        Duration.ofSeconds(5), PREFIX), nanos::get);
    }

    private void pass(Duration duration) {
        nanos.addAndGet(duration.toNanos());
    }

    /** 模拟一次主数据变更生效：内容变了，版本号也变了。 */
    private void activateChange(String newVersion) {
        source.categories.add(new CategoryRow(900 + source.categories.size(), "NEW" + source.categories.size(),
                "新大类" + source.categories.size(), "TONNAGE", true, 900, true));
        source.versions.put(DictType.CATEGORY, newVersion);
    }

    private static List<String> codes(DictContent content) {
        return content.items().stream().map(item -> ((CategoryItem) item).code()).toList();
    }

    @Test
    void 第一次查_核对版本号_共用缓存里没有_读库装配_写进共用缓存() {
        DictContent content = cache.get(DictType.CATEGORY);

        assertThat(content.version()).isEqualTo("2026.11.01");
        assertThat(codes(content)).containsExactly("CONSTRUCTION", "PIPE", "ACCESSORY");
        DictCache.Stats stats = cache.stats();
        assertThat(stats.versionChecks()).isEqualTo(1);
        assertThat(stats.sharedMisses()).isEqualTo(1);
        assertThat(stats.dbLoads()).isEqualTo(1);
        assertThat(stats.sharedPuts()).isEqualTo(1);
        assertThat(stats.localHits()).isZero();
        assertThat(shared.values).containsOnlyKeys(PREFIX + "data:" + DictJson.FORMAT_REVISION + ":category:2026.11.01");
        assertThat(shared.ttls.get(PREFIX + "data:" + DictJson.FORMAT_REVISION + ":category:2026.11.01"))
                .isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void 命中_信任期里再查_不问版本号_不读库_不碰共用缓存() {
        DictContent first = cache.get(DictType.CATEGORY);
        int versionCalls = source.versionCalls.get();
        int contentCalls = source.contentCalls.get();
        int sharedCalls = shared.calls.get();

        pass(TRUST.minusNanos(1));
        for (int i = 0; i < 50; i++) {
            assertThat(cache.get(DictType.CATEGORY)).isSameAs(first);
        }

        assertThat(source.versionCalls.get()).isEqualTo(versionCalls);
        assertThat(source.contentCalls.get()).isEqualTo(contentCalls);
        assertThat(shared.calls.get()).isEqualTo(sharedCalls);
        assertThat(cache.stats().localHits()).isEqualTo(50);
    }

    @Test
    void 信任期里内容变了也看不到_这是信任期的代价() {
        cache.get(DictType.CATEGORY);
        activateChange("2026.11.02");
        pass(TRUST.minusNanos(1));

        assertThat(cache.get(DictType.CATEGORY).version()).isEqualTo("2026.11.01");
    }

    @Test
    void 版本一致_过了信任期只核对一次版本号_不读内容_接着用手里的() {
        DictContent first = cache.get(DictType.CATEGORY);
        int versionCalls = source.versionCalls.get();
        int contentCalls = source.contentCalls.get();
        int sharedCalls = shared.calls.get();

        pass(TRUST);
        assertThat(cache.get(DictType.CATEGORY)).isSameAs(first);

        assertThat(source.versionCalls.get()).isEqualTo(versionCalls + 1);
        assertThat(source.contentCalls.get()).isEqualTo(contentCalls);
        assertThat(shared.calls.get()).as("版本号没变不去共用缓存").isEqualTo(sharedCalls);
        assertThat(cache.stats().versionMatches()).isEqualTo(1);
        // 核对过了，又有一个信任期
        cache.get(DictType.CATEGORY);
        assertThat(source.versionCalls.get()).isEqualTo(versionCalls + 1);
    }

    @Test
    void 版本不一致_过了信任期发现版本号变了_换成新内容() {
        cache.get(DictType.CATEGORY);
        activateChange("2026.11.02");

        pass(TRUST);
        DictContent second = cache.get(DictType.CATEGORY);

        assertThat(second.version()).isEqualTo("2026.11.02");
        assertThat(codes(second)).contains("NEW5");
        assertThat(cache.stats().dbLoads()).isEqualTo(2);
        assertThat(shared.values).as("新旧两版各一个键，旧的等它自己到期")
                .containsOnlyKeys(key("2026.11.01"), key("2026.11.02"));
    }

    @Test
    void 多个实例_别的实例已经装配过的版本_从共用缓存取_不读库() {
        FakeDictSource sourceOfB = FakeDictSource.sample();
        DictCache instanceB = newCache(sourceOfB, 4_000_000);
        cache.get(DictType.CATEGORY);
        instanceB.get(DictType.CATEGORY);
        assertThat(instanceB.stats().sharedHits()).as("第二个实例启动后第一次查就用上了第一个实例存的").isEqualTo(1);
        assertThat(sourceOfB.contentCalls.get()).isZero();

        // 变更在 A 上生效：A 听到事件马上换；B 没有事件，过了信任期核对版本号才换，内容从共用缓存取
        activateChange("2026.11.02");
        sourceOfB.versions.put(DictType.CATEGORY, "2026.11.02");
        cache.invalidateAll();
        assertThat(cache.get(DictType.CATEGORY).version()).isEqualTo("2026.11.02");
        assertThat(instanceB.get(DictType.CATEGORY).version()).as("B 还在信任期里").isEqualTo("2026.11.01");

        pass(TRUST);
        DictContent onB = instanceB.get(DictType.CATEGORY);
        assertThat(onB.version()).isEqualTo("2026.11.02");
        assertThat(codes(onB)).as("B 自己的库里没有新大类（替身），内容确实是从共用缓存来的").contains("NEW5");
        assertThat(sourceOfB.contentCalls.get()).isZero();
        assertThat(instanceB.stats().sharedHits()).isEqualTo(2);
        assertThat(instanceB.stats().dbLoads()).isZero();
    }

    @Test
    void 失效通知_下一次查马上核对_不等信任期() {
        cache.get(DictType.CATEGORY);
        activateChange("2026.11.02");

        cache.invalidate(DictType.CATEGORY);

        assertThat(cache.get(DictType.CATEGORY).version()).isEqualTo("2026.11.02");
        assertThat(cache.stats().invalidations()).isEqualTo(1);
    }

    @Test
    void 失效通知来了但版本号没变_只多核对一次_内容不重读() {
        DictContent first = cache.get(DictType.CATEGORY);
        int versionCalls = source.versionCalls.get();
        int contentCalls = source.contentCalls.get();

        cache.invalidateAll();

        assertThat(cache.get(DictType.CATEGORY)).isSameAs(first);
        assertThat(source.versionCalls.get()).isEqualTo(versionCalls + 1);
        assertThat(source.contentCalls.get()).isEqualTo(contentCalls);
        assertThat(cache.stats().invalidations()).isEqualTo(DictType.values().length);
    }

    @Test
    void 失效通知只管被通知的那一种() {
        cache.get(DictType.CATEGORY);
        cache.get(DictType.MATERIAL);
        int versionCalls = source.versionCalls.get();

        cache.invalidate(DictType.MATERIAL);
        cache.get(DictType.CATEGORY);
        assertThat(source.versionCalls.get()).isEqualTo(versionCalls);
        cache.get(DictType.MATERIAL);
        assertThat(source.versionCalls.get()).isEqualTo(versionCalls + 1);
    }

    @Test
    void 正在核对的时候来了失效通知_这一次的结果不给信任期_下一次再核对() {
        cache.get(DictType.CATEGORY);
        pass(TRUST);
        // 核对版本号（读到旧的）之后、存结果之前，变更提交了并且通知到了
        source.afterVersionRead = () -> {
            activateChange("2026.11.02");
            cache.invalidate(DictType.CATEGORY);
        };

        assertThat(cache.get(DictType.CATEGORY).version()).as("这一次读到的还是旧的").isEqualTo("2026.11.01");
        assertThat(cache.get(DictType.CATEGORY).version()).as("没有信任期，马上又核对").isEqualTo("2026.11.02");
    }

    @Test
    void 读库装配的时候版本号又变了_存的是装配时读到的那一版_版本号和内容对得上() {
        // 核对时是 .01；装配的事务里读到的已经是 .02 和它的内容
        source.afterVersionRead = () -> activateChange("2026.11.02");

        DictContent content = cache.get(DictType.CATEGORY);

        assertThat(content.version()).isEqualTo("2026.11.02");
        assertThat(codes(content)).contains("NEW5");
        assertThat(shared.values).as("没有把新内容存到旧版本号的键下面").containsOnlyKeys(key("2026.11.02"));
    }

    @Test
    void 共用缓存里的内容对不上_不用_读库以后用对的盖掉() {
        shared.values.put(key("2026.11.01"), "{\"type\":\"material\",\"version\":\"2026.11.01\",\"items\":[]}");

        DictContent content = cache.get(DictType.CATEGORY);

        assertThat(codes(content)).containsExactly("CONSTRUCTION", "PIPE", "ACCESSORY");
        assertThat(cache.stats().sharedRejected()).isEqualTo(1);
        assertThat(cache.stats().dbLoads()).isEqualTo(1);
        assertThat(shared.values.get(key("2026.11.01"))).startsWith("{\"type\":\"category\"");
    }

    @Test
    void 共用缓存出错_照样查得到_歇一会儿再试_好了以后接着用() {
        shared.failure = new IllegalStateException("连不上");

        assertThat(cache.get(DictType.CATEGORY).version()).isEqualTo("2026.11.01");
        assertThat(cache.stats().sharedFailures()).as("取的时候错了一次，存的时候不再去碰").isEqualTo(1);
        assertThat(cache.stats().dbLoads()).isEqualTo(1);
        int callsWhenDown = shared.calls.get();

        // 歇息期里别的字典也不去碰它
        assertThat(cache.get(DictType.MATERIAL).items()).isNotEmpty();
        assertThat(shared.calls.get()).isEqualTo(callsWhenDown);
        assertThat(cache.stats().sharedBypassed()).isGreaterThanOrEqualTo(2);

        // 过了歇息期、它也好了：接着用
        shared.failure = null;
        pass(Duration.ofSeconds(5));
        activateChange("2026.11.02");
        assertThat(cache.get(DictType.CATEGORY).version()).isEqualTo("2026.11.02");
        assertThat(shared.values).containsKey(key("2026.11.02"));
        assertThat(cache.stats().sharedFailures()).isEqualTo(1);
    }

    @Test
    void 共用缓存只是存的时候出错_也不影响查() {
        shared.failOnPut = new IllegalStateException("内存满了");

        assertThat(cache.get(DictType.CATEGORY).version()).isEqualTo("2026.11.01");
        assertThat(cache.stats().sharedFailures()).isEqualTo(1);
        assertThat(shared.values).isEmpty();
    }

    @Test
    void 内容太大的不往共用缓存里存_进程内照样有() {
        DictCache small = newCache(source, 50);

        DictContent content = small.get(DictType.CATEGORY);

        assertThat(content.items()).isNotEmpty();
        assertThat(small.stats().sharedSkipped()).isEqualTo(1);
        assertThat(small.stats().sharedPuts()).isZero();
        assertThat(shared.values).isEmpty();
        assertThat(small.get(DictType.CATEGORY)).isSameAs(content);
    }

    @Test
    void 业务库核对不了版本号_手里的还不太旧就先用着_太旧了就报错() {
        DictContent first = cache.get(DictType.CATEGORY);
        source.versionFailure = new IllegalStateException("业务库连不上");

        pass(TRUST);
        assertThat(cache.get(DictType.CATEGORY)).isSameAs(first);
        assertThat(cache.stats().staleServed()).isEqualTo(1);
        int versionCalls = source.versionCalls.get();
        // 接下来一个信任期里不再去试，免得每个请求都去撞坏掉的库
        assertThat(cache.get(DictType.CATEGORY)).isSameAs(first);
        assertThat(source.versionCalls.get()).isEqualTo(versionCalls);

        // 上次核对成功已经是 60 秒以前了：不再用
        pass(Duration.ofSeconds(60));
        assertThatThrownBy(() -> cache.get(DictType.CATEGORY)).isInstanceOf(IllegalStateException.class)
                .hasMessage("业务库连不上");

        // 库好了就恢复
        source.versionFailure = null;
        assertThat(cache.get(DictType.CATEGORY)).isSameAs(first);
    }

    @Test
    void 业务库核对不了版本号_手里没有内容_直接报错() {
        source.versionFailure = new IllegalStateException("业务库连不上");

        assertThatThrownBy(() -> cache.get(DictType.CATEGORY)).isInstanceOf(IllegalStateException.class);
        assertThat(cache.stats().staleServed()).isZero();
    }

    @Test
    void 信任期配成零_每次都核对版本号() {
        DictCache strict = new DictCache(new DictAssembler(source, TransactionOperations.withoutTransaction()), shared,
                new DictCache.Settings(Duration.ZERO, Duration.ofSeconds(60), Duration.ofMinutes(10), 4_000_000,
                        Duration.ofSeconds(5), PREFIX), nanos::get);

        strict.get(DictType.CATEGORY);
        int versionCalls = source.versionCalls.get();
        strict.get(DictType.CATEGORY);
        assertThat(source.versionCalls.get()).as("没变：只核对").isEqualTo(versionCalls + 1);
        activateChange("2026.11.02");

        assertThat(strict.get(DictType.CATEGORY).version()).isEqualTo("2026.11.02");
        assertThat(source.versionCalls.get()).as("变了：核对一次，装配的事务里再读一次").isEqualTo(versionCalls + 3);
        assertThat(strict.stats().versionChecks()).isEqualTo(3);
        assertThat(strict.stats().localHits()).isZero();
    }

    @Test
    void 九种字典各有各的键_互不相干() {
        for (DictType type : DictType.values()) {
            assertThat(cache.get(type).type()).isEqualTo(type);
        }

        assertThat(shared.values).hasSize(DictType.values().length);
        for (DictType type : DictType.values()) {
            assertThat(shared.values).containsKey(cache.key(type, "2026.11.01"));
        }
        assertThat(cache.stats().dbLoads()).isEqualTo(DictType.values().length);
    }

    @Test
    void 很多线程同时第一次查_只读一次库() throws Exception {
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<DictContent>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return cache.get(DictType.DIMENSION_VALUES);
                }));
            }
            start.countDown();
            DictContent first = futures.get(0).get(10, TimeUnit.SECONDS);
            for (Future<DictContent> future : futures) {
                assertThat(future.get(10, TimeUnit.SECONDS)).isSameAs(first);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(cache.stats().dbLoads()).isEqualTo(1);
        assertThat(cache.stats().versionChecks()).isEqualTo(1);
    }

    @Test
    void 配置不对的不收() {
        assertThatThrownBy(() -> new DictCache.Settings(Duration.ofSeconds(-1), Duration.ZERO, Duration.ofMinutes(1),
                1, Duration.ZERO, "p:")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DictCache.Settings(Duration.ZERO, Duration.ZERO, Duration.ZERO, 1,
                Duration.ZERO, "p:")).as("共用缓存里的内容必须有有效期").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DictCache.Settings(Duration.ZERO, Duration.ZERO, Duration.ofMinutes(1), 1,
                Duration.ZERO, " ")).isInstanceOf(IllegalArgumentException.class);
    }

    private static String key(String version) {
        return PREFIX + "data:" + DictJson.FORMAT_REVISION + ":category:" + version;
    }

    /** 共用缓存的替身：内存里的一张表，记着被碰了几次，可以让它出错。 */
    private static final class FakeSharedCache implements DictSharedCache {

        final Map<String, String> values = new ConcurrentHashMap<>();
        final Map<String, Duration> ttls = new ConcurrentHashMap<>();
        final AtomicInteger calls = new AtomicInteger();
        volatile RuntimeException failure;
        volatile RuntimeException failOnPut;

        @Override
        public Optional<String> get(String key) {
            calls.incrementAndGet();
            if (failure != null) {
                throw failure;
            }
            return Optional.ofNullable(values.get(key));
        }

        @Override
        public void put(String key, String value, Duration ttl) {
            calls.incrementAndGet();
            if (failure != null) {
                throw failure;
            }
            if (failOnPut != null) {
                throw failOnPut;
            }
            values.put(key, value);
            ttls.put(key, ttl);
        }
    }
}
