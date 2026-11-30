package com.sdp.enterprise.ops.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.ops.EnterpriseOpsItDb;
import com.sdp.enterprise.ops.IngestQuotaDefaults;
import com.sdp.enterprise.ops.IngestQuotaReader;
import com.sdp.enterprise.ops.StatusChange;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Operator;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * 性能自检：运营侧新加的两条查询（按企业读限流配额、一家企业的状态变更记录）的执行计划（实际执行，取实际扫描行数）和耗时。
 * 对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行。
 * 计划和耗时写到 target/enterprise-ops-perf-report.txt，写汇报时引用。
 *
 * <p>数据在 it_entops_perf_ 开头的临时表里，合起来 1.4 万行（共用环境一条测试最多写 2 万行）：
 * 限流配额 {@value #QUOTA_ROWS} 行（企业标识从 9560000 起连着排，隔一家的每分钟上限为空）；
 * 状态变更事件 {@value #EVENT_ENTERPRISES} 家企业每家 {@value #EVENTS_EACH} 条，
 * 另有一家（{@value #BUSY}）反复暂停恢复，有 {@value #BUSY_EVENTS} 条。
 * 一条语句最多写 {@value #LOAD_BATCH} 行，在一个连接上顺序写；跑完删表。
 * 其余的查询（企业档案、板块状态、购买主体、归并关系）都是 T-M1-07 已有的语句，计划在 EnterpriseQueryPlanIT 里看过。
 */
@SdpIntegrationTest
class EnterpriseOpsQueryPlanIT {

    static final int LOAD_BATCH = 500;
    static final int QUOTA_ROWS = 5000;
    static final int EVENT_ENTERPRISES = 2000;
    static final int EVENTS_EACH = 4;
    static final long BUSY = 9_565_000L;
    static final int BUSY_EVENTS = 1000;

    private static final long FIRST_ID = 9_560_000L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_entops_perf_num");
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 1, 8, 0);
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final List<String> REPORT = new ArrayList<>();

    private static EnterpriseOpsItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcIngestQuotaStore quotas;
    private static JdbcStatusChangeStore changes;

    @BeforeAll
    static void loadData() {
        db = EnterpriseOpsItDb.create("it_entops_perf_");
        app = db.app();
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        EnterpriseOpsTables t = db.opsTables();
        quotas = new JdbcIngestQuotaStore(app, t);
        changes = new JdbcStatusChangeStore(app, t);

        long started = System.nanoTime();
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));
            for (int from = 0; from < QUOTA_ROWS; from += LOAD_BATCH) {
                admin.update("INSERT INTO " + t.quota() + " (enterprise_id, rate_per_minute, batch_max_rows, "
                        + "quota_version, created_at, updated_at) SELECT " + FIRST_ID + " + " + from + " + n, "
                        + "IF(n % 2 = 0, NULL, 600 + n), 500 + n, 1 + n % 7, ?, ? FROM " + NUMBERS, BASE, BASE);
            }
            // 每家四条：准入、首次有效报送、运营暂停、运营恢复。一次写 500 家里的同一个版本号
            for (int from = 0; from < EVENT_ENTERPRISES; from += LOAD_BATCH) {
                for (int version = 1; version <= EVENTS_EACH; version++) {
                    admin.update(eventInsert(t.event()) + "SELECT " + FIRST_ID + " + " + from + " + n, " + version
                            + ", 7000000000 + (" + from + " + n) * 10 + " + version + ", "
                            + "ELT(" + version + ", 'ADMIT', 'FIRST_VALID_REPORT', 'PAUSE', 'RESUME'), "
                            + "ELT(" + version + ", NULL, 'ONBOARDING', 'NORMAL', 'PAUSED'), "
                            + "ELT(" + version + ", 'ONBOARDING', 'NORMAL', 'PAUSED', 'NORMAL'), "
                            + "ELT(" + version + ", 'OPERATOR', 'SYSTEM', 'OPERATOR', 'OPERATOR'), "
                            + "IF(" + version + " = 2, NULL, 9100031), IF(" + version
                            + " >= 3, '性能自检造的依据', NULL), DATE_ADD(?, INTERVAL " + version
                            + " DAY), 1, 1, ? FROM " + NUMBERS, BASE, BASE);
                }
            }
            for (int from = 0; from < BUSY_EVENTS; from += LOAD_BATCH) {
                admin.update(eventInsert(t.event()) + "SELECT " + BUSY + ", " + from + " + n + 1, 8000000000 + "
                        + from + " + n, IF(n % 2 = 0, 'PAUSE', 'RESUME'), IF(n % 2 = 0, 'NORMAL', 'PAUSED'), "
                        + "IF(n % 2 = 0, 'PAUSED', 'NORMAL'), 'OPERATOR', 9100031, '性能自检造的依据', "
                        + "DATE_ADD(?, INTERVAL " + from + " + n MINUTE), 1, 1, ? FROM " + NUMBERS, BASE, BASE);
            }
            return null;
        });
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        db.admin().execute("ANALYZE TABLE " + t.quota());
        db.admin().execute("ANALYZE TABLE " + t.event());
        report("造数据：限流配额 %d 行，状态变更事件 %d 行；一条语句最多 %d 行，单连接顺序写；共 %d 毫秒",
                count(t.quota()), count(t.event()), LOAD_BATCH, loadMillis);
        assertThat(count(t.quota())).isEqualTo(QUOTA_ROWS);
        assertThat(count(t.event())).isEqualTo((long) EVENT_ENTERPRISES * EVENTS_EACH + BUSY_EVENTS);
    }

    private static String eventInsert(String table) {
        return "INSERT INTO " + table + " (enterprise_id, status_version, event_id, transition, from_status, "
                + "to_status, actor_type, actor_user_id, reason, occurred_at, dispatch_state, dispatch_attempts, "
                + "dispatched_at) ";
    }

    @AfterAll
    static void dropTablesAndWriteReport() {
        if (db != null) {
            db.admin().execute("DROP TABLE IF EXISTS " + NUMBERS);
            db.close();
        }
        try {
            Path target = Path.of("target");
            Files.createDirectories(target);
            Files.write(target.resolve("enterprise-ops-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[运营侧性能自检] " + line);
    }

    /** 看一条查询的计划：没有全表扫描、用的是指定的扫描方式、扫描行数在给的上限内、耗时在上限内。 */
    private static Plan check(String name, String access, long maxScanned, String sql, Object... args) {
        Plan plan = guard.analyze(sql, args);
        long[] nanos = new long[9];
        int returned = 0;
        for (int i = 0; i < nanos.length; i++) {
            long started = System.nanoTime();
            returned = app.queryForList(sql, args).size();
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        double median = nanos[nanos.length / 2] / 1_000_000.0;
        double slowest = nanos[nanos.length - 1] / 1_000_000.0;
        List<String> scans = plan.operators().stream().filter(Operator::isScan)
                .map(operator -> operator.name() + "(" + operator.accessObject() + ")").toList();
        report("%s：%s；扫描 %d 行（预算 %d）；返回 %d 行；耗时中位数 %.1f 毫秒，9 次里最慢 %.1f 毫秒", name,
                String.join(" + ", scans), plan.scannedRows(), SCAN_BUDGET, returned, median, slowest);
        report("    语句：%s", sql);

        plan.assertOk(SCAN_BUDGET);
        assertThat(plan.hasFullScan()).as(name + "：不能有全表扫描").isFalse();
        assertThat(plan.operators()).as(name + "：扫描方式")
                .anySatisfy(operator -> assertThat(operator.name()).endsWith(access));
        assertThat(plan.scannedRows()).as(name + "：扫描行数").isLessThanOrEqualTo(maxScanned);
        assertThat(median).as(name + "：耗时中位数（毫秒）").isLessThan(SQL_MILLIS);
        return plan;
    }

    /** 量一个入口整体的耗时：跑 200 次，取中位数和 P95。 */
    private static <T> T timed(String name, Supplier<T> call) {
        long[] nanos = new long[200];
        T result = null;
        for (int i = 0; i < nanos.length; i++) {
            long started = System.nanoTime();
            result = call.get();
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        double p95 = nanos[(int) Math.ceil(nanos.length * 0.95) - 1] / 1_000_000.0;
        report("%s：200 次，中位数 %.2f 毫秒，P95 %.2f 毫秒", name, nanos[nanos.length / 2] / 1_000_000.0, p95);
        assertThat(p95).as(name + "：P95（毫秒）").isLessThan(SQL_MILLIS);
        return result;
    }

    @Test
    void 限流配额_按企业标识是主键点查_有行没行都只读一行以内() {
        check("限流配额 按企业标识（有调整过的行）", "Point_Get", 1, quotas.findSql(), FIRST_ID + 2501);
        check("限流配额 按企业标识（没有调整过，没有行）", "Point_Get", 1, quotas.findSql(), FIRST_ID + QUOTA_ROWS + 77);
    }

    @Test
    void 限流配额_网关读一家企业的配额_一次点查_默认值不另外查库() {
        IngestQuotaDefaults defaults = new IngestQuotaDefaults(1200, 1000);
        IngestQuotaReader reader = new IngestQuotaReader(quotas, () -> defaults);

        assertThat(timed("读一家企业生效的限流配额（有调整过的行）", () -> reader.quotaOf(FIRST_ID + 2501)).rateCustomized())
                .isTrue();
        assertThat(timed("读一家企业生效的限流配额（跟随默认值）", () -> reader.quotaOf(FIRST_ID + QUOTA_ROWS + 77))
                .quotaVersion()).isZero();
    }

    @Test
    void 状态变更记录_第一页和接着翻都是主键范围扫描_只读一页() {
        // 一页 20 条，多取 1 条用来判断还有没有下一页
        check("状态变更记录 第一页 20 条（这家企业有 " + BUSY_EVENTS + " 条）", "TableRangeScan", 21,
                changes.pageSql(false, 20), BUSY);
        check("状态变更记录 接着翻 20 条（从中间的版本号往前）", "TableRangeScan", 21, changes.pageSql(true, 20), BUSY,
                (long) BUSY_EVENTS / 2);
        check("状态变更记录 一页 100 条（最大的一页）", "TableRangeScan", 101, changes.pageSql(false, 100), BUSY);
        check("状态变更记录 只有 4 条的企业", "TableRangeScan", 4, changes.pageSql(false, 20), FIRST_ID + 1234);
    }

    @Test
    void 状态变更记录_一页一页翻到头_每一页耗时差不多_不重不漏() {
        List<Long> versions = new ArrayList<>();
        String cursor = null;
        long slowest = 0;
        int pages = 0;
        do {
            long started = System.nanoTime();
            KeysetPage<StatusChange> page = changes.page(BUSY, cursor, 100);
            slowest = Math.max(slowest, System.nanoTime() - started);
            page.items().forEach(change -> versions.add(change.statusVersion()));
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);

        report("状态变更记录 %d 条翻到头：%d 页，最慢的一页 %.1f 毫秒", BUSY_EVENTS, pages, slowest / 1_000_000.0);
        assertThat(pages).isEqualTo(BUSY_EVENTS / 100);
        assertThat(versions).hasSize(BUSY_EVENTS).doesNotHaveDuplicates().isSortedAccordingTo((a, b) -> b.compareTo(a));
        assertThat(slowest / 1_000_000.0).isLessThan(SQL_MILLIS);
    }
}
