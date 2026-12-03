package com.sdp.params.disclosure;

import com.sdp.common.error.BizException;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.params.CachedParamReader;
import com.sdp.params.ParamClock;
import java.time.Duration;
import java.util.List;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 读各大类现行的披露粒度，带一个很短的进程内缓存。做法和 {@link CachedParamReader} 一样：
 *
 * <p>缓存：现行表整张读出来（主键上的范围扫描，现在 9 行），连同那一刻全平台的最细地区、时间粒度和
 * “品名以下查询的整周期”的全平台默认值（直接读库，不用参数的缓存，免得两层缓存叠起来旧两个有效期），在本进程里留 ttl 这么久（和参数缓存同一个配置项 sdp.params.cache-ttl，默认 5 秒）。
 * 各个应用实例各读各的，都以库为准；要在一个批次里用同一版的，批次开始时调用 {@link #fresh()} 取一次、整个批次用这一份。
 *
 * <p>读不到时不放宽：缓存过期以后库读不到、库里的取值不认识，抛 5820（全平台参数读不到是 5530）；
 * 不返回起步值，也不返回过期的缓存（过期的缓存里可能是已经被收紧掉的旧配置）。
 *
 * <p>别的模块要知道“某个大类实际执行的整周期”，读 {@code snapshot().effective(大类编码).wholePeriod()}：
 * 那是默认值和这个大类单独设的值里更粗的（没有单独设的就是默认值），不要自己去读表或者读参数再算。
 * 默认值的变更生效以后，最多过一个缓存有效期各实例就按新的算；要立刻按新的，用 {@link #fresh()}。
 *
 * <p>没生效的版本读不到，是因为它们根本不在现行表里：只有到了生效时间、由生效任务在一个事务里写进来的内容才在这里。
 */
public final class CachedDisclosureGranularityReader implements DisclosureGranularityReader {

    private static final Logger log = LoggerFactory.getLogger(CachedDisclosureGranularityReader.class);

    private final DisclosureGranularityStore store;
    private final ParamReader params;
    private final ParamClock clock;
    private final long ttlNanos;
    private final LongSupplier nanoTime;

    private volatile Cached cached;

    private record Cached(DisclosureGranularitySnapshot snapshot, long loadedNanos) {
    }

    public CachedDisclosureGranularityReader(DisclosureGranularityStore store, ParamReader params, ParamClock clock,
            Duration ttl) {
        this(store, params, clock, ttl, System::nanoTime);
    }

    /** nanoTime 可以换，只是为了测试时不用真的等。 */
    CachedDisclosureGranularityReader(DisclosureGranularityStore store, ParamReader params, ParamClock clock,
            Duration ttl, LongSupplier nanoTime) {
        if (ttl == null || ttl.isNegative() || ttl.compareTo(CachedParamReader.MAX_TTL) > 0) {
            throw new IllegalArgumentException("披露粒度缓存的有效期（sdp.params.cache-ttl）要在 0 到 "
                    + CachedParamReader.MAX_TTL.toSeconds() + " 秒之间");
        }
        this.store = store;
        this.params = params;
        this.clock = clock;
        this.ttlNanos = ttl.toNanos();
        this.nanoTime = nanoTime;
    }

    @Override
    public DisclosureGranularitySnapshot snapshot() {
        Cached current = cached;
        if (current != null && nanoTime.getAsLong() - current.loadedNanos() < ttlNanos) {
            return current.snapshot();
        }
        return load();
    }

    @Override
    public DisclosureGranularitySnapshot fresh() {
        return load();
    }

    /** 读库。不加锁，理由和 {@link CachedParamReader} 一样：几个线程各读一次也只是几行的小查询。 */
    private DisclosureGranularitySnapshot load() {
        // 先记时间再读库：有效期从开始读的那一刻算，读得慢不会让缓存显得比实际新
        long startedNanos = nanoTime.getAsLong();
        DisclosureGranularitySnapshot snapshot;
        try {
            List<CategoryDisclosureGranularity> rows = store.findAll();
            ParamSnapshot global = params.fresh();
            snapshot = new DisclosureGranularitySnapshot(rows, DisclosureGlobalGrains.region(global),
                    DisclosureGlobalGrains.time(global), DisclosureGlobalGrains.wholePeriod(global), clock.now());
        } catch (BizException e) {
            // 全平台参数读不到（5530）或者读到的选项不认识（5820）：原样往外报
            throw e;
        } catch (RuntimeException e) {
            log.error("读分品类披露粒度失败，按读不到处理（不使用起步值，也不使用过期的缓存）", e);
            throw new BizException(DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE,
                    DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE.message(), e);
        }
        Cached current = cached;
        if (current == null || startedNanos - current.loadedNanos() >= 0) {
            cached = new Cached(snapshot, startedNanos);
        }
        return snapshot;
    }
}
