package com.sdp.app.gateway.pipeline;

import com.sdp.app.gateway.persistence.biz.JdbcEnterpriseGateStore;
import com.sdp.app.gateway.persistence.biz.JdbcEnterpriseGateStore.QuotaOverride;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 受理时要看的企业情况：下游板块状态、现在生效的限流配额。每家企业在本地缓存一小段时间（默认 5 秒），
 * 所以暂停、恢复、改配额最迟过这么久生效。
 *
 * <p>配额的生效值：运营单独给这家企业定了的用定的值，没定的用平台参数（限流是“每家企业每秒”乘 60）。
 * 和 sdp-enterprise 的 IngestQuota 是同一个算法。
 */
public final class EnterpriseGate {

    private static final int SECONDS_PER_MINUTE = 60;
    private static final int MAX_ENTRIES = 100_000;

    private final JdbcEnterpriseGateStore store;
    private final ParamReader params;
    private final long ttlNanos;
    private final LongSupplier nanoTime;
    private final ConcurrentHashMap<Long, Entry> entries = new ConcurrentHashMap<>();

    public EnterpriseGate(JdbcEnterpriseGateStore store, ParamReader params, Duration ttl) {
        this(store, params, ttl, System::nanoTime);
    }

    EnterpriseGate(JdbcEnterpriseGateStore store, ParamReader params, Duration ttl, LongSupplier nanoTime) {
        this.store = store;
        this.params = params;
        this.ttlNanos = ttl.toNanos();
        this.nanoTime = nanoTime;
    }

    private record Entry(String status, QuotaOverride quota, long loadedAtNanos) {
    }

    /**
     * 一家企业此刻的情况。
     *
     * @param status        板块状态；库里没有这家企业的行是 null
     * @param ratePerMinute 每分钟调用上限，现在生效的值
     * @param batchMaxRows  单批最大行数，现在生效的值
     */
    public record State(String status, int ratePerMinute, int batchMaxRows) {

        /** 收数据的接口能不能用：入驻中、正常可以；已暂停、退出冷静期、已退出、没有状态都不行（04 状态机 SM-04）。 */
        public boolean acceptsData() {
            return "ONBOARDING".equals(status) || "NORMAL".equals(status);
        }

        /** 不收数据的接口（查询、连通性检查）能不能用：已退出、没有状态不行，别的都可以。 */
        public boolean acceptsQueries() {
            return status != null && !"EXITED".equals(status);
        }

        public boolean exited() {
            return "EXITING".equals(status) || "EXITED".equals(status);
        }
    }

    public State of(long enterpriseId) {
        long now = nanoTime.getAsLong();
        Entry entry = entries.get(enterpriseId);
        if (entry == null || now - entry.loadedAtNanos >= ttlNanos) {
            entry = new Entry(store.statusOf(enterpriseId).orElse(null), store.quotaOf(enterpriseId).orElse(null), now);
            if (entries.size() >= MAX_ENTRIES) {
                entries.clear();
            }
            entries.put(enterpriseId, entry);
        }
        ParamSnapshot snapshot = params.snapshot();
        QuotaOverride quota = entry.quota;
        int rate = quota != null && quota.ratePerMinute() != null ? quota.ratePerMinute()
                : snapshot.intValue(PlatformParams.INGEST_RATE_LIMIT_PER_SECOND) * SECONDS_PER_MINUTE;
        int rows = quota != null && quota.batchMaxRows() != null ? quota.batchMaxRows()
                : snapshot.intValue(PlatformParams.INGEST_BATCH_MAX_ROWS);
        return new State(entry.status, rate, rows);
    }

    /** 清掉全部缓存。 */
    public void clear() {
        entries.clear();
    }
}
