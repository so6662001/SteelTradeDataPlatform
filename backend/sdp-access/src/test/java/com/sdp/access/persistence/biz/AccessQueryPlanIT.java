package com.sdp.access.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessCallLog;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessItDb;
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
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * 性能自检：这个模块新加的查询的执行计划（实际执行，取实际扫描行数）和耗时。
 * 对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行；调用日志是按月分区的大表，要做分区裁剪。
 * 计划和耗时写到 target/access-perf-report.txt，写汇报时引用。
 *
 * <p>数据在 it_acc_perf_ 开头的临时表里，合起来 18,900 行（共用环境一条测试最多写 2 万行）：
 * 调用日志 {@value #LOG_ROWS} 行——一家忙的企业（{@value #BUSY}）{@value #BUSY_LOGS} 行，三个应用（正式两个、沙箱一个），
 * 分在 31 天里，跨 11 月、12 月两个分区，每 50 次失败 1 次；另外 {@value #OTHER_ENTERPRISES} 家企业每家
 * {@value #OTHER_LOGS_EACH} 行。应用 {@value #APP_ROWS} 行、密钥 {@value #SECRET_ROWS} 行。
 * 一条语句最多写 {@value #LOAD_BATCH} 行，在一个连接上顺序写；跑完删表。
 */
@SdpIntegrationTest
class AccessQueryPlanIT {

    static final int LOAD_BATCH = 500;
    static final long BUSY = 9_616_000L;
    static final int BUSY_LOGS = 12_000;
    static final int OTHER_ENTERPRISES = 250;
    static final int OTHER_LOGS_EACH = 20;
    static final int LOG_ROWS = BUSY_LOGS + OTHER_ENTERPRISES * OTHER_LOGS_EACH;
    static final int APP_ROWS = 1000;
    static final int SECRET_ROWS = 900;

    private static final long FIRST_ID = 9_616_001L;
    private static final long BUSY_APP_A = 9_616_000_001L;
    private static final long BUSY_APP_B = 9_616_000_002L;
    private static final long BUSY_APP_SANDBOX = 9_616_000_003L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_acc_perf_num");
    private static final LocalDate FROM = LocalDate.of(2026, 11, 10);
    private static final LocalDate TO = LocalDate.of(2026, 12, 10);
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 10, 8, 0);
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final List<String> REPORT = new ArrayList<>();

    private static AccessItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcAccessAppStore apps;
    private static JdbcAccessSecretStore secrets;
    private static JdbcAccessCallLogStore logs;

    @BeforeAll
    static void loadData() {
        db = AccessItDb.create("it_acc_perf_");
        app = db.app();
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        AccessTables t = db.tables();
        apps = new JdbcAccessAppStore(app, t);
        secrets = new JdbcAccessSecretStore(app, t);
        logs = new JdbcAccessCallLogStore(app, db.appTransaction(), t);

        long started = System.nanoTime();
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));

            // 应用：500 家企业每家正式、沙箱各一个；每 10 个里有 1 个在轮换中，并行期的结束时间各不相同
            for (int env = 0; env < 2; env++) {
                String envName = env == 0 ? "PROD" : "SANDBOX";
                admin.update("INSERT INTO " + t.app() + " (app_id, enterprise_id, env, app_key, app_name, "
                        + "source_system, source_system_name, status, ip_whitelist_enabled, ip_whitelist, "
                        + "rotation_ends_at, disabled_by, app_version, created_by, created_at, updated_at) "
                        + "SELECT (" + FIRST_ID + " + n) * 1000 + " + (env + 1) + ", " + FIRST_ID + " + n, '"
                        + envName + "', CONCAT('" + (env == 0 ? "hy" : "sbx") + "', LPAD(HEX(" + FIRST_ID
                        + " + n), 13, '0'), '" + env + "'), '性能自检的应用', 'ERP-NC', '用友 NC', "
                        + "IF(n % 10 = 0, 'ROTATING', IF(n % 10 = 1, 'DISABLED', 'ENABLED')), 0, '', "
                        + "IF(n % 10 = 0, DATE_ADD(?, INTERVAL n DAY), NULL), IF(n % 10 = 1, 'ENTERPRISE', NULL), "
                        + "1, 1, ?, ? FROM " + NUMBERS, BASE, BASE, BASE);
            }
            // 密钥：每个正式应用一把现行的；前 400 个沙箱应用一把现行的
            admin.update("INSERT INTO " + t.secret() + " (secret_id, app_id, enterprise_id, env, secret_seq, status, "
                    + "secret_cipher, master_key_id, secret_tail, expires_at, created_by, created_at, updated_at) "
                    + "SELECT (" + FIRST_ID + " + n) * 1000 + 11, (" + FIRST_ID + " + n) * 1000 + 1, " + FIRST_ID
                    + " + n, 'PROD', 1, 'ACTIVE', REPEAT(X'5A', 96), 'local', 'abcd', DATE_ADD(?, INTERVAL 1 YEAR), "
                    + "1, ?, ? FROM " + NUMBERS, BASE, BASE, BASE);
            admin.update("INSERT INTO " + t.secret() + " (secret_id, app_id, enterprise_id, env, secret_seq, status, "
                    + "secret_cipher, master_key_id, secret_tail, expires_at, created_by, created_at, updated_at) "
                    + "SELECT (" + FIRST_ID + " + n) * 1000 + 21, (" + FIRST_ID + " + n) * 1000 + 2, " + FIRST_ID
                    + " + n, 'SANDBOX', 1, 'ACTIVE', REPEAT(X'5A', 96), 'local', 'abcd', "
                    + "DATE_ADD(?, INTERVAL 1 YEAR), 1, ?, ? FROM " + NUMBERS + " WHERE n < 400", BASE, BASE, BASE);

            // 忙的企业的调用日志：k 是第几次调用。10 次里 7 次是应用 A、2 次是应用 B（都是正式），1 次是沙箱
            for (int from = 0; from < BUSY_LOGS; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                admin.update(logInsert(t.log()) + "SELECT " + BUSY + ", IF(" + k + " % 10 = 9, 'SANDBOX', 'PROD'), "
                        + "DATE_ADD(?, INTERVAL " + k + " % 31 DAY), 7000000000000 + " + k + ", "
                        + "CASE WHEN " + k + " % 10 < 7 THEN " + BUSY_APP_A + " WHEN " + k + " % 10 < 9 THEN "
                        + BUSY_APP_B + " ELSE " + BUSY_APP_SANDBOX + " END, "
                        + "IF(" + k + " % 10 BETWEEN 7 AND 8, 'ERP-K3', 'ERP-NC'), "
                        + "DATE_ADD(DATE_ADD(?, INTERVAL " + k + " % 31 DAY), INTERVAL " + k + " SECOND), "
                        + "'POST /sales/batch', CONCAT('B', " + k + "), 120, IF(" + k + " % 50 = 0, 401, 200), "
                        + "IF(" + k + " % 50 = 0, 1002, 0), IF(" + k + " % 50 = 0, '签名错误', '成功'), "
                        + "IF(" + k + " % 50 = 0, 0, 1), '', 86, CONCAT('req-', " + k + "), ? FROM " + NUMBERS,
                        FROM, FROM.atStartOfDay(), BASE);
            }
            // 另外 250 家企业每家 20 行：一次写 500 行里是 25 家
            for (int from = 0; from < OTHER_ENTERPRISES * OTHER_LOGS_EACH; from += LOAD_BATCH) {
                String k = "(" + from + " + n)";
                String enterprise = "(" + FIRST_ID + " + FLOOR(" + k + " / " + OTHER_LOGS_EACH + "))";
                admin.update(logInsert(t.log()) + "SELECT " + enterprise + ", 'PROD', "
                        + "DATE_ADD(?, INTERVAL " + k + " % 31 DAY), 7100000000000 + " + k + ", " + enterprise
                        + " * 1000 + 1, 'ERP-NC', DATE_ADD(?, INTERVAL " + k + " % 31 DAY), 'POST /sales/batch', "
                        + "NULL, NULL, 200, 0, '成功', 1, '', 40, '', ? FROM " + NUMBERS,
                        FROM, FROM.atStartOfDay(), BASE);
            }
            return null;
        });
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        for (String table : List.of(t.app(), t.secret(), t.log())) {
            db.admin().execute("ANALYZE TABLE " + table);
        }
        report("造数据：应用 %d 行，密钥 %d 行，调用日志 %d 行（其中一家企业 %d 行）；一条语句最多 %d 行，单连接顺序写；共 %d 毫秒",
                count(t.app()), count(t.secret()), count(t.log()), BUSY_LOGS, LOAD_BATCH, loadMillis);
        assertThat(count(t.app())).isEqualTo(APP_ROWS);
        assertThat(count(t.secret())).isEqualTo(SECRET_ROWS);
        assertThat(count(t.log())).isEqualTo(LOG_ROWS);
    }

    private static String logInsert(String table) {
        return "INSERT INTO " + table + " (enterprise_id, env, call_date, call_id, app_id, source_system, called_at, "
                + "api, batch_no, row_count, http_status, result_code, result_message, success, hint_codes, "
                + "duration_ms, request_id, created_at) ";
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
            Files.write(target.resolve("access-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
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
        System.out.println("[接入应用性能自检] " + line);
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
        report("%s：%s；分区 %s；扫描 %d 行（上限 %d）；返回 %d 行；耗时中位数 %.1f 毫秒，9 次里最慢 %.1f 毫秒", name,
                String.join(" + ", scans), plan.partitions(), plan.scannedRows(), maxScanned, returned, median, slowest);
        report("    语句：%s", sql);

        plan.assertOk(SCAN_BUDGET);
        assertThat(plan.hasFullScan()).as(name + "：不能有全表扫描").isFalse();
        assertThat(plan.operators()).as(name + "：扫描方式")
                .anySatisfy(operator -> assertThat(operator.name()).endsWith(access));
        assertThat(plan.scannedRows()).as(name + "：扫描行数").isLessThanOrEqualTo(maxScanned);
        assertThat(median).as(name + "：耗时中位数（毫秒）").isLessThan(SQL_MILLIS);
        return plan;
    }

    @Test
    void 网关按应用标识读应用_唯一索引点查_读版本号也是() {
        String appKey = app.queryForObject("SELECT app_key FROM " + db.tables().app() + " WHERE app_id = ?",
                String.class, (FIRST_ID + 123) * 1000 + 1);
        // 唯一索引点查读两个键：索引上一个、行上一个
        check("按应用标识读应用（网关缓存没命中时）", "Point_Get", 2, apps.findByAppKeySql(), appKey);
        check("按应用标识读应用（没有这个应用）", "Point_Get", 2, apps.findByAppKeySql(), "hy00000000000000");
        assertThat(apps.findByAppKey(appKey)).isPresent();
        assertThat(apps.versionOf(appKey)).contains(1L);
    }

    @Test
    void 网关读一个应用还没失效的密钥_走应用和序号的唯一索引_只读这个应用的() {
        check("读一个应用还没失效的密钥", "IndexRangeScan", 4, secrets.liveSealedSql(), (FIRST_ID + 123) * 1000 + 1);
        assertThat(secrets.liveSealed((FIRST_ID + 123) * 1000 + 1)).hasSize(1);
    }

    @Test
    void 一家企业一个环境里的应用和现行密钥_都走以企业标识开头的索引() {
        check("一家企业一个环境里的应用", "IndexRangeScan", 4, apps.listSql(), FIRST_ID + 321, "PROD");
        check("一家企业一个环境里现行的密钥", "IndexRangeScan", 4, secrets.activeSql(), FIRST_ID + 321, "PROD");
    }

    @Test
    void 到期的轮换_走状态和结束时间的索引_只读到期的那几个() {
        // 轮换中的应用 100 个，并行期结束时间从第 0 天排到第 490 天；到第 30 天为止到期的是 n = 0、10、20、30 这四家的八个
        Plan plan = check("并行期已经到了的应用（一次最多 200 个）", "IndexRangeScan", 16, apps.dueRotationsSql(),
                BASE.plusDays(30), 200);
        assertThat(apps.dueRotations(BASE.plusDays(30), 200)).hasSize(8);
        assertThat(plan.scannedRows()).isLessThanOrEqualTo(16);
    }

    @Test
    void 调用日志_第一页和接着翻_主键范围扫描_只裁剪到两个月的分区_只读一页() {
        // 游标那一天里剩下的不够一页时，再到更早的日子里补，两次合起来正好一页
        List<AccessCallLog> page = logs.list(BUSY, AccessEnv.PROD, FROM, TO, null, null,
                List.of(LocalDate.of(2026, 11, 25), 7_000_000_000_050L), 21);
        assertThat(page).hasSize(21);
        assertThat(page.get(0).callDate()).isEqualTo(LocalDate.of(2026, 11, 25));
        assertThat(page.get(20).callDate()).isEqualTo(LocalDate.of(2026, 11, 24));

        // 一页 20 条，多取 1 条判断还有没有下一页；两个分区各自最多读一页
        Plan first = check("调用日志 第一页 20 条（这家企业正式环境一万多条）", "TableRangeScan", 42, logs.listSql(),
                BUSY, "PROD", FROM, TO, 21);
        assertThat(first.partitions()).containsExactlyInAnyOrder("p202611", "p202612");
        // 接着翻：先在游标那一天里从游标的位置往下读，不把那一天排在前面的行再读一遍
        check("调用日志 接着翻 20 条（游标那一天里接着读）", "TableRangeScan", 21, logs.listSameDaySql(),
                BUSY, "PROD", LocalDate.of(2026, 11, 25), 7_000_000_006_000L, 21);
        check("调用日志 一页 100 条（最大的一页）", "TableRangeScan", 202, logs.listSql(), BUSY, "PROD", FROM, TO, 101);
        check("调用日志 沙箱环境第一页", "TableRangeScan", 42, logs.listSql(), BUSY, "SANDBOX", FROM, TO, 21);
        check("调用日志 只有 20 条的企业", "TableRangeScan", 20, logs.listSql(), FIRST_ID + 77, "PROD", FROM, TO, 21);
        check("调用日志 只看 12 月的（只落在一个分区）", "TableRangeScan", 21, logs.listSql(), BUSY, "PROD",
                LocalDate.of(2026, 12, 1), TO, 21).partitions().forEach(p -> assertThat(p).isEqualTo("p202612"));
    }

    @Test
    void 调用日志_只看失败的_走成功标记的索引_不用把成功的都读一遍() {
        // 正式环境一万多条里失败的两百来条：读的行数和页的大小相当，不和总行数相当
        check("调用日志 只看失败的 第一页 20 条", "IndexRangeScan", 84, logs.listByResultSql(),
                BUSY, "PROD", FROM, TO, 0, 21);
        // 游标那一天里剩下的不到两百行、失败的只有几行：优化器按主键把这一天剩下的读完再滤，没走成功标记的索引。
        // 读的行数以“这家企业这一天排在游标后面的行”为上限（这里一天三百多行）；一天的行数多了统计信息会让它改走索引
        check("调用日志 只看失败的 接着翻（游标那一天里接着读）", "Scan", 400, logs.listByResultSameDaySql(),
                BUSY, "PROD", LocalDate.of(2026, 11, 25), 7_000_000_006_000L, 0, 21);
        // 成功的占绝大多数，优化器直接按主键读再滤掉失败的，也只读一页多一点
        check("调用日志 只看成功的 第一页 20 条", "Scan", 84, logs.listByResultSql(),
                BUSY, "PROD", FROM, TO, 1, 21);
    }

    @Test
    void 调用日志_按应用筛选_按应用加成功失败筛选_扫描行数都在一万以内() {
        check("调用日志 按应用（占这家企业两成的那个）第一页 20 条", "Scan", 2_000, logs.listByAppSql(),
                BUSY, "PROD", FROM, TO, BUSY_APP_B, 21);
        check("调用日志 按应用 接着翻（游标那一天里接着读）", "Scan", 2_000, logs.listByAppSameDaySql(),
                BUSY, "PROD", LocalDate.of(2026, 11, 25), 7_000_000_006_000L, BUSY_APP_B, 21);
        check("调用日志 按应用加只看失败的", "Scan", 2_000, logs.listByAppResultSql(),
                BUSY, "PROD", FROM, TO, BUSY_APP_A, 0, 21);
        check("调用日志 按应用加只看失败的 接着翻（游标那一天里接着读）", "Scan", 2_000,
                logs.listByAppResultSameDaySql(),
                BUSY, "PROD", LocalDate.of(2026, 11, 25), 7_000_000_006_000L, BUSY_APP_A, 0, 21);
    }

    @Test
    void 应用清单上的最近调用时间_走应用的索引_每个分区只读一行() {
        check("一个应用最近一次调用的时间", "IndexRangeScan", 4, logs.lastCalledSql(), BUSY, BUSY_APP_A, FROM, TO);
        assertThat(logs.lastCalledAt(BUSY, BUSY_APP_A, FROM, TO)).isPresent();
        assertThat(logs.lastCalledAt(BUSY, 1L, FROM, TO)).isEmpty();
    }

    @Test
    void 调用日志_一页一页翻到头_每一页耗时差不多_不重不漏() {
        List<Long> ids = new ArrayList<>();
        List<Object> after = null;
        long slowest = 0;
        int pages = 0;
        while (true) {
            long started = System.nanoTime();
            List<AccessCallLog> rows = logs.list(BUSY, AccessEnv.SANDBOX, FROM, TO, null, null, after, 101);
            slowest = Math.max(slowest, System.nanoTime() - started);
            pages++;
            List<AccessCallLog> page = rows.size() > 100 ? rows.subList(0, 100) : rows;
            page.forEach(row -> ids.add(row.callId()));
            if (rows.size() <= 100) {
                break;
            }
            AccessCallLog last = page.get(page.size() - 1);
            after = List.of(last.callDate(), last.callId());
        }
        report("调用日志 沙箱环境 %d 条翻到头：%d 页，最慢的一页 %.1f 毫秒", ids.size(), pages, slowest / 1_000_000.0);
        assertThat(ids).hasSize(BUSY_LOGS / 10).doesNotHaveDuplicates();
        assertThat(pages).isEqualTo(BUSY_LOGS / 10 / 100);
        assertThat(slowest / 1_000_000.0).isLessThan(SQL_MILLIS);
    }
}
