package com.sdp.masterdata.dict;

import com.sdp.masterdata.change.DictType;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 字典的多级缓存，变更生效时按版本号失效（architecture.md 第 4 节“缓存”）。
 *
 * <p>三级，从快到慢：
 * <ol>
 *   <li>进程内：每种字典留着最近用的那一版。核对过版本号以后的“信任期”（默认 1 秒）里直接用，不做任何读写；</li>
 *   <li>共用缓存（Redis）：装配好的内容，键里带版本号，所以一个键下面的内容永远不变，也就没有“删掉旧内容”这回事，
 *       旧版本的键到期自己消失；</li>
 *   <li>业务库：版本号和内容的出处。</li>
 * </ol>
 *
 * <p>失效靠的是版本号，不靠通知：过了信任期，就到业务库核对一次现行的版本号（主键点查）。一样就续上信任期；
 * 不一样就按新版本号到共用缓存里取，没有再读库装配并写回共用缓存。主数据变更在哪个实例上生效都一样，
 * 别的实例、别的应用最迟一个信任期以后用上新版本，而且多半不用自己读库（第一个发现的实例已经写进了共用缓存）。
 * 变更生效的那个进程听到领域事件会调 {@link #invalidateAll}，下一次查马上核对，不等信任期。
 *
 * <p>共用缓存出错只是少一级：记一次、歇一会儿再试，查字典的人感觉不到。业务库出错时，手里的内容核对过还不太久
 * （默认 60 秒以内）就先用着，太久了或者手里没有就把错误抛出去。
 */
public class DictCache {

    private static final Logger LOG = LoggerFactory.getLogger(DictCache.class);

    private final DictAssembler assembler;
    private final DictSharedCache shared;
    private final DictJson json;
    private final Settings settings;
    private final LongSupplier nanoClock;

    private final Map<DictType, Entry> local = new ConcurrentHashMap<>();
    private final Map<DictType, Object> locks = new EnumMap<>(DictType.class);
    private final Map<DictType, AtomicLong> epochs = new EnumMap<>(DictType.class);
    private final Counters counters = new Counters();
    /** 共用缓存上次出错以后，到什么时候再试；没出过错是 null。 */
    private volatile Long sharedRetryAt;

    public DictCache(DictAssembler assembler, DictSharedCache shared, Settings settings) {
        this(assembler, shared, settings, System::nanoTime);
    }

    DictCache(DictAssembler assembler, DictSharedCache shared, Settings settings, LongSupplier nanoClock) {
        this.assembler = assembler;
        this.shared = shared;
        this.json = new DictJson();
        this.settings = settings;
        this.nanoClock = nanoClock;
        for (DictType type : DictType.values()) {
            locks.put(type, new Object());
            epochs.put(type, new AtomicLong());
        }
    }

    /** 这种字典现行的一版。 */
    public DictContent get(DictType type) {
        Entry entry = local.get(type);
        long now = nanoClock.getAsLong();
        if (entry != null && now - entry.nextCheckAt() < 0) {
            counters.localHits.increment();
            return entry.content();
        }
        // 一种字典同一时刻只让一个线程去核对、去装配，别的等它的结果
        synchronized (locks.get(type)) {
            entry = local.get(type);
            now = nanoClock.getAsLong();
            if (entry != null && now - entry.nextCheckAt() < 0) {
                counters.localHits.increment();
                return entry.content();
            }
            return refresh(type, entry, now);
        }
    }

    /** 这种字典下一次查的时候重新核对版本号。手里的内容不丢：版本号没变就接着用。 */
    public void invalidate(DictType type) {
        counters.invalidations.increment();
        epochs.get(type).incrementAndGet();
        long now = nanoClock.getAsLong();
        local.computeIfPresent(type, (key, entry) -> entry.checkAt(now));
    }

    public void invalidateAll() {
        for (DictType type : DictType.values()) {
            invalidate(type);
        }
    }

    public Stats stats() {
        return counters.snapshot();
    }

    private DictContent refresh(DictType type, Entry entry, long now) {
        long epoch = epochs.get(type).get();
        String current;
        counters.versionChecks.increment();
        try {
            current = assembler.version(type);
        } catch (RuntimeException e) {
            if (entry != null && now - entry.verifiedAt() <= settings.maxStale().toNanos()) {
                counters.staleServed.increment();
                LOG.warn("字典 {} 的版本号核对不了，先用手里的 {}：{}", type.code(), entry.content().version(),
                        e.toString());
                local.put(type, entry.checkAt(now + settings.localTrust().toNanos()));
                return entry.content();
            }
            throw e;
        }
        DictContent content;
        if (entry != null && entry.content().version().equals(current)) {
            counters.versionMatches.increment();
            content = entry.content();
        } else {
            content = fetch(type, current, now);
            LOG.info("字典 {} 用上版本 {}（原来是 {}），{} 条", type.code(), content.version(),
                    entry == null ? "没有" : entry.content().version(), content.items().size());
        }
        // 核对的时候又来了失效的通知（变更刚好在这中间提交）：这一次的结果照用，但不给信任期，下一次再核对
        boolean invalidatedMeanwhile = epochs.get(type).get() != epoch;
        local.put(type, new Entry(content, now, invalidatedMeanwhile ? now : now + settings.localTrust().toNanos()));
        return content;
    }

    private DictContent fetch(DictType type, String version, long now) {
        Optional<DictContent> fromShared = fromShared(type, version, now);
        if (fromShared.isPresent()) {
            return fromShared.get();
        }
        counters.dbLoads.increment();
        DictContent loaded = assembler.load(type);
        toShared(loaded, now);
        return loaded;
    }

    private Optional<DictContent> fromShared(DictType type, String version, long now) {
        if (!sharedUsable(now)) {
            return Optional.empty();
        }
        Optional<String> text;
        try {
            text = shared.get(key(type, version));
        } catch (RuntimeException e) {
            sharedFailed(e, now);
            return Optional.empty();
        }
        if (text.isEmpty()) {
            counters.sharedMisses.increment();
            return Optional.empty();
        }
        Optional<DictContent> content = json.read(type, version, text.get());
        if (content.isEmpty()) {
            // 键对、内容不对：不认，读库以后会用对的盖掉它
            counters.sharedRejected.increment();
            LOG.warn("共用缓存里字典 {} 版本 {} 的内容读不懂，改为读库", type.code(), version);
        } else {
            counters.sharedHits.increment();
        }
        return content;
    }

    private void toShared(DictContent content, long now) {
        if (!sharedUsable(now)) {
            return;
        }
        String text = json.write(content);
        if (text.length() > settings.sharedMaxChars()) {
            counters.sharedSkipped.increment();
            LOG.warn("字典 {} 版本 {} 有 {} 个字符，超过了共用缓存一个值的上限 {}，不存进去", content.type().code(),
                    content.version(), text.length(), settings.sharedMaxChars());
            return;
        }
        try {
            shared.put(key(content.type(), content.version()), text, settings.sharedTtl());
            counters.sharedPuts.increment();
        } catch (RuntimeException e) {
            sharedFailed(e, now);
        }
    }

    private boolean sharedUsable(long now) {
        Long retryAt = sharedRetryAt;
        if (retryAt == null || now - retryAt >= 0) {
            return true;
        }
        counters.sharedBypassed.increment();
        return false;
    }

    private void sharedFailed(RuntimeException e, long now) {
        counters.sharedFailures.increment();
        sharedRetryAt = now + settings.sharedRetryAfter().toNanos();
        LOG.warn("字典的共用缓存用不了，{} 秒以内不再试，先各自读库：{}", settings.sharedRetryAfter().toSeconds(),
                e.toString());
    }

    /** 共用缓存的键：前缀、条目结构的修订号、字典类型、版本号。 */
    String key(DictType type, String version) {
        return settings.keyPrefix() + "data:" + DictJson.FORMAT_REVISION + ":" + type.code() + ":" + version;
    }

    /**
     * @param verifiedAt  最近一次核对成功的时刻
     * @param nextCheckAt 到这个时刻以前不用核对
     */
    private record Entry(DictContent content, long verifiedAt, long nextCheckAt) {

        /** 内容和上次核对成功的时刻不动，只改下一次什么时候核对。 */
        Entry checkAt(long when) {
            return new Entry(content, verifiedAt, when);
        }
    }

    /**
     * @param localTrust       核对过版本号以后多久以内直接用进程内的那一份
     * @param maxStale         业务库核对不了的时候，手里的内容上次核对成功还在多久以内就先用着
     * @param sharedTtl        共用缓存里一个版本的内容留多久
     * @param sharedMaxChars   文字超过多少个字符的内容不往共用缓存里存
     * @param sharedRetryAfter 共用缓存出错以后歇多久再试
     * @param keyPrefix        共用缓存键的前缀
     */
    public record Settings(Duration localTrust, Duration maxStale, Duration sharedTtl, int sharedMaxChars,
                           Duration sharedRetryAfter, String keyPrefix) {

        public Settings {
            if (localTrust.isNegative() || maxStale.isNegative() || sharedRetryAfter.isNegative()
                    || sharedTtl.isNegative() || sharedTtl.isZero() || sharedMaxChars < 1
                    || keyPrefix == null || keyPrefix.isBlank()) {
                throw new IllegalArgumentException("字典缓存的配置不对");
            }
        }
    }

    /**
     * 各条路径各走了多少次，从进程启动算起。
     *
     * @param localHits      信任期里直接用了进程内的
     * @param versionChecks  到业务库核对了版本号
     * @param versionMatches 核对下来版本号没变
     * @param sharedHits     版本号变了（或者刚启动），内容是从共用缓存取的
     * @param sharedMisses   共用缓存里没有
     * @param sharedRejected 共用缓存里有，但内容对不上，没有用
     * @param sharedPuts     往共用缓存里存了
     * @param sharedSkipped  内容太大，没有往共用缓存里存
     * @param sharedFailures 共用缓存出错
     * @param sharedBypassed 共用缓存出错以后的歇息期里，没有去碰它
     * @param dbLoads        读库装配了
     * @param staleServed    业务库核对不了，用了手里的
     * @param invalidations  被通知失效
     */
    public record Stats(long localHits, long versionChecks, long versionMatches, long sharedHits, long sharedMisses,
                        long sharedRejected, long sharedPuts, long sharedSkipped, long sharedFailures,
                        long sharedBypassed, long dbLoads, long staleServed, long invalidations) {
    }

    private static final class Counters {
        final LongAdder localHits = new LongAdder();
        final LongAdder versionChecks = new LongAdder();
        final LongAdder versionMatches = new LongAdder();
        final LongAdder sharedHits = new LongAdder();
        final LongAdder sharedMisses = new LongAdder();
        final LongAdder sharedRejected = new LongAdder();
        final LongAdder sharedPuts = new LongAdder();
        final LongAdder sharedSkipped = new LongAdder();
        final LongAdder sharedFailures = new LongAdder();
        final LongAdder sharedBypassed = new LongAdder();
        final LongAdder dbLoads = new LongAdder();
        final LongAdder staleServed = new LongAdder();
        final LongAdder invalidations = new LongAdder();

        Stats snapshot() {
            return new Stats(localHits.sum(), versionChecks.sum(), versionMatches.sum(), sharedHits.sum(),
                    sharedMisses.sum(), sharedRejected.sum(), sharedPuts.sum(), sharedSkipped.sum(),
                    sharedFailures.sum(), sharedBypassed.sum(), dbLoads.sum(), staleServed.sum(),
                    invalidations.sum());
        }
    }
}
