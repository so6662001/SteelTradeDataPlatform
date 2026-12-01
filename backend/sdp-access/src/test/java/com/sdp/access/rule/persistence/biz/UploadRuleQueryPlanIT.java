package com.sdp.access.rule.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.rule.UploadRuleDataType;
import com.sdp.access.rule.UploadRuleItDb;
import com.sdp.access.rule.UploadRuleStatus;
import com.sdp.access.rule.UploadRuleVersion;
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
 * 性能自检：规则版本表的每条查询的执行计划（实际执行，取实际扫描行数）和耗时。
 * 对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行。
 * 计划和耗时写到 target/upload-rule-perf-report.txt，写汇报时引用。
 *
 * <p>数据在 it_rul_perf_ 开头的临时表里，一共 {@value #ROWS} 行（共用环境一条测试最多写 2 万行）：
 * 一家改规则改得特别多的企业（{@value #BUSY}）销售规则 {@value #BUSY_VERSIONS} 个版本（一天一个，最后一个生效中，前面的都已失效），
 * 另有一份草稿；另外 {@value #OTHERS} 家企业每家销售规则 {@value #OTHER_EACH} 行（两个已失效、一个生效中、一个待生效，
 * 待生效的生效时间各不相同）。一条语句最多写 {@value #LOAD_BATCH} 行，在一个连接上顺序写；跑完删表。
 */
@SdpIntegrationTest
class UploadRuleQueryPlanIT {

    static final int LOAD_BATCH = 500;
    static final long BUSY = 9_656_000L;
    static final int BUSY_VERSIONS = 2_000;
    static final int OTHERS = 4_000;
    static final int OTHER_EACH = 4;
    static final int ROWS = BUSY_VERSIONS + 1 + OTHERS * OTHER_EACH;

    private static final long FIRST_OTHER = 9_656_001L;
    private static final long BUSY_DRAFT_ID = 7_809_999_999_999L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_rul_perf_num");
    private static final LocalDateTime BASE = LocalDateTime.of(2021, 1, 1, 0, 0);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final String CONDITIONS = "[{\"mode\":\"EXCLUDE\",\"dim\":\"LINE_WEIGHT\",\"op\":\"GT\","
            + "\"values\":[\"500\"]}]";
    private static final String DIGEST = "0".repeat(64);
    private static final List<String> REPORT = new ArrayList<>();

    private static UploadRuleItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcUploadRuleStore store;
    private static Map<String, String> sql;

    @BeforeAll
    static void loadData() {
        db = UploadRuleItDb.create("it_rul_perf_");
        app = db.app();
        guard = new ExplainGuard((text, args) -> app.queryForList(text, args));
        store = db.store();
        sql = store.statements();
        String table = db.table();
        String columns = "INSERT INTO " + table + " (version_id, enterprise_id, data_type, version_no, status, "
                + "open_marker, conditions, condition_count, content_digest, trial_digest, effective_at, edited_by, "
                + "edited_at, created_at, updated_at) ";

        long started = System.nanoTime();
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));

            // 忙的企业：k 从 0 起，版本号是 k + 1，生效时间一天一个往后排，最后一个生效中
            for (int from = 0; from < BUSY_VERSIONS; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                admin.update(columns + "SELECT 7800000000000 + " + k + ", " + BUSY + ", 'SALES', " + k + " + 1, "
                        + "IF(" + k + " = " + (BUSY_VERSIONS - 1) + ", 'ACTIVE', 'RETIRED'), NULL, ?, 1, ?, ?, "
                        + "DATE_ADD(?, INTERVAL " + k + " DAY), 1, ?, ?, ? FROM " + NUMBERS
                        + " WHERE " + from + " + n < " + BUSY_VERSIONS, CONDITIONS, DIGEST, DIGEST, BASE, BASE, BASE,
                        BASE);
            }
            admin.update(columns + "VALUES (?, ?, 'SALES', NULL, 'DRAFT', 1, '[]', 0, ?, NULL, NULL, 1, ?, ?, ?)",
                    BUSY_DRAFT_ID, BUSY, DIGEST, NOW, NOW, NOW);
            // 别的企业：每家四行，版本 1、2 已失效，3 生效中，4 待生效（生效时间从现在往前九分钟起，一分钟一家地排开）
            for (int from = 0; from < OTHERS * OTHER_EACH; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                String enterprise = "FLOOR(" + k + " / " + OTHER_EACH + ")";
                String seq = "(" + k + " % " + OTHER_EACH + ")";
                admin.update(columns + "SELECT 7810000000000 + " + k + ", " + FIRST_OTHER + " + " + enterprise
                        + ", 'SALES', " + seq + " + 1, "
                        + "IF(" + seq + " = 3, 'PENDING', IF(" + seq + " = 2, 'ACTIVE', 'RETIRED')), "
                        + "IF(" + seq + " = 3, 1, NULL), ?, 1, ?, ?, "
                        + "IF(" + seq + " = 3, DATE_ADD(?, INTERVAL " + enterprise + " - 9 MINUTE), "
                        + "DATE_ADD(?, INTERVAL " + seq + " MONTH)), 1, ?, ?, ? FROM " + NUMBERS, CONDITIONS, DIGEST,
                        DIGEST, NOW, LocalDateTime.of(2026, 6, 1, 0, 0), BASE, BASE, BASE);
            }
            return null;
        });
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        db.admin().execute("ANALYZE TABLE " + table);
        report("造数据：规则版本 %d 行（其中一家企业 %d 行）；一条语句最多 %d 行，单连接顺序写；共 %d 毫秒", count(table),
                BUSY_VERSIONS + 1, LOAD_BATCH, loadMillis);
        assertThat(count(table)).isEqualTo(ROWS);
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
            Files.write(target.resolve("upload-rule-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(version_id) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[上传条件规则性能自检] " + line);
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
    void 这个类的每条语句都在这里看过计划() {
        assertThat(sql.keySet()).containsExactlyInAnyOrder("insertDraft", "find", "findOwn", "open", "effectiveAt",
                "nextAfter", "maxVersionNo", "replaceDraft", "markTrialed", "save", "retireActive", "cancel",
                "activate", "due", "page", "pageAfter");
    }

    @Test
    void 按标识找一个版本_主键点查() {
        check("按标识找一个版本", "Point_Get", 1, sql.get("find"), 7_800_000_000_123L);
        check("按标识找本企业的一个版本", "Point_Get", 1, sql.get("findOwn"), 7_800_000_000_123L, BUSY);
        assertThat(store.findOwn(BUSY, 7_800_000_000_123L)).isPresent();
        assertThat(store.findOwn(FIRST_OTHER, 7_800_000_000_123L)).as("别家企业的找不到").isEmpty();
    }

    @Test
    void 某一刻执行的版本_走企业数据类型生效时间的索引_只读一行() {
        // 上传接口每批、给 ERP 的规则查询每次都要问的一条。这家企业有两千个版本，也只在索引上读一个、回表一行
        check("现在执行的版本（这家企业 2000 个版本）", "IndexRangeScan", 2, sql.get("effectiveAt"), BUSY, "SALES", NOW);
        check("三年前某一刻执行的版本", "IndexRangeScan", 2, sql.get("effectiveAt"), BUSY, "SALES",
                BASE.plusDays(700).plusHours(5));
        check("只有四个版本的企业现在执行的版本", "IndexRangeScan", 2, sql.get("effectiveAt"), FIRST_OTHER + 777, "SALES",
                NOW);
        check("从来没有设过规则的企业", "IndexRangeScan", 0, sql.get("effectiveAt"), BUSY, "INVENTORY", NOW);
        check("生效时间在这一刻之后最近的版本", "IndexRangeScan", 2, sql.get("nextAfter"), BUSY, "SALES",
                BASE.plusDays(700));

        assertThat(store.effectiveAt(BUSY, UploadRuleDataType.SALES, NOW).orElseThrow().versionNo())
                .isEqualTo(BUSY_VERSIONS);
        assertThat(store.effectiveAt(BUSY, UploadRuleDataType.SALES, BASE.plusDays(700).plusHours(5)).orElseThrow()
                .versionNo()).isEqualTo(701);
        assertThat(store.effectiveAt(BUSY, UploadRuleDataType.SALES, BASE.minusSeconds(1))).isEmpty();
        assertThat(store.nextAfter(BUSY, UploadRuleDataType.SALES, BASE.plusDays(700)).orElseThrow().versionNo())
                .isEqualTo(702);
        // 待生效的还没到时间：现在执行的是第三个版本；到了时间就是第四个
        assertThat(store.effectiveAt(FIRST_OTHER + 777, UploadRuleDataType.SALES, NOW).orElseThrow().versionNo())
                .isEqualTo(3);
        assertThat(store.effectiveAt(FIRST_OTHER + 777, UploadRuleDataType.SALES, NOW.plusDays(9)).orElseThrow()
                .versionNo()).isEqualTo(4);
    }

    @Test
    void 没定下来的那个版本和用过的最大版本号_各读一行() {
        // 唯一索引上点查一个、回表一行，计划里记成两行
        check("草稿或者待生效的那个版本", "Point_Get", 2, sql.get("open"), BUSY, "SALES");
        check("没有草稿也没有待生效的", "Point_Get", 0, sql.get("open"), BUSY, "INVENTORY");
        check("用过的最大版本号（这家企业 2000 个版本）", "IndexRangeScan", 2, sql.get("maxVersionNo"), BUSY, "SALES");
        assertThat(store.open(BUSY, UploadRuleDataType.SALES).orElseThrow().versionId()).isEqualTo(BUSY_DRAFT_ID);
        assertThat(store.open(FIRST_OTHER + 5, UploadRuleDataType.SALES).orElseThrow().status())
                .isEqualTo(UploadRuleStatus.PENDING);
        assertThat(store.maxVersionNo(BUSY, UploadRuleDataType.SALES)).isEqualTo(BUSY_VERSIONS);
        assertThat(store.maxVersionNo(BUSY, UploadRuleDataType.INVENTORY)).isZero();
    }

    @Test
    void 到了生效时间的待生效版本_走状态和生效时间的索引_只读到期的那几个() {
        // 四千个待生效的里，到现在为止到期的是前十家（生效时间排在现在前九分钟到现在）
        Plan plan = check("到了生效时间的待生效版本（一次最多 200 个）", "IndexRangeScan", 20, sql.get("due"), NOW, 200);
        assertThat(store.due(NOW, 200)).hasSize(10);
        assertThat(plan.scannedRows()).isLessThanOrEqualTo(20);
        // 积压得多的时候一次也只读一批
        check("到了生效时间的待生效版本（积压了一千个，一次读 200 个）", "IndexRangeScan", 400, sql.get("due"),
                NOW.plusMinutes(1_000), 200);
        assertThat(store.due(NOW.plusMinutes(1_000), 200)).hasSize(200)
                .extracting(UploadRuleVersion::effectiveAt).isSorted();
    }

    @Test
    void 版本历史_第一页和接着翻_走企业数据类型版本号的唯一索引_只读一页() {
        // 一页 20 个：多取 1 个判断还有没有下一页，再多取 1 个留给可能混在里面的草稿
        check("版本历史 第一页 20 个（这家企业 2000 个版本）", "IndexRangeScan", 44, sql.get("page"), BUSY, "SALES", 22);
        check("版本历史 接着翻 20 个", "IndexRangeScan", 44, sql.get("pageAfter"), BUSY, "SALES", 1_200, 22);
        check("版本历史 一页 100 个（最大的一页）", "IndexRangeScan", 204, sql.get("page"), BUSY, "SALES", 102);
        check("版本历史 只有四个版本的企业", "IndexRangeScan", 8, sql.get("page"), FIRST_OTHER + 777, "SALES", 22);
        assertThat(store.page(BUSY, UploadRuleDataType.SALES, null, 21)).hasSize(21)
                .extracting(UploadRuleVersion::versionNo).startsWith(2_000, 1_999).endsWith(1_980);
        assertThat(store.page(FIRST_OTHER + 777, UploadRuleDataType.SALES, null, 21))
                .extracting(UploadRuleVersion::versionNo).containsExactly(4, 3, 2, 1);
    }

    @Test
    @Timeout(120)
    void 版本历史_一页一页翻到头_不重不漏_没有草稿_每一页耗时差不多() {
        List<Integer> numbers = new ArrayList<>();
        Integer after = null;
        long slowest = 0;
        int pages = 0;
        while (true) {
            long started = System.nanoTime();
            List<UploadRuleVersion> rows = store.page(BUSY, UploadRuleDataType.SALES, after, 101);
            slowest = Math.max(slowest, System.nanoTime() - started);
            pages++;
            List<UploadRuleVersion> page = rows.size() > 100 ? rows.subList(0, 100) : rows;
            page.forEach(row -> numbers.add(row.versionNo()));
            if (rows.size() <= 100) {
                break;
            }
            after = page.get(page.size() - 1).versionNo();
        }
        report("版本历史 %d 个翻到头：%d 页，最慢的一页 %.1f 毫秒", numbers.size(), pages, slowest / 1_000_000.0);
        assertThat(numbers).hasSize(BUSY_VERSIONS).doesNotHaveDuplicates()
                .isSortedAccordingTo((a, b) -> Integer.compare(b, a));
        assertThat(pages).isEqualTo(BUSY_VERSIONS / 100);
        assertThat(slowest / 1_000_000.0).isLessThan(SQL_MILLIS);
    }

    @Test
    void 取消待生效退回来的草稿还留着版本号_版本历史里没有它_页也不会少一个() {
        long enterpriseId = FIRST_OTHER + 3_999;
        long pendingId = 7_810_000_000_000L + 3_999L * OTHER_EACH + 3;
        assertThat(store.cancel(enterpriseId, pendingId, NOW.minusDays(1))).isTrue();
        try {
            assertThat(store.find(pendingId).orElseThrow().versionNo()).isEqualTo(4);
            assertThat(store.page(enterpriseId, UploadRuleDataType.SALES, null, 3))
                    .extracting(UploadRuleVersion::versionNo).containsExactly(3, 2, 1);
            assertThat(store.page(enterpriseId, UploadRuleDataType.SALES, null, 2))
                    .extracting(UploadRuleVersion::versionNo).containsExactly(3, 2);
            assertThat(store.effectiveAt(enterpriseId, UploadRuleDataType.SALES, NOW.plusYears(1)).orElseThrow()
                    .versionNo()).as("退回草稿的不执行").isEqualTo(3);
            assertThat(store.maxVersionNo(enterpriseId, UploadRuleDataType.SALES)).as("它用过的号还算数").isEqualTo(4);
        } finally {
            db.admin().update("UPDATE " + db.table() + " SET status = 'PENDING', effective_at = ? "
                    + "WHERE version_id = ?", NOW.plusMinutes(3_990), pendingId);
        }
    }

    @Test
    void 改一行的更新都按主键定位_条件不成立时一行都不改() {
        long retired = 7_800_000_000_123L;
        explainUpdate("换掉草稿的内容（带条件的更新）", "Point_Get", sql.get("replaceDraft"), "[]", 0, DIGEST, null, 1L, null,
                null, NOW, NOW, retired, BUSY);
        explainUpdate("记下试算过（带条件的更新）", "Point_Get", sql.get("markTrialed"), DIGEST, NOW, NOW, retired, BUSY,
                DIGEST);
        explainUpdate("保存草稿（带条件的更新）", "Point_Get", sql.get("save"), "ACTIVE", null, 9, NOW, NOW, null, null, 1L,
                null, null, NOW, NOW, retired, BUSY, DIGEST);
        explainUpdate("取消待生效（带条件的更新）", "Point_Get", sql.get("cancel"), NOW, retired, BUSY, NOW);
        explainUpdate("标成生效中（带条件的更新）", "Point_Get", sql.get("activate"), NOW, NOW, retired, NOW);
        // 把原来生效中的标成已失效：读这家企业这种数据类型的全部版本（一般几个到几十个，这里是最多的两千个）
        explainUpdate("把原来生效中的版本标成已失效", "IndexRangeScan", sql.get("retireActive"), NOW, NOW, BUSY, "SALES",
                retired);

        // 已失效的那一行：哪一条都改不动
        assertThat(store.markTrialed(BUSY, retired, DIGEST, NOW)).isFalse();
        assertThat(store.cancel(BUSY, retired, NOW)).isFalse();
        assertThat(store.activate(retired, NOW)).isFalse();
        assertThat(store.find(retired).orElseThrow().status()).isEqualTo(UploadRuleStatus.RETIRED);
    }
}
