package com.sdp.app.gateway.pipeline;

import com.sdp.access.gateway.AccessCredential;
import com.sdp.access.gateway.AccessCredentialReader;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 应用和它的密钥的本地缓存（architecture.md 第 4 节：应用密钥放本地缓存，变更时按版本号失效）。
 *
 * <p>命中时不读库、不解密：一次调用只剩一次 HMAC。每隔一小段时间（默认 5 秒）用一次按应用标识的点查核对版本号，
 * 版本号没变接着用，变了（停用、启用、轮换、改白名单都会让它加 1）才重读、重新解密。
 * 所以停用最迟过这么一小段时间生效。密钥到期、并行期结束不改版本号，由验签时按当时的时间判断，不靠缓存失效。
 *
 * <p>库里没有的应用标识也缓存同样长的时间，免得有人拿乱编的应用标识反复打库。核对版本号时库不可用就抛异常，
 * 不拿缓存里的旧值顶上：那样库一出问题，已经停用的应用又能调了。
 */
public final class CredentialCache {

    /** 不存在的应用标识最多记这么多个，多了全部清掉重来，防止被乱编的标识撑爆内存。 */
    private static final int MAX_ENTRIES = 50_000;

    private final AccessCredentialReader reader;
    private final long checkIntervalNanos;
    private final LongSupplier nanoTime;
    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

    /**
     * @param reader 读应用和密钥的入口；网关没有主密钥来源时没有它，传 null，这时每次取都抛 {@link MasterKeyMissing}
     */
    public CredentialCache(AccessCredentialReader reader, Duration checkInterval) {
        this(reader, checkInterval, System::nanoTime);
    }

    CredentialCache(AccessCredentialReader reader, Duration checkInterval, LongSupplier nanoTime) {
        this.reader = reader;
        this.checkIntervalNanos = checkInterval.toNanos();
        this.nanoTime = nanoTime;
    }

    private record Entry(AccessCredential credential, long checkedAtNanos) {
    }

    /** 网关没有主密钥来源，解不开应用密钥。 */
    public static final class MasterKeyMissing extends RuntimeException {

        private static final long serialVersionUID = 1L;

        MasterKeyMissing() {
            super("开放接入网关没有主密钥来源", null, false, false);
        }
    }

    /** 能不能验签（有没有主密钥来源）。 */
    public boolean available() {
        return reader != null;
    }

    /**
     * 按应用标识取。没有这个应用为空。
     *
     * @throws MasterKeyMissing 网关没有主密钥来源
     */
    public Optional<AccessCredential> find(String appKey) {
        if (reader == null) {
            throw new MasterKeyMissing();
        }
        long now = nanoTime.getAsLong();
        Entry entry = entries.get(appKey);
        if (entry != null && now - entry.checkedAtNanos < checkIntervalNanos) {
            return Optional.ofNullable(entry.credential);
        }
        AccessCredential credential;
        if (entry == null || entry.credential == null) {
            credential = reader.find(appKey).orElse(null);
        } else {
            Optional<Long> version = reader.versionOf(appKey);
            if (version.isEmpty()) {
                credential = null;
            } else if (version.get() == entry.credential.version()) {
                credential = entry.credential;
            } else {
                credential = reader.find(appKey).orElse(null);
            }
        }
        if (entries.size() >= MAX_ENTRIES) {
            entries.clear();
        }
        entries.put(appKey, new Entry(credential, now));
        return Optional.ofNullable(credential);
    }

    /** 现在缓存了多少个应用标识（包括库里没有的）。 */
    public int size() {
        return entries.size();
    }

    /** 清掉全部缓存。 */
    public void clear() {
        entries.clear();
    }
}
