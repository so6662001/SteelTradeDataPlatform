package com.sdp.access.price.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.price.PriceItDb;
import com.sdp.access.price.PricePurgeRequest;
import com.sdp.access.price.PriceUploadChange;
import com.sdp.access.price.PriceUploadStatus;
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
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * 性能自检：价格上传三张表的每条语句的执行计划（查询实际执行，取实际扫描行数）和耗时。
 * 对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行。
 * 计划和耗时写到 target/price-upload-perf-report.txt；docs/dev/acceptance/T-M2-05/ 下面那份是交任务时手工抄过去的。
 *
 * <p>数据在 it_prc_perf_ 开头的临时表里，一共 {@value #ROWS} 行（共用环境一条测试最多写 2 万行）：
 * 设置表 {@value #SETTINGS} 家企业各一行；变更记录 {@value #CHANGES} 行，其中一家改得特别多的企业（{@value #BUSY}）
 * {@value #BUSY_CHANGES} 行，其余的平摊给别的企业；清除请求 {@value #PURGES} 行，其中这家企业 {@value #BUSY_PURGES} 行，
 * 停在“已登记”的 {@value #WAITING} 行，其余的已清除完。一条语句最多写 {@value #LOAD_BATCH} 行，在一个连接上顺序写；跑完删表。
 */
@SdpIntegrationTest
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class PriceQueryPlanIT {

    static final int LOAD_BATCH = 500;
    static final long BUSY = 9_662_000L;
    static final int SETTINGS = 5_000;
    static final int CHANGES = 9_000;
    static final int BUSY_CHANGES = 3_000;
    static final int PURGES = 5_000;
    static final int BUSY_PURGES = 2_000;
    static final int WAITING = 300;
    static final int ROWS = SETTINGS + CHANGES + PURGES;

    private static final long CHANGE_BASE = 7_900_000_000_000L;
    private static final long PURGE_BASE = 7_910_000_000_000L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_prc_perf_num");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final List<String> REPORT = new ArrayList<>();

    private static PriceItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcPriceUploadStore store;
    private static JdbcPricePurgeStore purges;
    private static Map<String, String> sql;
    private static Map<String, String> purgeSql;

    @BeforeAll
    static void loadData() {
        db = PriceItDb.create("it_prc_perf_");
        app = db.app();
        guard = new ExplainGuard((text, args) -> app.queryForList(text, args));
        store = db.uploadStore();
        purges = db.purgeStore();
        sql = store.statements();
        purgeSql = purges.statements();

        long started = System.nanoTime();
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));

            // 设置表：企业标识从 BUSY 起连着排，三家里两家开着
            for (int from = 0; from < SETTINGS; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                admin.update("INSERT INTO " + db.settingTable() + " (enterprise_id, status, scope_categories, "
                        + "scope_products, scope_mills, scope_warehouses, default_tax_included, default_price_term, "
                        + "default_weight_mode, terms_confirmed_at, opened_at, opened_by, opened_by_name, closed_at, "
                        + "setting_version, created_at, updated_at) SELECT " + BUSY + " + " + k + ", IF(" + k
                        + " % 3 = 2, 'OFF', 'ON_SHARE'), '[\"PIPE\"]', '[]', '[]', '[\"WH01\",\"WH02\"]', 1, "
                        + "'EX_WAREHOUSE', 'THEORETICAL', ?, ?, 1, '自检', IF(" + k + " % 3 = 2, ?, NULL), 3, ?, ? FROM "
                        + NUMBERS, NOW, NOW, NOW, NOW, NOW);
            }
            // 变更记录：前 BUSY_CHANGES 行是忙的那家的，后面的平摊给别的企业（每家一两行）
            for (int from = 0; from < CHANGES; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                admin.update("INSERT INTO " + db.changeTable() + " (change_id, enterprise_id, change_type, summary, "
                        + "detail, changed_by, changed_by_name, created_at) SELECT " + CHANGE_BASE + " + " + k
                        + ", IF(" + k + " < " + BUSY_CHANGES + ", " + BUSY + ", " + BUSY + " + 1 + " + k + " % "
                        + (SETTINGS - 1) + "), IF(" + k + " % 2 = 0, 'SCOPE', 'USAGE'), '自检用的变更', NULL, 1, '自检', "
                        + "DATE_ADD(?, INTERVAL " + k + " SECOND) FROM " + NUMBERS, NOW);
            }
            // 清除请求：前 BUSY_PURGES 行是忙的那家的；标识最大的 WAITING 行停在已登记，其余已清除完
            for (int from = 0; from < PURGES; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                String waiting = k + " >= " + (PURGES - WAITING);
                admin.update("INSERT INTO " + db.purgeTable() + " (request_id, enterprise_id, range_type, before_date, "
                        + "status, requested_by, requested_by_name, requested_at, dispatched_at, completed_at) SELECT "
                        + PURGE_BASE + " + " + k + ", IF(" + k + " < " + BUSY_PURGES + ", " + BUSY + ", " + BUSY
                        + " + 1 + " + k + " % " + (SETTINGS - 1) + "), 'ALL', NULL, IF(" + waiting
                        + ", 'REQUESTED', 'COMPLETED'), 1, '自检', DATE_ADD(?, INTERVAL " + k + " SECOND), IF(" + waiting
                        + ", NULL, ?), IF(" + waiting + ", NULL, ?) FROM " + NUMBERS, NOW, NOW, NOW);
            }
            return null;
        });
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        for (String table : List.of(db.settingTable(), db.changeTable(), db.purgeTable())) {
            db.admin().execute("ANALYZE TABLE " + table);
        }
        long total = count(db.settingTable(), "enterprise_id") + count(db.changeTable(), "change_id")
                + count(db.purgeTable(), "request_id");
        report("造数据：设置 %d 行、变更记录 %d 行（其中一家企业 %d 行）、清除请求 %d 行（其中一家企业 %d 行，停在已登记的 %d 行）；"
                + "一条语句最多 %d 行，单连接顺序写；共 %d 毫秒", SETTINGS, CHANGES, BUSY_CHANGES, PURGES, BUSY_PURGES, WAITING,
                LOAD_BATCH, loadMillis);
        assertThat(total).isEqualTo(ROWS);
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
            Files.write(target.resolve("price-upload-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static long count(String table, String column) {
        Long count = db.admin().queryForObject("SELECT COUNT(" + column + ") FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[价格上传性能自检] " + line);
    }

    /** 看一条查询的计划：没有全表扫描、用的是指定的扫描方式、扫描行数在给的上限内、耗时在上限内。 */
    private static Plan check(String name, String access, long maxScanned, String statement, Object... args) {
        Plan plan = guard.analyze(statement, args);
        long[] nanos = new long[9];
        int returned = 0;
        for (int i = 0; i < nanos.length; i++) {
            long started = System.nanoTime();
            returned = app.queryForList(statement, args).size();
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        double median = nanos[nanos.length / 2] / 1_000_000.0;
        double slowest = nanos[nanos.length - 1] / 1_000_000.0;
        List<String> scans = plan.operators().stream().filter(Operator::isScan)
                .map(operator -> operator.name() + "(" + operator.accessObject() + ")").toList();
        report("%s：%s；扫描 %d 行（上限 %d）；返回 %d 行；耗时中位数 %.1f 毫秒，9 次里最慢 %.1f 毫秒", name,
                String.join(" + ", scans), plan.scannedRows(), maxScanned, returned, median, slowest);
        report("    语句：%s", statement);

        plan.assertOk(SCAN_BUDGET);
        assertThat(plan.hasFullScan()).as(name + "：不能有全表扫描").isFalse();
        assertThat(plan.operators()).as(name + "：扫描方式")
                .anySatisfy(operator -> assertThat(operator.name()).endsWith(access));
        assertThat(plan.scannedRows()).as(name + "：扫描行数").isLessThanOrEqualTo(maxScanned);
        assertThat(median).as(name + "：耗时中位数（毫秒）").isLessThan(SQL_MILLIS);
        return plan;
    }

    /** 更新语句只看解释计划（不真的执行）：没有全表扫描，用的是指定的扫描方式。 */
    private static void explainUpdate(String name, String access, String statement, Object... args) {
        Plan plan = guard.explain(statement, args);
        List<String> scans = plan.operators().stream().filter(Operator::isScan)
                .map(operator -> operator.name() + "(" + operator.accessObject() + ")").toList();
        report("%s：%s", name, String.join(" + ", scans));
        report("    语句：%s", statement);
        assertThat(plan.hasFullScan()).as(name + "：不能有全表扫描").isFalse();
        assertThat(plan.operators()).as(name).anySatisfy(operator -> assertThat(operator.name()).endsWith(access));
    }

    @Test
    void 这两个类的每条语句都在这里看过计划() {
        assertThat(sql.keySet()).containsExactlyInAnyOrder("find", "insert", "update", "insertChange", "changePage",
                "changePageAfter");
        assertThat(purgeSql.keySet()).containsExactlyInAnyOrder("insert", "find", "page", "pageAfter", "undispatched",
                "markDispatched", "markCompleted");
    }

    @Test
    void 一家企业的设置_主键点查_上传接口每批都要问的一条() {
        check("一家企业的价格上传设置（开着的）", "Point_Get", 1, sql.get("find"), BUSY);
        check("一家企业的价格上传设置（关着的）", "Point_Get", 1, sql.get("find"), BUSY + 2);
        check("从来没有设置过的企业", "Point_Get", 0, sql.get("find"), BUSY - 1);
        assertThat(store.find(BUSY).orElseThrow().status()).isEqualTo(PriceUploadStatus.ON_SHARE);
        assertThat(store.find(BUSY).orElseThrow().scope().warehouses()).containsExactly("WH01", "WH02");
        assertThat(store.find(BUSY + 2).orElseThrow().status()).isEqualTo(PriceUploadStatus.OFF);
        assertThat(store.find(BUSY - 1)).isEmpty();
    }

    @Test
    void 改设置的更新按主键定位_版本号对不上时一行都不改() {
        explainUpdate("改设置（带版本号和原状态条件的更新）", "Point_Get", sql.get("update"), "OFF", "[]", "[]", "[]", "[]", 1,
                "EX_WAREHOUSE", "THEORETICAL", NOW, NOW, 1L, null, NOW, NOW, BUSY, 3L, "ON_SHARE");
        assertThat(store.update(store.find(BUSY).orElseThrow(), 99L, PriceUploadStatus.ON_SHARE))
                .as("版本号对不上").isFalse();
        assertThat(store.update(store.find(BUSY).orElseThrow(), 3L, PriceUploadStatus.OFF)).as("原状态对不上").isFalse();
        assertThat(store.find(BUSY).orElseThrow().version()).isEqualTo(3L);
    }

    @Test
    void 变更记录_第一页和接着翻_走企业和标识的索引_只读一页() {
        check("变更记录 第一页 20 条（这家企业 3000 条）", "IndexRangeScan", 42, sql.get("changePage"), BUSY, 21);
        check("变更记录 接着翻 20 条", "IndexRangeScan", 42, sql.get("changePageAfter"), BUSY,
                CHANGE_BASE + 1_500, 21);
        check("变更记录 一页 100 条（最大的一页）", "IndexRangeScan", 202, sql.get("changePage"), BUSY, 101);
        check("变更记录 只有一两条的企业", "IndexRangeScan", 4, sql.get("changePage"), BUSY + 7, 21);
        check("变更记录 一条都没有的企业", "IndexRangeScan", 0, sql.get("changePage"), BUSY - 1, 21);
        assertThat(store.changes(BUSY, null, 21)).hasSize(21).extracting(PriceUploadChange::changeId)
                .startsWith(CHANGE_BASE + BUSY_CHANGES - 1, CHANGE_BASE + BUSY_CHANGES - 2);
        assertThat(store.changes(BUSY, CHANGE_BASE + 1_500, 21)).extracting(PriceUploadChange::changeId)
                .startsWith(CHANGE_BASE + 1_499);
        assertThat(store.changes(BUSY + 7, null, 21)).isNotEmpty()
                .allSatisfy(change -> assertThat(change.enterpriseId()).isEqualTo(BUSY + 7));
    }

    @Test
    void 变更记录_一页一页翻到头_不重不漏_每一页耗时差不多() {
        List<Long> ids = new ArrayList<>();
        Long after = null;
        long slowest = 0;
        int pages = 0;
        while (pages < 100) {
            long started = System.nanoTime();
            List<PriceUploadChange> rows = store.changes(BUSY, after, 101);
            slowest = Math.max(slowest, System.nanoTime() - started);
            pages++;
            List<PriceUploadChange> page = rows.size() > 100 ? rows.subList(0, 100) : rows;
            page.forEach(row -> ids.add(row.changeId()));
            if (rows.size() <= 100) {
                break;
            }
            after = page.get(page.size() - 1).changeId();
        }
        report("变更记录 %d 条翻到头：%d 页，最慢的一页 %.1f 毫秒", ids.size(), pages, slowest / 1_000_000.0);
        assertThat(ids).hasSize(BUSY_CHANGES).doesNotHaveDuplicates()
                .isSortedAccordingTo((a, b) -> Long.compare(b, a));
        assertThat(pages).isEqualTo(BUSY_CHANGES / 100);
        assertThat(slowest / 1_000_000.0).isLessThan(SQL_MILLIS);
    }

    @Test
    void 清除请求_按标识找和按企业翻页_各走主键和企业索引() {
        check("按标识找一个清除请求", "Point_Get", 1, purgeSql.get("find"), PURGE_BASE + 123);
        check("清除请求 第一页 20 条（这家企业 2000 条）", "IndexRangeScan", 42, purgeSql.get("page"), BUSY, 21);
        check("清除请求 接着翻 20 条", "IndexRangeScan", 42, purgeSql.get("pageAfter"), BUSY, PURGE_BASE + 1_000, 21);
        check("清除请求 一页 100 条（最大的一页）", "IndexRangeScan", 202, purgeSql.get("page"), BUSY, 101);
        assertThat(purges.find(PURGE_BASE + 123).orElseThrow().enterpriseId()).isEqualTo(BUSY);
        assertThat(purges.page(BUSY, null, 21)).hasSize(21).extracting(PricePurgeRequest::requestId)
                .startsWith(PURGE_BASE + BUSY_PURGES - 1);
        assertThat(purges.page(BUSY, PURGE_BASE + 1_000, 21)).extracting(PricePurgeRequest::requestId)
                .startsWith(PURGE_BASE + 999);
    }

    @Test
    void 停在已登记的清除请求_走状态索引_只读要补发的那一批() {
        Plan plan = check("停在已登记的清除请求（一次最多 100 个，一共 300 个在等）", "IndexRangeScan", 200,
                purgeSql.get("undispatched"), 100);
        assertThat(plan.scannedRows()).isLessThanOrEqualTo(200);
        assertThat(purges.undispatched(100)).hasSize(100).extracting(PricePurgeRequest::requestId)
                .as("先提交的在前").isSorted().startsWith(PURGE_BASE + PURGES - WAITING);
        assertThat(purges.undispatched(1_000)).hasSize(WAITING)
                .allSatisfy(request -> assertThat(request.status()).isEqualTo(PricePurgeRequest.Status.REQUESTED));
    }

    @Test
    void 推清除请求状态的更新按主键定位_状态对不上时一行都不改() {
        long completed = PURGE_BASE + 123;
        explainUpdate("已登记推到已交出去（带原状态条件的更新）", "Point_Get", purgeSql.get("markDispatched"), NOW, completed);
        explainUpdate("已交出去推到已清除完（带原状态条件的更新）", "Point_Get", purgeSql.get("markCompleted"), NOW, completed);
        assertThat(purges.markDispatched(completed, NOW)).as("已经清除完的推不动").isFalse();
        assertThat(purges.markCompleted(completed, NOW)).isFalse();
        assertThat(purges.markCompleted(PURGE_BASE + PURGES - 1, NOW)).as("还没交出去的不能直接标清完").isFalse();
        assertThat(purges.find(completed).orElseThrow().status()).isEqualTo(PricePurgeRequest.Status.COMPLETED);
    }
}
