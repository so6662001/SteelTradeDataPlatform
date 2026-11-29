package com.sdp.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.audit.AuditTestKit.Ids;
import com.sdp.audit.AuditTestKit.MemoryStore;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.QueryAuditEntry;
import com.sdp.common.audit.QueryChannel;
import com.sdp.common.audit.QueryConditions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * 查询审计的攒批、失败时的行为、停机。审计表用内存里的替身。
 * 不启动后台线程的测试直接调用 flush()，结果是确定的；按时间、按条数自动刷写的两个测试才启动后台线程。
 */
@ExtendWith(OutputCaptureExtension.class)
class BufferedQueryAuditRecorderTest {

    private final Ids ids = new Ids();
    private final MemoryStore<QueryAuditRow> store = new MemoryStore<>();
    private BufferedQueryAuditRecorder recorder;

    @BeforeEach
    void login() {
        RequestContext.setRequestId("req-0123456789abcdef");
        RequestContext.setCurrentUser(new CurrentUser(501L, 9001L, PortalSide.UPSTREAM, Set.of("ANALYST")));
        recorder = recorder(20, 5, Duration.ofHours(1));
    }

    @AfterEach
    void clear() {
        recorder.stop();
        RequestContext.clear();
    }

    private BufferedQueryAuditRecorder recorder(int capacity, int batchSize, Duration flushInterval) {
        return new BufferedQueryAuditRecorder(ids, AuditTestKit.appender(ids, AuditDigest::of, store),
                AuditTestKit.CLOCK, "sdp-upstream-api", capacity, batchSize, flushInterval);
    }

