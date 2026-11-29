package com.sdp.audit;

import com.sdp.common.id.IdGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 单元测试用的替身：不连数据库的审计表、从固定值开始的标识、固定的时钟。
 */
final class AuditTestKit {

    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 东八区 2026-11-29 10:05:00.123456，写进审计行时截到毫秒。 */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T02:05:00.123456Z"), ZONE);

    private AuditTestKit() {
    }

    /** 记在内存里的审计表。可以安排接下来的几次追加失败。 */
    static final class MemoryStore<T> implements AuditStore<T> {

        final List<Stamped<T>> rows = Collections.synchronizedList(new ArrayList<>());
        final List<Integer> batchSizes = Collections.synchronizedList(new ArrayList<>());
        private final Deque<Failure> failures = new ArrayDeque<>();
        volatile int attempts;

        private record Failure(RuntimeException error, boolean writtenAnyway) {
        }

        /** 接下来的一次追加失败，什么都没有写进去。 */
        MemoryStore<T> failNext(RuntimeException error) {
            synchronized (failures) {
                failures.add(new Failure(error, false));
            }
            return this;
        }

        MemoryStore<T> failNext(int times) {
            for (int i = 0; i < times; i++) {
                failNext(new AuditStoreException(false, "CannotGetJdbcConnectionException"));
            }
            return this;
        }

        /** 接下来的一次追加其实写进去了，但是报了错（提交了却没有收到答复）。 */
        MemoryStore<T> writeButReportFailureNext() {
            synchronized (failures) {
                failures.add(new Failure(new AuditStoreException(false, "CommunicationsException"), true));
            }
            return this;
        }

        @Override
        public void append(List<Stamped<T>> batch) {
            attempts++;
            Failure failure;
            synchronized (failures) {
                failure = failures.poll();
            }
            if (failure != null && !failure.writtenAnyway()) {
                throw failure.error();
            }
            for (Stamped<T> stamped : batch) {
                long id = idOf(stamped.row());
                if (rows.stream().anyMatch(existing -> idOf(existing.row()) == id)) {
                    throw new AuditStoreException(true, "DuplicateKeyException");
                }
            }
            rows.addAll(batch);
            batchSizes.add(batch.size());
            if (failure != null) {
                throw failure.error();
            }
        }

        List<T> plainRows() {
            synchronized (rows) {
                return rows.stream().map(Stamped::row).toList();
            }
        }

        private static long idOf(Object row) {
            if (row instanceof AuditRow log) {
                return log.auditId();
            }
            if (row instanceof QueryAuditRow query) {
                return query.auditId();
            }
            return System.identityHashCode(row);
        }
    }

    /** 从 1000 开始递增的标识。可以安排接下来取标识失败。 */
    static final class Ids implements IdGenerator {

        private final AtomicLong next = new AtomicLong(1000);
        volatile boolean broken;

        @Override
        public long nextId() {
            if (broken) {
                throw new IllegalStateException("取不到标识");
            }
            return next.incrementAndGet();
        }
    }

    static <T> ChainedAppender<T> appender(Ids ids, ChainedAppender.Digester<T> digester, AuditStore<T> store) {
        return new ChainedAppender<>(ids::nextId, digester, store, Duration.ofMillis(200));
    }

    static AuditRow sampleLogRow(long auditId) {
        return new AuditRow(9001L, LocalDate.of(2026, 11, 29), auditId, auditId,
                LocalDateTime.of(2026, 11, 29, 10, 5, 0, 123_000_000), "SUCCESS", "PARAM_CHANGE", "PARAM_CHANGE",
                "USER", "PLATFORM", 7L, "", "OPS_LEAD", 0L, "DISCLOSURE_PARAM", "12", "调整披露门槛", "季度复核",
                "CR-1", "{\"k\":\"5\"}", "{\"k\":\"6\"}", null, null, "req-0123456789abcdef", "10.0.0.8", "sdp-biz-api");
    }

    static QueryAuditRow sampleQueryRow(long auditId) {
        return new QueryAuditRow(9001L, LocalDate.of(2026, 11, 29), auditId,
                LocalDateTime.of(2026, 11, 29, 10, 5, 0, 123_000_000), "SUCCESS", "DASHBOARD", false, "USER",
                "UPSTREAM", 501L, "", "ANALYST", 77L, "MV-12", 3, "REGION_SALES", "{\"view\":\"REGION_SALES\"}",
                120, 18, "{\"TOO_FEW\":18}", null, "", null, "req-0123456789abcdef", "10.0.0.8", "sdp-upstream-api");
    }
}
