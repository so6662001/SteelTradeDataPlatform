package com.sdp.app.gateway.pipeline;

import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.IpWhitelist;
import com.sdp.access.gateway.AccessCredential;
import com.sdp.access.gateway.AccessCredential.SigningKey;
import com.sdp.access.gateway.AccessCredentialReader;
import com.sdp.access.gateway.AccessSignature;
import com.sdp.app.gateway.persistence.biz.JdbcEnterpriseGateStore;
import com.sdp.app.gateway.redis.GatewayStore;
import com.sdp.app.gateway.redis.GatewayStoreException;
import com.sdp.common.params.EffectiveParam;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.SecretKey;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * 不连任何外部系统的替身，给过滤器和缓存的单元测试用：内存里的存储、读应用的入口、企业情况、平台参数、能拨的钟。
 */
final class GatewayFakes {

    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private GatewayFakes() {
    }

    /** 能拨的钟。 */
    static final class TestClock extends Clock {

        private volatile Instant now;

        TestClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** 数得出算了几次 HMAC 的密钥：HmacSHA256 每初始化一次取一次密钥的字节。 */
    static final class CountingKey implements SecretKey {

        private static final long serialVersionUID = 1L;

        private final transient SecretKey target;
        private final transient AtomicInteger uses = new AtomicInteger();

        CountingKey(String secret) {
            this.target = AccessSignature.keyOf(secret.getBytes(StandardCharsets.UTF_8));
        }

        int uses() {
            return uses.get();
        }

        @Override
        public String getAlgorithm() {
            return target.getAlgorithm();
        }

        @Override
        public String getFormat() {
            return target.getFormat();
        }

        @Override
        public byte[] getEncoded() {
            uses.incrementAndGet();
            return target.getEncoded();
        }
    }

    /** 读应用的入口的替身：应用放在内存里，数得出读了几次、核对了几次版本号。 */
    static final class FakeReader extends AccessCredentialReader {

        final Map<String, AccessCredential> apps = new ConcurrentHashMap<>();
        final AtomicInteger finds = new AtomicInteger();
        final AtomicInteger versionChecks = new AtomicInteger();
        volatile boolean down;

        FakeReader() {
            super(null, null, null, null);
        }

        void put(AccessCredential credential) {
            apps.put(credential.appKey(), credential);
        }

        @Override
        public Optional<AccessCredential> find(String appKey) {
            failIfDown();
            finds.incrementAndGet();
            return Optional.ofNullable(apps.get(appKey));
        }

        @Override
        public Optional<Long> versionOf(String appKey) {
            failIfDown();
            versionChecks.incrementAndGet();
            return Optional.ofNullable(apps.get(appKey)).map(AccessCredential::version);
        }

        private void failIfDown() {
            if (down) {
                throw new DataAccessResourceFailureException("业务库连不上（测试里假装的）");
            }
        }
    }

    static AccessCredential credential(long appId, String appKey, long enterpriseId, AccessEnv env,
            AccessAppStatus status, long version, List<String> whitelist, List<SigningKey> keys) {
        return new AccessCredential(appId, appKey, enterpriseId, env, "ERP-NC", status, version,
                whitelist != null, IpWhitelist.parse(whitelist == null ? List.of() : whitelist), keys);
    }

    static SigningKey key(long secretId, SecretKey key, LocalDateTime validUntil) {
        return new SigningKey(secretId, key, validUntil);
    }

    /** 企业状态和配额的替身。 */
    static final class FakeEnterprises extends JdbcEnterpriseGateStore {

        final Map<Long, String> status = new ConcurrentHashMap<>();
        final Map<Long, QuotaOverride> quota = new ConcurrentHashMap<>();
        final AtomicInteger reads = new AtomicInteger();
        volatile boolean down;

        FakeEnterprises() {
            super(null);
        }

        @Override
        public Optional<String> statusOf(long enterpriseId) {
            if (down) {
                throw new DataAccessResourceFailureException("业务库连不上（测试里假装的）");
            }
            reads.incrementAndGet();
            return Optional.ofNullable(status.get(enterpriseId));
        }

        @Override
        public Optional<QuotaOverride> quotaOf(long enterpriseId) {
            return Optional.ofNullable(quota.get(enterpriseId));
        }
    }

