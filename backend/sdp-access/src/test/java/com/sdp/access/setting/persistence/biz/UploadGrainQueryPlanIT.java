package com.sdp.access.setting.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessEnv;
import com.sdp.access.setting.UploadGrainSwitch;
import com.sdp.access.setting.UploadSettingItDb;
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
import java.time.LocalDate;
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
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * 性能自检：粒度切换表的每条查询的执行计划（实际执行，取实际扫描行数）和耗时。
 * 对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行。
 * 计划和耗时写到 target/upload-setting-perf-report.txt，写汇报时引用。
 *
 * <p>数据在 it_ups_perf_ 开头的临时表里，一共 {@value #ROWS} 行（共用环境一条测试最多写 2 万行）：
 * 一家切换得特别多的企业（{@value #BUSY}）正式环境 {@value #BUSY_SOURCES} 个来源系统、每个 {@value #BUSY_EACH} 条
 * （相当于每月切一次切了十年，其中每 6 条有 1 条是取消了的，最后一条是下个月才生效的待生效）；
 * 另外 {@value #OTHERS} 家企业每家 {@value #OTHER_EACH} 条（三条已生效、一条待生效，待生效的生效业务日期各不相同）。
 * 一条语句最多写 {@value #LOAD_BATCH} 行，在一个连接上顺序写；跑完删表。
 */
@SdpIntegrationTest
class UploadGrainQueryPlanIT {

    static final int LOAD_BATCH = 500;
    static final long BUSY = 9_641_000L;
    static final int BUSY_SOURCES = 20;
    static final int BUSY_EACH = 120;
    static final int OTHERS = 2_000;
    static final int OTHER_EACH = 4;
    static final int ROWS = BUSY_SOURCES * BUSY_EACH + OTHERS * OTHER_EACH;

    private static final long FIRST_OTHER = 9_641_001L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_ups_perf_num");
    private static final LocalDate BASE_DAY = LocalDate.of(2017, 2, 1);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final List<String> REPORT = new ArrayList<>();

    private static UploadSettingItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcUploadGrainSwitchStore store;
    private static Map<String, String> sql;

    @BeforeAll
    static void loadData() {
        db = UploadSettingItDb.create("it_ups_perf_");
        app = db.app();
        guard = new ExplainGuard((text, args) -> app.queryForList(text, args));
        store = db.switchStore();
        sql = store.statements();
        String table = db.switchTable();
        String columns = "INSERT INTO " + table + " (switch_id, enterprise_id, env, source_system, from_grain, "
                + "to_grain, effective_date, status, pending_marker, submitted_by, submitted_by_name, submitted_at, "
                + "updated_at) ";

        long started = System.nanoTime();
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));

            // 忙的企业：k 是第几条，k % 20 是第几个来源系统，k / 20 是这个来源系统的第几条（按月往后排）
            for (int from = 0; from < BUSY_SOURCES * BUSY_EACH; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                String seq = "FLOOR(" + k + " / " + BUSY_SOURCES + ")";
                String last = seq + " = " + (BUSY_EACH - 1);
                admin.update(columns + "SELECT 7700000000000 + " + k + ", " + BUSY + ", 'PROD', "
                        + "CONCAT('SRC-', LPAD(" + k + " % " + BUSY_SOURCES + ", 2, '0')), "
                        + "IF(" + seq + " % 2 = 0, 'LINE', 'DAILY_SUMMARY'), "
                        + "IF(" + seq + " % 2 = 0, 'DAILY_SUMMARY', 'LINE'), "
                        + "DATE_ADD(?, INTERVAL " + seq + " MONTH), "
                        + "IF(" + last + ", 'PENDING', IF(" + seq + " % 6 = 5, 'CANCELLED', 'ACTIVE')), "
                        + "IF(" + last + ", 1, NULL), 1, '性能自检', "
                        + "DATE_SUB(DATE_ADD(?, INTERVAL " + seq + " MONTH), INTERVAL 5 DAY), ? FROM " + NUMBERS
                        + " WHERE " + from + " + n < " + (BUSY_SOURCES * BUSY_EACH),
                        BASE_DAY, BASE_DAY.atTime(10, 0), TODAY.atStartOfDay());
            }
            // 别的企业：每家四条，前三条已生效，第四条待生效，生效业务日期从今天往后一天一家地排开
            for (int from = 0; from < OTHERS * OTHER_EACH; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                String enterprise = "(" + FIRST_OTHER + " + FLOOR(" + k + " / " + OTHER_EACH + "))";
                String seq = "(" + k + " % " + OTHER_EACH + ")";
                admin.update(columns + "SELECT 7710000000000 + " + k + ", " + enterprise + ", 'PROD', 'SRC-HQ', "
                        + "IF(" + seq + " % 2 = 0, 'LINE', 'DAILY_SUMMARY'), "
                        + "IF(" + seq + " % 2 = 0, 'DAILY_SUMMARY', 'LINE'), "
                        + "IF(" + seq + " = 3, DATE_ADD(?, INTERVAL FLOOR(" + k + " / " + OTHER_EACH + ") - 9 DAY), "
                        + "DATE_ADD(?, INTERVAL " + seq + " MONTH)), "
                        + "IF(" + seq + " = 3, 'PENDING', 'ACTIVE'), IF(" + seq + " = 3, 1, NULL), 1, NULL, "
                        + "DATE_ADD(?, INTERVAL " + seq + " MONTH), ? FROM " + NUMBERS,
                        TODAY, LocalDate.of(2026, 6, 1), LocalDateTime.of(2026, 5, 20, 9, 0), TODAY.atStartOfDay());
            }
            return null;
        });
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        db.admin().execute("ANALYZE TABLE " + table);
        report("造数据：粒度切换 %d 行（其中一家企业 %d 行）；一条语句最多 %d 行，单连接顺序写；共 %d 毫秒", count(table),
                BUSY_SOURCES * BUSY_EACH, LOAD_BATCH, loadMillis);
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
            Files.write(target.resolve("upload-setting-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(switch_id) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[上传设置性能自检] " + line);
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

    @Test
    void 这个类的每条查询都在这里看过计划() {
        assertThat(sql.keySet()).containsExactlyInAnyOrder("insert", "find", "findOwn", "liveOfSource", "liveOfEnv",
                "countSubmitted", "countSubmittedBySource", "cancel", "activate", "due", "page", "pageAfter",
                "pageOfSource", "pageOfSourceAfter");
    }

    @Test
    void 按标识找一条切换_主键点查() {
        check("按标识找一条切换", "Point_Get", 1, sql.get("find"), 7_700_000_000_123L);
        check("按标识找本企业的一条切换", "Point_Get", 1, sql.get("findOwn"), 7_700_000_000_123L, BUSY);
        assertThat(store.findOwn(BUSY, 7_700_000_000_123L)).isPresent();
        assertThat(store.findOwn(FIRST_OTHER, 7_700_000_000_123L)).as("别家企业的找不到").isEmpty();
    }

    @Test
    void 一个来源系统的时间线_走企业环境来源系统开头的唯一索引_只读这个来源系统的() {
        // 网关和上传任务每批都要问的一条：一个来源系统十年的切换 120 行，索引上读 120 个、回表 120 行
        check("一个来源系统没有取消的切换（时间线）", "IndexRangeScan", 2L * BUSY_EACH, sql.get("liveOfSource"),
                BUSY, "PROD", "SRC-07");
        List<UploadGrainSwitch> live = store.liveOfSource(BUSY, AccessEnv.PROD, "SRC-07");
        // 120 条里每 6 条取消 1 条是 20 条，其中最后一条是待生效的不算取消：取消了 19 条
        assertThat(live).hasSize(BUSY_EACH - 19);
        assertThat(live).extracting(UploadGrainSwitch::effectiveDate).isSorted();
        check("只有四条切换的企业的时间线", "IndexRangeScan", 8, sql.get("liveOfSource"), FIRST_OTHER + 77, "PROD",
                "SRC-HQ");
        check("没有切换过的来源系统的时间线", "IndexRangeScan", 0, sql.get("liveOfSource"), BUSY, "SANDBOX", "SRC-07");
    }

    @Test
    void 一个环境里全部来源系统的切换和本月的次数_走企业和环境开头的索引_只读这家企业的() {
        // 页面打开时各一次。忙的企业 2400 行都要读（索引 2400 加回表 2400），在一万行以内
        check("一家企业一个环境里没有取消的切换", "IndexRangeScan", 2L * BUSY_SOURCES * BUSY_EACH,
                sql.get("liveOfEnv"), BUSY, "PROD");
        check("一家企业一个环境里各来源系统本月提交的次数", "IndexRangeScan", 2L * BUSY_SOURCES * BUSY_EACH,
                sql.get("countSubmittedBySource"), BUSY, "PROD", LocalDateTime.of(2026, 11, 1, 0, 0),
                LocalDateTime.of(2026, 12, 1, 0, 0));
        check("一个来源系统本月提交的次数", "IndexRangeScan", 2L * BUSY_EACH, sql.get("countSubmitted"), BUSY, "PROD",
                "SRC-07", LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 12, 1, 0, 0));
        assertThat(store.countSubmitted(BUSY, AccessEnv.PROD, "SRC-07", LocalDateTime.of(2026, 11, 1, 0, 0),
                LocalDateTime.of(2026, 12, 1, 0, 0))).isEqualTo(1);
        assertThat(store.countSubmittedBySource(BUSY, AccessEnv.PROD, LocalDateTime.of(2026, 11, 1, 0, 0),
                LocalDateTime.of(2026, 12, 1, 0, 0))).hasSize(BUSY_SOURCES).containsEntry("SRC-07", 1);
        check("只有四条切换的企业的一个环境", "IndexRangeScan", 8, sql.get("liveOfEnv"), FIRST_OTHER + 77, "PROD");
    }

    @Test
    void 到了生效业务日期的待生效切换_走状态和日期的索引_只读到期的那几条() {
        // 两千多条待生效的里，到今天为止到期的是前十家（生效业务日期排在今天前九天到今天）
        Plan plan = check("到了生效业务日期的待生效切换（一次最多 200 条）", "IndexRangeScan", 20, sql.get("due"), TODAY,
                200);
        assertThat(store.due(TODAY, 200)).hasSize(10);
        assertThat(plan.scannedRows()).isLessThanOrEqualTo(20);
        // 积压得多的时候一次也只读一批
        check("到了生效业务日期的待生效切换（积压了一千条，一次读 200 条）", "IndexRangeScan", 400, sql.get("due"),
                TODAY.plusDays(1_000), 200);
    }

    @Test
    void 切换记录_第一页和接着翻_走企业环境标识的索引_只读一页() {
        // 一页 20 条，多取 1 条判断还有没有下一页
        check("切换记录 第一页 20 条（这家企业 2400 条）", "IndexRangeScan", 42, sql.get("page"), BUSY, "PROD", 21);
        check("切换记录 接着翻 20 条", "IndexRangeScan", 42, sql.get("pageAfter"), BUSY, "PROD", 7_700_000_001_200L,
                21);
        check("切换记录 一页 100 条（最大的一页）", "IndexRangeScan", 202, sql.get("page"), BUSY, "PROD", 101);
        check("切换记录 只有四条的企业", "IndexRangeScan", 8, sql.get("page"), FIRST_OTHER + 77, "PROD", 21);
        // 只看一个来源系统：这个来源系统最多 120 行，读完排序也只有这么多
        check("切换记录 只看一个来源系统 第一页", "IndexRangeScan", 2L * BUSY_EACH, sql.get("pageOfSource"), BUSY,
                "PROD", "SRC-07", 21);
        check("切换记录 只看一个来源系统 接着翻", "IndexRangeScan", 2L * BUSY_EACH, sql.get("pageOfSourceAfter"), BUSY,
                "PROD", "SRC-07", 7_700_000_001_200L, 21);
    }

    @Test
    void 切换记录_一页一页翻到头_不重不漏_每一页耗时差不多() {
        List<Long> ids = new ArrayList<>();
        Long after = null;
        long slowest = 0;
        int pages = 0;
        while (true) {
            long started = System.nanoTime();
            List<UploadGrainSwitch> rows = store.page(BUSY, AccessEnv.PROD, null, after, 101);
            slowest = Math.max(slowest, System.nanoTime() - started);
            pages++;
            List<UploadGrainSwitch> page = rows.size() > 100 ? rows.subList(0, 100) : rows;
            page.forEach(row -> ids.add(row.switchId()));
            if (rows.size() <= 100) {
                break;
            }
            after = page.get(page.size() - 1).switchId();
        }
        report("切换记录 %d 条翻到头：%d 页，最慢的一页 %.1f 毫秒", ids.size(), pages, slowest / 1_000_000.0);
        assertThat(ids).hasSize(BUSY_SOURCES * BUSY_EACH).doesNotHaveDuplicates().isSortedAccordingTo(
                (a, b) -> Long.compare(b, a));
        assertThat(pages).isEqualTo(BUSY_SOURCES * BUSY_EACH / 100);
        assertThat(slowest / 1_000_000.0).isLessThan(SQL_MILLIS);
    }

    @Test
    void 撤销和标成已生效_按主键改一行_条件不成立时一行都不改() {
        // 用解释计划看（不真的执行）：两条更新都是按主键定位到一行
        for (String name : List.of("cancel", "activate")) {
            Object[] args = name.equals("cancel")
                    ? new Object[] {1L, "性能自检", TODAY.atStartOfDay(), TODAY.atStartOfDay(), 7_700_000_000_123L, BUSY,
                            TODAY}
                    : new Object[] {TODAY.atStartOfDay(), TODAY.atStartOfDay(), 7_700_000_000_123L, TODAY};
            Plan plan = guard.explain(sql.get(name), args);
            List<String> scans = plan.operators().stream().filter(Operator::isScan)
                    .map(operator -> operator.name() + "(" + operator.accessObject() + ")").toList();
            report("%s：%s", name.equals("cancel") ? "撤销（带条件的更新）" : "标成已生效（带条件的更新）",
                    String.join(" + ", scans));
            report("    语句：%s", sql.get(name));
            assertThat(plan.hasFullScan()).as(name + "：不能有全表扫描").isFalse();
            assertThat(plan.operators()).as(name).anySatisfy(
                    operator -> assertThat(operator.name()).endsWith("Point_Get"));
        }
        // 已生效的那一行：撤销、再标一次已生效都改不动
        assertThat(store.cancel(BUSY, 7_700_000_000_123L, TODAY, 1L, "性能自检", TODAY.atStartOfDay())).isFalse();
        assertThat(store.activate(7_700_000_000_123L, TODAY, TODAY.atStartOfDay())).isFalse();
    }
}
