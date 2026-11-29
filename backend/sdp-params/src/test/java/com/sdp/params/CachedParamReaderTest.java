package com.sdp.params;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** 读参数的一方：缓存多久失效、读不到时怎么办、读不懂的值怎么办。 */
class CachedParamReaderTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 23, 10, 0);

    private final InMemoryParamEffectiveStore store = new InMemoryParamEffectiveStore();
    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
    private final ParamClock clock = new ParamClock(Clock.systemUTC());
    private final CachedParamReader reader = new CachedParamReader(store, clock, Duration.ofSeconds(5), nanos::get);

    private void put(String code, int versionNo, String value) {
        store.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, code, versionNo, value, AT, versionNo), AT);
    }

    private void pass(Duration duration) {
        nanos.addAndGet(duration.toNanos());
    }

    @Test
    void 库里一行都没有时_每个参数都是登记的默认值() {
        ParamSnapshot snapshot = reader.snapshot();
        for (ParamDefinition definition : PlatformParams.all()) {
            assertThat(snapshot.get(definition).value()).isEqualTo(definition.defaultValue());
            assertThat(snapshot.get(definition).usingDefault()).isTrue();
            assertThat(snapshot.get(definition).versionNo()).isZero();
        }
        assertThat(snapshot.revision()).isZero();
        assertThat(snapshot.unreadableCodes()).isEmpty();
        assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
    }

    @Test
    void 有效期内不再读库_过了有效期重新读() {
        reader.snapshot();
        int reads = store.reads();
        put("disclosure.k", 1, "6");

        pass(Duration.ofSeconds(5).minusNanos(1));
        assertThat(reader.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        assertThat(store.reads()).isEqualTo(reads);

        // 新值生效以后，最晚一个有效期之后读到
        pass(Duration.ofNanos(1));
        assertThat(reader.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        assertThat(store.reads()).isEqualTo(reads + 1);
    }

    @Test
    void 不走缓存的读法每次都读库_读到的同时更新缓存() {
        reader.snapshot();
        put("disclosure.k", 1, "6");
        int reads = store.reads();

        assertThat(reader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        assertThat(store.reads()).isEqualTo(reads + 1);
        assertThat(reader.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        assertThat(store.reads()).isEqualTo(reads + 1);
    }

    @Test
    void 两个实例各读各的_都以库为准_最晚一个有效期以后一致() {
        CachedParamReader other = new CachedParamReader(store, clock, Duration.ofSeconds(5), nanos::get);
        reader.snapshot();
        pass(Duration.ofSeconds(3));
        put("disclosure.k", 1, "6");
        // 另一个实例这时才第一次读：读到新值；这个实例的缓存还没过期：还是旧值
        assertThat(other.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        assertThat(reader.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        pass(Duration.ofSeconds(2));
        assertThat(reader.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        assertThat(other.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
    }

    @Test
    void 读不到库_从来没读到过_报读不到_不拿默认值顶替() {
        store.failReads(true);
        assertUnavailable(reader::snapshot);
        assertUnavailable(reader::fresh);
    }

    @Test
    void 读不到库_缓存没过期还用缓存_过期以后报读不到_不用过期的缓存也不用默认值() {
        put("disclosure.k", 3, "8");
        assertThat(reader.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        store.failReads(true);

        pass(Duration.ofSeconds(4));
        assertThat(reader.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        // 明确要最新的：不给缓存里的
        assertUnavailable(reader::fresh);

        pass(Duration.ofSeconds(1));
        assertUnavailable(reader::snapshot);
        assertUnavailable(reader::snapshot);

        // 库恢复以后恢复
        store.failReads(false);
        assertThat(reader.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
    }

    @Test
    void 库里的值按现在的定义读不懂_取这个参数时报读不到_别的参数照常_不拿默认值顶替() {
        put("disclosure.k", 2, "abc");
        put("disclosure.nMin", 1, "9999999");
        put("price.kPrice", 1, "6");
        put("no.such.param", 1, "1");

        ParamSnapshot snapshot = reader.snapshot();
        assertThat(snapshot.unreadableCodes()).containsExactlyInAnyOrder("disclosure.k", "disclosure.nMin");
        assertThatThrownBy(() -> snapshot.intValue(PlatformParams.DISCLOSURE_K)).isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode()).isEqualTo(ParamErrorCode.PARAMS_UNAVAILABLE);
        assertThatThrownBy(() -> snapshot.get(PlatformParams.DISCLOSURE_N_MIN)).isInstanceOf(BizException.class);
        assertThat(snapshot.intValue(PlatformParams.PRICE_K)).isEqualTo(6);
        assertThat(snapshot.intValue(PlatformParams.INGEST_BATCH_MAX_ROWS)).isEqualTo(1000);
    }

    @Test
    void 有效期为零就是不缓存_超过上限的配置不接受() {
        CachedParamReader uncached = new CachedParamReader(store, clock, Duration.ZERO, nanos::get);
        uncached.snapshot();
        int reads = store.reads();
        uncached.snapshot();
        assertThat(store.reads()).isEqualTo(reads + 1);

        assertThatThrownBy(() -> new CachedParamReader(store, clock, Duration.ofSeconds(61)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("sdp.params.cache-ttl");
        assertThatThrownBy(() -> new CachedParamReader(store, clock, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CachedParamReader(store, clock, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(CachedParamReader.DEFAULT_TTL).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void 读得慢的一次不会盖掉比它后开始的那一次的结果() {
        // 开始得早的读（startedNanos 小）后写缓存时，缓存里已经是开始得晚的那次的结果：不覆盖
        AtomicLong time = new AtomicLong(100);
        InMemoryParamEffectiveStore slowStore = new InMemoryParamEffectiveStore();
        CachedParamReader target = new CachedParamReader(slowStore, clock, Duration.ofSeconds(5), time::get);
        slowStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.k", 1, "6", AT, 1L), AT);
        time.set(200);
        target.fresh();
        // 时间倒回去模拟“更早开始的那次读现在才读完”
        slowStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.k", 2, "7", AT, 2L), AT);
        time.set(150);
        assertThat(target.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(7);
        time.set(201);
        // 缓存里还是 200 那一次的（它开始得更晚）
        assertThat(target.snapshot().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
    }

    private static void assertUnavailable(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode()).isEqualTo(ParamErrorCode.PARAMS_UNAVAILABLE);
    }
}