    /** 平台参数的替身：四个接入参数，值可以改。 */
    static final class FakeParams implements ParamReader {

        private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 1, 10, 0);
        private final Map<String, EffectiveParam> values = new HashMap<>();

        FakeParams() {
            set(PlatformParams.INGEST_TIMESTAMP_TOLERANCE_MINUTES, "5");
            set(PlatformParams.INGEST_BATCH_MAX_ROWS, "1000");
            set(PlatformParams.INGEST_BATCH_MAX_MEGABYTES, "5");
            set(PlatformParams.INGEST_RATE_LIMIT_PER_SECOND, "20");
        }

        void set(ParamDefinition definition, String value) {
            values.put(definition.code(), new EffectiveParam(definition, value, 1, AT, false));
        }

        @Override
        public ParamSnapshot snapshot() {
            return new ParamSnapshot(Map.copyOf(values), Map.of(), AT);
        }

        @Override
        public ParamSnapshot fresh() {
            return snapshot();
        }
    }

    /** 内存里的存储。过期按测试的钟算；令牌桶和 Redis 里的脚本是同一个算法。 */
    static final class MemoryStore implements GatewayStore {

        private record Entry(String value, long expiresAtMillis) {
        }

        private final Clock clock;
        private final Map<String, Entry> entries = new ConcurrentHashMap<>();
        private final Map<String, double[]> buckets = new ConcurrentHashMap<>();
        final Map<String, Duration> ttls = new ConcurrentHashMap<>();
        final List<String> operations = new CopyOnWriteArrayList<>();
        volatile boolean down;

        MemoryStore(Clock clock) {
            this.clock = clock;
        }

        private void touch(String operation, String key) {
            if (down) {
                throw new GatewayStoreException("Redis 连不上（测试里假装的）", null);
            }
            operations.add(operation + " " + key);
        }

        private Entry live(String key) {
            Entry entry = entries.get(key);
            if (entry != null && entry.expiresAtMillis <= clock.millis()) {
                entries.remove(key);
                return null;
            }
            return entry;
        }

        List<String> keys() {
            List<String> keys = new ArrayList<>();
            entries.keySet().forEach(key -> {
                if (live(key) != null) {
                    keys.add(key);
                }
            });
            keys.addAll(buckets.keySet());
            return keys;
        }

        @Override
        public synchronized boolean putIfAbsent(String key, String value, Duration ttl) {
            touch("putIfAbsent", key);
            if (live(key) != null) {
                return false;
            }
            put0(key, value, ttl);
            return true;
        }

        @Override
        public synchronized void put(String key, String value, Duration ttl) {
            touch("put", key);
            put0(key, value, ttl);
        }

        private void put0(String key, String value, Duration ttl) {
            entries.put(key, new Entry(value, clock.millis() + ttl.toMillis()));
            ttls.put(key, ttl);
        }

        @Override
        public synchronized Optional<String> get(String key) {
            touch("get", key);
            return Optional.ofNullable(live(key)).map(Entry::value);
        }

        @Override
        public synchronized void delete(String key) {
            touch("delete", key);
            entries.remove(key);
        }

        @Override
        public synchronized RateDecision takeToken(String key, int ratePerMinute, int capacity) {
            touch("takeToken", key);
            long now = clock.millis();
            double perMillis = ratePerMinute / 60_000.0;
            double[] bucket = buckets.computeIfAbsent(key, k -> new double[] {capacity, now});
            bucket[0] = Math.min(capacity, bucket[0] + (now - bucket[1]) * perMillis);
            bucket[1] = now;
            if (bucket[0] >= 1) {
                bucket[0] -= 1;
                return new RateDecision(true, 0);
            }
            return new RateDecision(false, (long) Math.ceil((1 - bucket[0]) / perMillis));
        }
    }

    /** 把交出来的调用记录收在清单里。 */
    static final class ListCallLog implements CallLogSink {

        final List<AccessCallRecord> records = new CopyOnWriteArrayList<>();
        volatile boolean broken;

        @Override
        public void accept(AccessCallRecord record) {
            if (broken) {
                throw new IllegalStateException("调用记录交不出去（测试里假装的）");
            }
            records.add(record);
        }
    }
}