    private static QueryAuditEntry.Builder entry(QueryChannel channel) {
        return QueryAuditEntry.builder(channel, QueryConditions.builder().view("REGION_SALES")
                .metrics(List.of("SALES_VOLUME")).dimensions(List.of("REGION")).granularity("MONTH")
                .dateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30))
                .filter("REGION", List.of("EAST")).build()).cells(120, 18);
    }

    // ---------------------------------------------------------------- 记了什么

    @Test
    void 一次查询记一行_条件和单元格计数都在_没有任何结果() {
        recorder.record(entry(QueryChannel.MULTIDIM_QUERY).buyer(77L).memberVersion("MV-12").paramVersion(3)
                .maskedBreakdown(Map.of("TOO_FEW_ENTERPRISES", 15, "DOMINANCE", 3)).build());
        recorder.flush();

        QueryAuditRow row = store.plainRows().get(0);
        assertThat(row.enterpriseId()).as("查询方的企业").isEqualTo(9001L);
        assertThat(row.auditDate()).isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(row.occurredAt()).isEqualTo(LocalDateTime.of(2026, 11, 29, 10, 5, 0, 123_000_000));
        assertThat(row.outcome()).isEqualTo("SUCCESS");
        assertThat(row.channel()).isEqualTo("MULTIDIM_QUERY");
        assertThat(row.includesPrice()).isFalse();
        assertThat(row.actorType()).isEqualTo("USER");
        assertThat(row.actorSide()).isEqualTo("UPSTREAM");
        assertThat(row.actorUserId()).isEqualTo(501L);
        assertThat(row.actorRoles()).isEqualTo("ANALYST");
        assertThat(row.buyerId()).isEqualTo(77L);
        assertThat(row.memberVersion()).isEqualTo("MV-12");
        assertThat(row.paramVersion()).isEqualTo(3);
        assertThat(row.viewCode()).isEqualTo("REGION_SALES");
        assertThat(row.conditions()).isEqualTo("{\"view\":\"REGION_SALES\",\"metrics\":[\"SALES_VOLUME\"],"
                + "\"dimensions\":[\"REGION\"],\"granularity\":\"MONTH\",\"dateFrom\":\"2026-09-01\","
                + "\"dateTo\":\"2026-11-30\",\"filters\":{\"REGION\":[\"EAST\"]}}");
        assertThat(row.hitCells()).isEqualTo(120);
        assertThat(row.maskedCells()).isEqualTo(18);
        assertThat(row.maskedBreakdown()).isEqualTo("{\"DOMINANCE\":3,\"TOO_FEW_ENTERPRISES\":15}");
        assertThat(row.exportRows()).isNull();
        assertThat(row.errorCode()).isNull();
        assertThat(row.requestId()).isEqualTo("req-0123456789abcdef");
        assertThat(row.appName()).isEqualTo("sdp-upstream-api");
        assertThat(store.rows).allMatch(AuditDigest::matchesQuery);
    }

    /** 查询审计行里只有标识、编码、整数、是否、时间：没有小数，没有放结果的地方。 */
    @Test
    void 查询审计行的各项里没有小数类型() {
        for (RecordComponent component : QueryAuditRow.class.getRecordComponents()) {
            assertThat(component.getType()).as(component.getName())
                    .isIn(long.class, int.class, boolean.class, Integer.class, String.class, LocalDate.class,
                            LocalDateTime.class)
                    .isNotIn(BigDecimal.class, double.class, float.class, Object.class);
        }
    }

    @Test
    void 含价格的查询单独标出来() {
        recorder.record(entry(QueryChannel.DASHBOARD).includesPrice(true).build());
        recorder.record(entry(QueryChannel.DASHBOARD).build());
        recorder.flush();

        assertThat(store.plainRows()).extracting(QueryAuditRow::includesPrice).containsExactly(true, false);
    }

    @Test
    void 被拒绝的查询也留痕_记错误码() {
        recorder.record(entry(QueryChannel.OPEN_API).rejected(CommonErrorCode.TOO_MANY_REQUESTS).build());
        recorder.flush();

        assertThat(store.plainRows().get(0).outcome()).isEqualTo("FAILURE");
        assertThat(store.plainRows().get(0).errorCode()).isEqualTo(4001);
    }

    @Test
    void 没有登录也没有指定操作主体_按未登录报错_不进缓冲() {
        RequestContext.setCurrentUser(null);

        assertThatThrownBy(() -> recorder.record(entry(QueryChannel.DASHBOARD).build()))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
        assertThat(recorder.backlog()).isZero();
    }

    @Test
    void 定时发送指定替哪家企业执行_记在那家企业名下_当场写() {
        RequestContext.setCurrentUser(null);

        recorder.record(entry(QueryChannel.SCHEDULED_DELIVERY)
                .actor(AuditActor.systemOnBehalfOf(9002L, "scheduled-delivery")).export("SD-1", 40).build());

        QueryAuditRow row = store.plainRows().get(0);
        assertThat(row.enterpriseId()).isEqualTo(9002L);
        assertThat(row.actorType()).isEqualTo("SYSTEM");
        assertThat(row.actorName()).isEqualTo("scheduled-delivery");
        assertThat(row.exportNo()).isEqualTo("SD-1");
        assertThat(row.exportRows()).isEqualTo(40);
    }

    // ---------------------------------------------------------------- 攒批

    @Test
    void 先进缓冲_刷写时一批一次写进去() {
        for (int i = 0; i < 4; i++) {
            recorder.record(entry(QueryChannel.DASHBOARD).build());
        }
        assertThat(store.rows).as("还没有刷写").isEmpty();
        assertThat(recorder.backlog()).isEqualTo(4);

        assertThat(recorder.flush()).isTrue();

        assertThat(store.batchSizes).containsExactly(4);
        assertThat(recorder.backlog()).isZero();
        assertThat(AuditDigest.firstBreak(store.rows.stream().map(Stamped::stamp).toList())).isEmpty();
    }

    @Test
    void 多于一批的分成几批_每批不超过配置的行数() {
        for (int i = 0; i < 12; i++) {
            recorder.record(entry(QueryChannel.DASHBOARD).build());
        }

        recorder.flush();

        assertThat(store.batchSizes).containsExactly(5, 5, 2);
        assertThat(store.rows).hasSize(12);
    }

    @Test
    void 攒够一批_后台线程不等时间到就写() throws Exception {
        recorder.start();
        for (int i = 0; i < 5; i++) {
            recorder.record(entry(QueryChannel.DASHBOARD).build());
        }

        awaitRows(5);
        assertThat(store.batchSizes).containsExactly(5);
    }

    @Test
    void 没攒够一批_到了时间也写() throws Exception {
        recorder = recorder(20, 5, Duration.ofMillis(50));
        recorder.start();
        recorder.record(entry(QueryChannel.DASHBOARD).build());

        awaitRows(1);
    }

    // ---------------------------------------------------------------- 写不进去

    @Test
    void 缓冲满了_查询不放行_报查询留痕不可用(CapturedOutput output) {
        recorder = recorder(3, 5, Duration.ofHours(1));
        for (int i = 0; i < 3; i++) {
            recorder.record(entry(QueryChannel.DASHBOARD).build());
        }

        assertThatThrownBy(() -> recorder.record(entry(QueryChannel.DASHBOARD).build()))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(AuditErrorCode.QUERY_AUDIT_UNAVAILABLE));

        assertThat(recorder.backlog()).isEqualTo(3);
        assertThat(output.getAll()).contains("缓冲满了").doesNotContain("REGION_SALES");

        // 腾出地方以后又可以了
        recorder.flush();
        recorder.record(entry(QueryChannel.DASHBOARD).build());
        assertThat(recorder.backlog()).isEqualTo(1);
    }

    @Test
    void 一批写失败_原样留着_下次再写_不丢(CapturedOutput output) {
        for (int i = 0; i < 3; i++) {
            recorder.record(entry(QueryChannel.DASHBOARD).build());
        }
        store.failNext(1);

        assertThat(recorder.flush()).isFalse();
        assertThat(store.rows).isEmpty();
        assertThat(recorder.backlog()).isEqualTo(3);
        assertThat(output.getAll()).contains("3 条没有写进去").doesNotContain("REGION_SALES");

        assertThat(recorder.flush()).isTrue();
        assertThat(store.rows).hasSize(3);
        assertThat(recorder.backlog()).isZero();
    }

    @Test
    void 上一次其实写进去了只是报了错_重写时跳过已经在的_不重复也不卡住() {
        for (int i = 0; i < 3; i++) {
            recorder.record(entry(QueryChannel.DASHBOARD).build());
        }
        store.writeButReportFailureNext();
        assertThat(recorder.flush()).isFalse();
        assertThat(store.rows).hasSize(3);

        recorder.record(entry(QueryChannel.DASHBOARD).build());
        assertThat(recorder.flush()).isTrue();

        assertThat(store.rows).hasSize(4);
        assertThat(store.plainRows()).extracting(QueryAuditRow::auditId).doesNotHaveDuplicates();
        assertThat(recorder.backlog()).isZero();
    }

    @Test
    void 重写时又失败_继续留着_直到写进去() {
        for (int i = 0; i < 3; i++) {
            recorder.record(entry(QueryChannel.DASHBOARD).build());
        }
        store.failNext(1);
        assertThat(recorder.flush()).isFalse();

        // 重写时一行一行来，接连两轮又在第一行上失败
        store.failNext(new AuditStoreException(false, "x"));
        store.failNext(new AuditStoreException(false, "x"));
        assertThat(recorder.flush()).isFalse();
        assertThat(recorder.backlog()).isEqualTo(3);

        assertThat(recorder.flush()).isFalse();
        assertThat(recorder.flush()).isTrue();
        assertThat(store.rows).hasSize(3);
    }

    // ---------------------------------------------------------------- 当场写

    @Test
    void 导出的结果离开平台_不进缓冲_当场写() {
        recorder.record(entry(QueryChannel.EXPORT).includesPrice(true).export("EXP-20261129-01", 102).build());

        assertThat(store.rows).hasSize(1);
        assertThat(recorder.backlog()).isZero();
        QueryAuditRow row = store.plainRows().get(0);
        assertThat(row.channel()).isEqualTo("EXPORT");
        assertThat(row.includesPrice()).isTrue();
        assertThat(row.exportNo()).isEqualTo("EXP-20261129-01");
        assertThat(row.exportRows()).isEqualTo(102);
    }

    @Test
    void 当场写写不进去_报查询留痕不可用_导出不能继续(CapturedOutput output) {
        store.failNext(1);

        assertThatThrownBy(() -> recorder.record(entry(QueryChannel.EXPORT).export("EXP-1", 10).build()))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(AuditErrorCode.QUERY_AUDIT_UNAVAILABLE));
        store.failNext(1);
        assertThatThrownBy(() -> recorder.recordNow(entry(QueryChannel.DASHBOARD).build()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode().code()).isEqualTo(5402));

        assertThat(store.rows).isEmpty();
        assertThat(output.getAll()).doesNotContain("REGION_SALES").doesNotContain("EXP-1");
    }

    @Test
    void 取不到行标识_查询不放行() {
        ids.broken = true;

        assertThatThrownBy(() -> recorder.record(entry(QueryChannel.DASHBOARD).build()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode().code()).isEqualTo(5402));
        assertThat(recorder.backlog()).isZero();
    }

    // ---------------------------------------------------------------- 停机

    @Test
    void 停机时把缓冲写完_停了以后再来的当场写() {
        recorder.start();
        for (int i = 0; i < 3; i++) {
            recorder.record(entry(QueryChannel.DASHBOARD).build());
        }

        recorder.stop();

        assertThat(store.rows).hasSize(3);
        assertThat(recorder.isRunning()).isFalse();

        recorder.record(entry(QueryChannel.DASHBOARD).build());
        assertThat(store.rows).as("停了以后不再进缓冲").hasSize(4);
        assertThat(recorder.backlog()).isZero();
    }

    @Test
    void 停机时审计库一直写不进去_剩下的条数打进错误日志(CapturedOutput output) {
        recorder.start();
        for (int i = 0; i < 3; i++) {
            recorder.record(entry(QueryChannel.DASHBOARD).build());
        }
        store.failNext(50);

        recorder.stop();

        assertThat(store.rows).isEmpty();
        assertThat(output.getAll()).contains("停机时还有 3 条查询审计没有写进审计库");
    }

    @Test
    void 缓冲的配置不对_建不出来() {
        assertThatThrownBy(() -> recorder(0, 5, Duration.ofSeconds(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> recorder(10, 0, Duration.ofSeconds(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> recorder(10, 1001, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> recorder(10, 5, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    private void awaitRows(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (store.rows.size() < expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertThat(store.rows).hasSize(expected);
    }
}
