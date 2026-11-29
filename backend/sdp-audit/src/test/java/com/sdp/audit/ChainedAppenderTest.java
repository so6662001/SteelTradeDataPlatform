package com.sdp.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.audit.AuditTestKit.Ids;
import com.sdp.audit.AuditTestKit.MemoryStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ChainedAppenderTest {

    private final Ids ids = new Ids();
    private final MemoryStore<AuditRow> store = new MemoryStore<>();
    private final ChainedAppender<AuditRow> appender = AuditTestKit.appender(ids, AuditDigest::of, store);

    @Test
    void 一行接一行_序号从1连续_每行记着上一行的摘要_摘要都对得上() {
        appender.append(List.of(AuditTestKit.sampleLogRow(1)));
        appender.append(List.of(AuditTestKit.sampleLogRow(2), AuditTestKit.sampleLogRow(3)));
        appender.append(List.of(AuditTestKit.sampleLogRow(4)));

        List<ChainStamp> stamps = store.rows.stream().map(Stamped::stamp).toList();
        assertThat(stamps).extracting(ChainStamp::chainSeq).containsExactly(1L, 2L, 3L, 4L);
        assertThat(stamps).extracting(ChainStamp::chainId).containsOnly(stamps.get(0).chainId());
        assertThat(stamps.get(0).prevDigest()).isEqualTo(AuditDigest.GENESIS);
        assertThat(AuditDigest.firstBreak(stamps)).isEmpty();
        assertThat(store.rows).allMatch(AuditDigest::matchesLog);
        assertThat(store.batchSizes).containsExactly(1, 2, 1);
    }

    @Test
    void 写失败以后另起一条链_库里的每条链都是连续的() {
        appender.append(List.of(AuditTestKit.sampleLogRow(1)));
        appender.append(List.of(AuditTestKit.sampleLogRow(2)));
        store.failNext(1);

        assertThatThrownBy(() -> appender.append(List.of(AuditTestKit.sampleLogRow(3))))
                .isInstanceOf(AuditStoreException.class);
        appender.append(List.of(AuditTestKit.sampleLogRow(4)));
        appender.append(List.of(AuditTestKit.sampleLogRow(5)));

        Map<Long, List<ChainStamp>> chains = store.rows.stream().map(Stamped::stamp)
                .collect(Collectors.groupingBy(ChainStamp::chainId));
        assertThat(chains).hasSize(2);
        for (List<ChainStamp> chain : chains.values()) {
            assertThat(chain).extracting(ChainStamp::chainSeq).containsExactly(1L, 2L);
            assertThat(AuditDigest.firstBreak(chain)).isEmpty();
        }
    }

    @Test
    void 不知道写没写进去的那一次也算失败_下一行不接在它后面() {
        appender.append(List.of(AuditTestKit.sampleLogRow(1)));
        store.writeButReportFailureNext();

        assertThatThrownBy(() -> appender.append(List.of(AuditTestKit.sampleLogRow(2))))
                .isInstanceOf(AuditStoreException.class);
        appender.append(List.of(AuditTestKit.sampleLogRow(3)));

        // 第 2 行其实在库里（接在第一条链上），第 3 行开了新链：两条链各自连续，没有分叉
        List<ChainStamp> stamps = store.rows.stream().map(Stamped::stamp).toList();
        assertThat(stamps.get(1).chainId()).isEqualTo(stamps.get(0).chainId());
        assertThat(stamps.get(1).chainSeq()).isEqualTo(2L);
        assertThat(stamps.get(2).chainId()).isNotEqualTo(stamps.get(0).chainId());
        assertThat(stamps.get(2).chainSeq()).isEqualTo(1L);
        assertThat(stamps.get(2).prevDigest()).isEqualTo(AuditDigest.GENESIS);
    }

    @Test
    void 一批要么整批进去要么都不进去() {
        store.failNext(1);
        List<AuditRow> batch = List.of(AuditTestKit.sampleLogRow(1), AuditTestKit.sampleLogRow(2));

        assertThatThrownBy(() -> appender.append(batch)).isInstanceOf(AuditStoreException.class);

        assertThat(store.rows).isEmpty();
    }

    @Test
    void 空的一批什么都不做_超过一千行不收() {
        appender.append(List.of());
        assertThat(store.attempts).isZero();

        List<AuditRow> tooMany = new ArrayList<>();
        for (int i = 0; i <= AuditStore.MAX_ROWS; i++) {
            tooMany.add(AuditTestKit.sampleLogRow(i));
        }
        assertThatThrownBy(() -> appender.append(tooMany)).isInstanceOf(IllegalArgumentException.class);
        assertThat(store.attempts).isZero();
    }

    @Test
    void 等锁超时按写入失败处理_不一直等() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AuditStore<AuditRow> slow = rows -> {
            inside.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        ChainedAppender<AuditRow> slowAppender = new ChainedAppender<>(ids::nextId, AuditDigest::of, slow,
                Duration.ofMillis(50));
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> slowAppender.append(List.of(AuditTestKit.sampleLogRow(1))));
            assertThat(inside.await(2, TimeUnit.SECONDS)).isTrue();

            long started = System.nanoTime();
            assertThatThrownBy(() -> slowAppender.append(List.of(AuditTestKit.sampleLogRow(2))))
                    .isInstanceOf(AuditStoreException.class).hasMessageContaining("超时");
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void 多个线程同时写_链不分叉() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                long id = i;
                futures.add(executor.submit(() -> appender.append(List.of(AuditTestKit.sampleLogRow(id)))));
            }
            for (java.util.concurrent.Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        List<ChainStamp> stamps = store.rows.stream().map(Stamped::stamp).toList();
        assertThat(stamps).hasSize(200);
        assertThat(AuditDigest.firstBreak(stamps)).isEmpty();
        assertThat(stamps.get(199).chainSeq()).isEqualTo(200L);
    }

    @Test
    void 取不到链标识_这一次失败_下一次照常() {
        ids.broken = true;
        assertThatThrownBy(() -> appender.append(List.of(AuditTestKit.sampleLogRow(1))))
                .isInstanceOf(IllegalStateException.class);

        ids.broken = false;
        appender.append(List.of(AuditTestKit.sampleLogRow(2)));
        assertThat(store.rows).hasSize(1);
        assertThat(store.rows.get(0).stamp().chainSeq()).isEqualTo(1L);
    }
}
