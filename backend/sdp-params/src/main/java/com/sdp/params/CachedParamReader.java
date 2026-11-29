package com.sdp.params;

import com.sdp.common.error.BizException;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import java.time.Duration;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 读平台参数，带一个很短的进程内缓存。
 *
 * <p>缓存：整套参数一次读出来（一条按主键前缀的范围查询，几十行），在本进程里留 ttl 这么久（默认 5 秒）。
 * 各个应用实例各读各的，都以库为准，所以一条变更生效以后最晚 ttl 之后所有实例都读到新值；
 * 这中间不同实例读到的可能差一版。没有做跨实例的失效通知：5 秒的差别对参数的用法（按批次、按周期取）没有影响，
 * 要在一个批次里用同一版的，批次开始时调用 {@link #fresh()} 取一次、整个批次用这一份。
 *
 * <p>读不到时不放宽：缓存过期以后库读不到，抛 {@link ParamErrorCode#PARAMS_UNAVAILABLE}；
 * 不返回默认值（默认值可能比现行值宽），也不返回过期的缓存（过期的缓存里可能是已经被收紧掉的旧值）。
 * 没生效的版本读不到，是因为它们根本不在 param_effective 这张表里：只有到了生效时间、
 * 由生效任务在一个事务里写进来的内容才在这里。
 */
public final class CachedParamReader implements ParamReader {

    /** 缓存有效期的默认值。 */
    public static final Duration DEFAULT_TTL = Duration.ofSeconds(5);
    /** 缓存有效期最长能配到多少：再长，收紧的变更生效以后旧值还会被用很久。 */
    public static final Duration MAX_TTL = Duration.ofSeconds(60);

    private static final Logger log = LoggerFactory.getLogger(CachedParamReader.class);

    private final ParamEffectiveStore store;
    private final ParamClock clock;
    private final long ttlNanos;
    private final LongSupplier nanoTime;

    private volatile Cached cached;

    private record Cached(ParamSnapshot snapshot, long loadedNanos) {
    }

    public CachedParamReader(ParamEffectiveStore store, ParamClock clock, Duration ttl) {
        this(store, clock, ttl, System::nanoTime);
    }

    /** nanoTime 可以换，只是为了测试时不用真的等。 */
    CachedParamReader(ParamEffectiveStore store, ParamClock clock, Duration ttl, LongSupplier nanoTime) {
        if (ttl == null || ttl.isNegative() || ttl.compareTo(MAX_TTL) > 0) {
            throw new IllegalArgumentException("参数缓存的有效期（sdp.params.cache-ttl）要在 0 到 " + MAX_TTL.toSeconds()
                    + " 秒之间");
        }
        this.store = store;
        this.clock = clock;
        this.ttlNanos = ttl.toNanos();
        this.nanoTime = nanoTime;
    }

    @Override
    public ParamSnapshot snapshot() {
        Cached current = cached;
        if (current != null && nanoTime.getAsLong() - current.loadedNanos() < ttlNanos) {
            return current.snapshot();
        }
        return load();
    }

    @Override
    public ParamSnapshot fresh() {
        return load();
    }

    /**
     * 读库。不加锁：缓存刚过期时几个线程可能各读一次，都是几十行的小查询，结果一样；
     * 加锁反而会让库慢的时候所有读参数的线程排成一队。
     */
    private ParamSnapshot load() {
        // 先记时间再读库：有效期从开始读的那一刻算，读得慢不会让缓存显得比实际新
        long startedNanos = nanoTime.getAsLong();
        ParamSnapshot snapshot;
        try {
            snapshot = ParamSnapshots.build(store.findAll(PlatformParams.CHANGE_TYPE), clock.now());
        } catch (RuntimeException e) {
            log.error("读平台参数失败，按读不到处理（不使用默认值，也不使用过期的缓存）", e);
            throw new BizException(ParamErrorCode.PARAMS_UNAVAILABLE, ParamErrorCode.PARAMS_UNAVAILABLE.message(), e);
        }
        if (!snapshot.unreadableCodes().isEmpty()) {
            log.error("这些平台参数在库里的取值按现在的定义读不懂，取它们时会报错：{}", snapshot.unreadableCodes());
        }
        Cached current = cached;
        if (current == null || startedNanos - current.loadedNanos() >= 0) {
            cached = new Cached(snapshot, startedNanos);
        }
        return snapshot;
    }
}
