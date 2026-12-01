package com.sdp.access.setting.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.sdp.access.AccessEnv;
import com.sdp.access.setting.SpecWriting;
import com.sdp.access.setting.SpecWritingDeclaration;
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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * 性能自检：规格写法声明表的每条查询的执行计划（实际执行，取实际扫描行数）和耗时。
 * 对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行。
 * 计划和耗时写到 target/spec-writing-perf-report.txt，写汇报时引用。
 *
 * <p>数据在 it_ups_sperf_ 开头的临时表里，一共 {@value #ROWS} 行（共用环境一条测试最多写 2 万行）：
 * 一家改得特别多的企业（{@value #BUSY}）两个环境、两个品名各改了 {@value #BUSY_EACH} 次（每小时改一次，远多于真实情况）；
 * 另外 {@value #OTHERS} 家企业每家 {@value #OTHER_EACH} 行（正式环境两个品名各改过两次）。
 * 一条语句最多写 {@value #LOAD_BATCH} 行，在一个连接上顺序写；跑完删表。
 */
@SdpIntegrationTest
class SpecWritingQueryPlanIT {

    static final int LOAD_BATCH = 500;
    static final long BUSY = 9_642_000L;
    static final int BUSY_GROUPS = 4;
    static final int BUSY_EACH = 2_000;
    static final int OTHERS = 2_000;
    static final int OTHER_EACH = 4;
    static final int ROWS = BUSY_GROUPS * BUSY_EACH + OTHERS * OTHER_EACH;

    private static final long FIRST_OTHER = 9_642_001L;
    private static final long WELDED = 700_501L;
    private static final long GALVANIZED = 700_502L;
    private static final long BUSY_FIRST_ID = 7_800_000_000_000L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_ups_sperf_num");
    /** 忙的企业第 n 次变更的生效时间是这一刻加 n 小时。 */
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 1, 1, 0, 0);
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final List<String> REPORT = new ArrayList<>();

    private static UploadSettingItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcSpecWritingStore store;
    private static Map<String, String> sql;

    @BeforeAll
    static void loadData() {
        db = UploadSettingItDb.create("it_ups_sperf_");
        app = db.app();
        guard = new ExplainGuard((text, args) -> app.queryForList(text, args));
        store = db.specWritingStore();
        sql = store.statements();
        String table = db.specWritingTable();
        String columns = "INSERT INTO " + table + " (declaration_id, enterprise_id, env, product_id, change_seq, "
                + "from_writing, to_writing, effective_at, changed_by, changed_by_name, created_at) ";

        long started = System.nanoTime();
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));

            // 忙的企业：k 是第几行，k % 4 是哪一组（环境、品名），k / 4 + 1 是这一组的第几次变更（一小时一次）。
            // 声明按“公称口径、外径、自动识别”轮着改：第 n 次改成第 n % 3 种，原声明是第 (n - 1) % 3 种（第一次的原声明是自动识别）
            for (int from = 0; from < BUSY_GROUPS * BUSY_EACH; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                String group = "(" + k + " % " + BUSY_GROUPS + ")";
                String seq = "(FLOOR(" + k + " / " + BUSY_GROUPS + ") + 1)";
                admin.update(columns + "SELECT " + BUSY_FIRST_ID + " + " + k + ", " + BUSY + ", "
                        + "IF(" + group + " < 2, 'PROD', 'SANDBOX'), "
                        + "IF(" + group + " % 2 = 0, " + WELDED + ", " + GALVANIZED + "), " + seq + ", "
                        + "ELT((" + seq + " + 2) % 3 + 1, 'AUTO', 'NOMINAL', 'OUTER_DIAMETER'), "
                        + "ELT(" + seq + " % 3 + 1, 'AUTO', 'NOMINAL', 'OUTER_DIAMETER'), "
                        + "DATE_ADD(?, INTERVAL " + seq + " HOUR), 1, '性能自检', "
                        + "DATE_ADD(?, INTERVAL " + seq + " HOUR) FROM " + NUMBERS
                        + " WHERE " + from + " + n < " + (BUSY_GROUPS * BUSY_EACH), BASE, BASE);
            }
            // 别的企业：每家四行，正式环境焊管、镀锌管各两次
            for (int from = 0; from < OTHERS * OTHER_EACH; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                String enterprise = "(" + FIRST_OTHER + " + FLOOR(" + k + " / " + OTHER_EACH + "))";
                String s = "(" + k + " % " + OTHER_EACH + ")";
                admin.update(columns + "SELECT 7810000000000 + " + k + ", " + enterprise + ", 'PROD', "
                        + "IF(" + s + " < 2, " + WELDED + ", " + GALVANIZED + "), " + s + " % 2 + 1, "
                        + "IF(" + s + " % 2 = 0, 'AUTO', 'NOMINAL'), IF(" + s + " % 2 = 0, 'NOMINAL', 'OUTER_DIAMETER'), "
                        + "DATE_ADD(?, INTERVAL " + s + " % 2 DAY), 1, NULL, DATE_ADD(?, INTERVAL " + s
                        + " % 2 DAY) FROM " + NUMBERS, BASE, BASE);
            }
            return null;
        });
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        db.admin().execute("ANALYZE TABLE " + table);
        report("造数据：规格写法声明 %d 行（其中一家企业 %d 行）；一条语句最多 %d 行，单连接顺序写；共 %d 毫秒", count(table),
                BUSY_GROUPS * BUSY_EACH, LOAD_BATCH, loadMillis);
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
            Files.write(target.resolve("spec-writing-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(declaration_id) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[规格写法声明性能自检] " + line);
    }

    /** 看一条查询的计划：没有全表扫描、用的是指定的索引、扫描行数在给的上限内、耗时在上限内。 */
    private static Plan check(String name, String index, long maxScanned, String statement, Object... args) {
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
        assertThat(plan.operators()).as(name + "：走索引范围扫描，用的是 " + index).anySatisfy(operator -> {
            assertThat(operator.name()).endsWith("IndexRangeScan");
            assertThat(operator.accessObject()).contains("index:" + index + "(");
        });
        assertThat(plan.scannedRows()).as(name + "：扫描行数").isLessThanOrEqualTo(maxScanned);
        assertThat(median).as(name + "：耗时中位数（毫秒）").isLessThan(SQL_MILLIS);
        return plan;
    }

    @Test
    void 这个类的每条查询都在这里看过计划() {
        assertThat(sql.keySet()).containsExactlyInAnyOrder("insert", "latest", "at", "page", "pageAfter",
                "pageOfEnv", "pageOfEnvAfter");
    }

    @Test
    void 现在的声明_走企业环境品名序号的唯一索引_只读最后一行() {
        // 页面打开、改声明时各品名问一次：索引上倒着读 1 个、回表 1 行
        check("现在的声明（这个品名改过 2000 次）", "uk_spec_writing_declaration_seq", 2, sql.get("latest"), BUSY,
                "PROD", WELDED);
        SpecWritingDeclaration latest = store.latest(BUSY, AccessEnv.PROD, WELDED).orElseThrow();
        assertThat(latest.changeSeq()).isEqualTo(BUSY_EACH);
        assertThat(latest.toWriting()).isEqualTo(SpecWriting.values()[BUSY_EACH % 3]);
        check("现在的声明（只改过两次的企业）", "uk_spec_writing_declaration_seq", 2, sql.get("latest"),
                FIRST_OTHER + 77, "PROD", GALVANIZED);
        check("现在的声明（没有声明过）", "uk_spec_writing_declaration_seq", 0, sql.get("latest"), FIRST_OTHER + 77,
                "SANDBOX", WELDED);
        assertThat(store.latest(FIRST_OTHER + 77, AccessEnv.SANDBOX, WELDED)).isEmpty();
    }

    @Test
    void 某一刻生效的声明_走企业环境品名生效时间的索引_只读那一行() {
        // 规格归一时每批数据问一次。不管这个品名改过多少次、问的是哪一刻，索引上倒着读 1 个、回表 1 行
        check("某一刻生效的声明（问的是现在）", "idx_spec_writing_declaration_at", 2, sql.get("at"), BUSY, "PROD",
                WELDED, BASE.plusYears(5));
        check("某一刻生效的声明（问的是第 1000 次和第 1001 次之间）", "idx_spec_writing_declaration_at", 2,
                sql.get("at"), BUSY, "PROD", WELDED, BASE.plusHours(1_000).plusMinutes(30));
        check("某一刻生效的声明（第一次声明以前）", "idx_spec_writing_declaration_at", 0, sql.get("at"), BUSY, "PROD",
                WELDED, BASE);
        check("某一刻生效的声明（只改过两次的企业）", "idx_spec_writing_declaration_at", 2, sql.get("at"),
                FIRST_OTHER + 77, "PROD", WELDED, BASE.plusHours(1));

        assertThat(store.at(BUSY, AccessEnv.PROD, WELDED, BASE.plusYears(5)).orElseThrow().changeSeq())
                .isEqualTo(BUSY_EACH);
        assertThat(store.at(BUSY, AccessEnv.PROD, WELDED, BASE.plusHours(1_000).plusMinutes(30)).orElseThrow()
                .changeSeq()).isEqualTo(1_000);
        assertThat(store.at(BUSY, AccessEnv.PROD, WELDED, BASE.plusHours(1_000)).orElseThrow().changeSeq())
                .as("正好等于生效时间的算上").isEqualTo(1_000);
        assertThat(store.at(BUSY, AccessEnv.PROD, WELDED, BASE.plusHours(1_000).minusNanos(1_000_000)).orElseThrow()
                .changeSeq()).as("早一毫秒的还是上一次的").isEqualTo(999);
        assertThat(store.at(BUSY, AccessEnv.PROD, WELDED, BASE)).isEmpty();
        assertThat(store.at(FIRST_OTHER + 77, AccessEnv.PROD, WELDED, BASE.plusHours(1)).orElseThrow().toWriting())
                .isEqualTo(SpecWriting.NOMINAL);
    }

    @Test
    void 变更记录_第一页和接着翻_走企业开头的索引_只读一页() {
        // 一页 20 条，多取 1 条判断还有没有下一页
        check("变更记录 两个环境一起看 第一页 20 条（这家企业 8000 条）", "idx_spec_writing_declaration_log", 42,
                sql.get("page"), BUSY, 21);
        check("变更记录 两个环境一起看 接着翻 20 条", "idx_spec_writing_declaration_log", 42, sql.get("pageAfter"),
                BUSY, BUSY_FIRST_ID + 4_000, 21);
        check("变更记录 两个环境一起看 一页 100 条（最大的一页）", "idx_spec_writing_declaration_log", 202,
                sql.get("page"), BUSY, 101);
        check("变更记录 只看一个环境 第一页 20 条", "idx_spec_writing_declaration_env_log", 42, sql.get("pageOfEnv"),
                BUSY, "SANDBOX", 21);
        check("变更记录 只看一个环境 接着翻 20 条", "idx_spec_writing_declaration_env_log", 42,
                sql.get("pageOfEnvAfter"), BUSY, "SANDBOX", BUSY_FIRST_ID + 4_000, 21);
        check("变更记录 只有四条的企业", "idx_spec_writing_declaration_log", 8, sql.get("page"), FIRST_OTHER + 77, 21);
        assertThat(store.page(BUSY, AccessEnv.SANDBOX, BUSY_FIRST_ID + 4_000, 21)).hasSize(21)
                .allSatisfy(row -> {
                    assertThat(row.env()).isEqualTo(AccessEnv.SANDBOX);
                    assertThat(row.declarationId()).isLessThan(BUSY_FIRST_ID + 4_000);
                });
    }

    @Test
    void 变更记录_一页一页翻到头_不重不漏_每一页耗时差不多() {
        List<Long> ids = new ArrayList<>();
        Long after = null;
        long slowest = 0;
        int pages = 0;
        while (true) {
            long started = System.nanoTime();
            List<SpecWritingDeclaration> rows = store.page(BUSY, null, after, 101);
            slowest = Math.max(slowest, System.nanoTime() - started);
            pages++;
            List<SpecWritingDeclaration> page = rows.size() > 100 ? rows.subList(0, 100) : rows;
            page.forEach(row -> ids.add(row.declarationId()));
            if (rows.size() <= 100) {
                break;
            }
            after = page.get(page.size() - 1).declarationId();
        }
        report("变更记录 %d 条翻到头：%d 页，最慢的一页 %.1f 毫秒", ids.size(), pages, slowest / 1_000_000.0);
        assertThat(ids).hasSize(BUSY_GROUPS * BUSY_EACH).doesNotHaveDuplicates().isSortedAccordingTo(
                (a, b) -> Long.compare(b, a));
        assertThat(pages).isEqualTo(BUSY_GROUPS * BUSY_EACH / 100);
        assertThat(slowest / 1_000_000.0).isLessThan(SQL_MILLIS);
    }

    @Test
    void 插入_一次一行_序号撞上的插不进去() {
        // 用解释计划看（不真的执行）：插入不带查询，没有扫描
        Plan plan = guard.explain(sql.get("insert"), 7_800_000_009_999L, BUSY, "PROD", WELDED, 1, "AUTO", "NOMINAL",
                BASE, 1L, "性能自检", BASE);
        report("插入一次变更：%s", plan.operators().stream().map(Operator::name).collect(Collectors.joining(" + ")));
        report("    语句：%s", sql.get("insert"));
        assertThat(plan.hasFullScan()).as("插入：不能有全表扫描").isFalse();
        assertThat(plan.operators()).noneMatch(Operator::isScan);

        SpecWritingDeclaration clash = new SpecWritingDeclaration(7_800_000_009_999L, BUSY, AccessEnv.PROD, WELDED, 1,
                SpecWriting.AUTO, SpecWriting.NOMINAL, BASE, 1L, "性能自检", BASE);
        assertThat(catchThrowable(() -> store.insert(clash)))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(count(db.specWritingTable())).isEqualTo(ROWS);
    }
}
