package com.sdp.audit.persistence.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.audit.AuditDigest;
import com.sdp.audit.AuditRow;
import com.sdp.audit.ChainedAppender;
import com.sdp.audit.DefaultAuditLogger;
import com.sdp.audit.QueryAuditRow;
import com.sdp.common.app.SdpApp;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.id.IdGenerator;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Operator;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 性能自检：审计日志页以后要用的几种查法，在真的 TiDB 上、几万行数据上，
 * 都走范围扫描、只碰用得到的月分区、扫描行数在预算内；顺带量一下批量写入和单次留痕的耗时。
 *
 * <p>数据写在和正式表结构相同的临时表里（it_audit_ 开头），写入和查询都用业务后台服务的真实账号。
 * 计划和耗时会写到 target/audit-perf-report.txt，方便写汇报时引用。
 * 这里的查询语句是给检索接口（T-M7-02）打的样：它们证明现在的主键和三个索引够用。
 */
@SdpIntegrationTest
class AuditQueryPlanIT {

    private static final String LOG_TABLE = "it_audit_plan_log";
    private static final String QUERY_TABLE = "it_audit_plan_query";

    private static final long FIRST_ENTERPRISE = 9_410_001L;
    private static final int ENTERPRISES = 300;
    private static final int ROWS_PER_ENTERPRISE = 160;
    private static final int PLATFORM_ROWS = 12_000;
    private static final long FIRST_UPSTREAM = 9_420_001L;
    private static final int UPSTREAMS = 40;
    private static final int QUERIES_PER_UPSTREAM = 1_000;

    /** 数据铺在 2026-11、2026-12、2027-01 三个月分区里。 */
    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 11, 1);
    private static final int DAYS = 92;
    private static final LocalDate DEC_FROM = LocalDate.of(2026, 12, 1);
    private static final LocalDate DEC_TO = LocalDate.of(2027, 1, 1);

    private static final AuditAction[] ACTIONS = AuditAction.values();
    private static final AtomicLong NEXT_ID = new AtomicLong(System.currentTimeMillis() * 1000);
    private static final List<String> REPORT = new ArrayList<>();

    private static JdbcTemplate admin;
    private static JdbcTemplate app;
    private static ExplainGuard guard;

    @BeforeAll
    static void loadData() {
        admin = AuditItDb.admin();
        app = AuditItDb.as(SdpApp.BIZ_API);
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        AuditItDb.createAuditLogLike(LOG_TABLE);
        AuditItDb.createQueryAuditLike(QUERY_TABLE);

        List<AuditRow> logRows = logRows();
        long logMillis = appendInBatches(new ChainedAppender<>(NEXT_ID::incrementAndGet, AuditDigest::of,
                new JdbcAuditLogStore(app, AuditItDb.transaction(app), LOG_TABLE), Duration.ofSeconds(10)),
                logRows, 1000);
        report("批量写入 操作审计：%d 行，每批 1000 行一个事务，共 %d 毫秒，每秒 %d 行", logRows.size(), logMillis,
                logRows.size() * 1000L / Math.max(1, logMillis));

        List<QueryAuditRow> queryRows = queryRows();
        long queryMillis = appendInBatches(new ChainedAppender<>(NEXT_ID::incrementAndGet, AuditDigest::of,
                new JdbcQueryAuditStore(app, AuditItDb.transaction(app), QUERY_TABLE), Duration.ofSeconds(10)),
                queryRows, 500);
        report("批量写入 查询审计：%d 行，每批 500 行一个事务（默认的攒批大小），共 %d 毫秒，每秒 %d 行", queryRows.size(),
                queryMillis, queryRows.size() * 1000L / Math.max(1, queryMillis));

        admin.execute("ANALYZE TABLE " + LOG_TABLE);
        admin.execute("ANALYZE TABLE " + QUERY_TABLE);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + LOG_TABLE, Long.class))
                .isEqualTo((long) ENTERPRISES * ROWS_PER_ENTERPRISE + PLATFORM_ROWS);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + QUERY_TABLE, Long.class))
                .isEqualTo((long) UPSTREAMS * QUERIES_PER_UPSTREAM);
        // 写入耗时只设一个很宽的上限，防的是“慢了一个数量级”；实际数字看报告
        assertThat(logMillis).as("6 万行操作审计的写入耗时").isLessThan(120_000);
        assertThat(queryMillis).as("4 万行查询审计的写入耗时").isLessThan(120_000);
    }

    @AfterAll
    static void dropTablesAndWriteReport() {
        AuditItDb.drop(LOG_TABLE);
        AuditItDb.drop(QUERY_TABLE);
        try {
            Path target = Path.of("target");
            Files.createDirectories(target);
            Files.write(target.resolve("audit-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------------------------------------------------------------- 造数据

    private static <T> long appendInBatches(ChainedAppender<T> appender, List<T> rows, int batch) {
        long started = System.nanoTime();
        for (int from = 0; from < rows.size(); from += batch) {
            appender.append(rows.subList(from, Math.min(rows.size(), from + batch)));
        }
        return (System.nanoTime() - started) / 1_000_000;
    }

    /** 300 家企业各 160 行，加上 0 号企业（平台人员和系统任务）1.2 万行：共 6 万行。 */
    private static List<AuditRow> logRows() {
        List<AuditRow> rows = new ArrayList<>();
        for (int e = 0; e < ENTERPRISES; e++) {
            long enterprise = FIRST_ENTERPRISE + e;
            for (int j = 0; j < ROWS_PER_ENTERPRISE; j++) {
                int op = j / 2;
                rows.add(logRow(enterprise, FIRST_DAY.plusDays((e * 7L + op) % DAYS), "USER", "DOWNSTREAM",
                        1000L * (e + 1) + op % 8, enterprise, ACTIONS[op % ACTIONS.length], j));
            }
        }
        for (int k = 0; k < PLATFORM_ROWS; k++) {
            // 一次操作两行（开始、结果）：同一天、同一个人、同一个动作
            int op = k / 2;
            boolean system = op % 21 == 0;
            long target = op % 5 == 0 ? 0L : FIRST_ENTERPRISE + op % ENTERPRISES;
            // 和实际情况一样不均匀：十次里七次是登录，其余的动作轮着来，每一种都很少
            AuditAction action = op % 10 < 7 ? AuditAction.LOGIN : ACTIONS[op % ACTIONS.length];
            rows.add(logRow(0L, FIRST_DAY.plusDays(op % DAYS), system ? "SYSTEM" : "USER",
                    system ? "SYSTEM" : "PLATFORM", system ? 0L : 500L + op % 21, target, action, k));
        }
        return rows;
    }

    private static AuditRow logRow(long enterprise, LocalDate date, String actorType, String side, long user,
            long target, AuditAction action, int n) {
        long id = NEXT_ID.incrementAndGet();
        // 相邻两行是同一次操作的“开始”和“结果”，用同一个操作标识
        long opId = n % 2 == 0 ? id : id - 1;
        return new AuditRow(enterprise, date, id, opId, date.atTime(8 + n % 10, n % 60, n % 60), n % 2 == 0
                ? "STARTED" : "SUCCESS", action.category().name(), action.name(), actorType, side, user,
                "it-user-" + user, "ENT_ADMIN", target, "PARAM", "P-" + n % 50, "性能自检用的行，不是真的操作", "季度复核",
                "T-" + n, "{\"最少企业数\":\"5\"}", "{\"最少企业数\":\"6\"}", null, null, "req-" + id, "10.0.0.8",
                "sdp-biz-api");
    }

    /** 40 家上游企业各 1000 次查询：共 4 万行。每 10 次有 1 次含价格，每 50 次有 1 次是导出。 */
    private static List<QueryAuditRow> queryRows() {
        List<QueryAuditRow> rows = new ArrayList<>();
        for (int e = 0; e < UPSTREAMS; e++) {
            long enterprise = FIRST_UPSTREAM + e;
            for (int j = 0; j < QUERIES_PER_UPSTREAM; j++) {
                long id = NEXT_ID.incrementAndGet();
                LocalDate date = FIRST_DAY.plusDays((e * 3L + j) % DAYS);
                boolean export = j % 50 == 0;
                rows.add(new QueryAuditRow(enterprise, date, id, date.atTime(8 + j % 10, j % 60, j % 60), "SUCCESS",
                        export ? "EXPORT" : j % 7 == 0 ? "DASHBOARD" : "MULTIDIM_QUERY", j % 10 == 0, "USER",
                        "UPSTREAM", 2000L * (e + 1) + j % 10, "it-user", "UP_ANALYST", 77L, "MV-12", 3,
                        "REGION_SALES", "{\"view\":\"REGION_SALES\",\"metrics\":[\"SALES_VOLUME\"],"
                                + "\"dimensions\":[\"REGION\",\"CATEGORY\"],\"granularity\":\"MONTH\","
                                + "\"dateFrom\":\"2026-09-01\",\"dateTo\":\"2026-11-30\",\"filters\":{}}",
                        120, 18, "{\"DOMINANCE\":3,\"TOO_FEW_ENTERPRISES\":15}", export ? 102 : null,
                        export ? "EXP-" + id : "", null, "req-" + id, "10.0.0.9", "sdp-upstream-api"));
            }
        }
        return rows;
    }

    // ---------------------------------------------------------------- 检查计划

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[审计性能自检] " + line);
    }

    /**
     * 看一条查询的计划：没有全表扫描、只碰指定的分区、用的是指定的扫描方式、扫描行数在预算内。
     *
     * @param access 期望的扫描方式，写成“算子名”或“算子名:索引名”；写 RangeScan 表示主键或索引的范围扫描都行
     */
    private static Plan check(String name, long budget, Set<String> partitions, String access, String sql,
            Object... args) {
        Plan plan = guard.analyze(sql, args);
        long[] nanos = new long[5];
        int returned = 0;
        for (int i = 0; i < nanos.length; i++) {
            long started = System.nanoTime();
            returned = app.queryForList(sql, args).size();
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        List<String> scans = plan.operators().stream().filter(Operator::isScan)
                .map(operator -> operator.name() + "(" + operator.accessObject() + ")").toList();
        report("%s：%s；分区 %s；扫描 %d 行（预算 %d）；返回 %d 行；耗时中位数 %.1f 毫秒", name, String.join(" + ", scans),
                plan.partitions(), plan.scannedRows(), budget, returned, nanos[nanos.length / 2] / 1_000_000.0);

        plan.assertOk(budget);
        assertThat(plan.hasFullScan()).as(name + "：不能有全表扫描").isFalse();
        assertThat(plan.partitions()).as(name + "：只碰用得到的月分区").isEqualTo(partitions);
        String[] expected = access.split(":");
        assertThat(plan.operators()).as(name + "：扫描方式").anySatisfy(operator -> {
            assertThat(operator.name()).endsWith(expected[0]);
            if (expected.length > 1) {
                assertThat(operator.accessObject()).contains("index:" + expected[1]);
            }
        });
        return plan;
    }

    private static final String LOG_COLUMNS = "audit_id, audit_date, occurred_at, outcome, category, action, "
            + "actor_user_id, actor_name, target_enterprise_id, object_type, object_id, summary, request_id";
    private static final String NEWEST_FIRST = " ORDER BY audit_date DESC, audit_id DESC LIMIT 50";
    private static final Set<String> DECEMBER = Set.of("p202612");
    private static final long ONE_ENTERPRISE = FIRST_ENTERPRISE + 7;

    @Test
    void 按企业加时间范围查_走主键的范围扫描_只碰一个月分区() {
        check("企业 + 时间范围（一家企业的 12 月，最新 50 行）", 200, DECEMBER, "TableRangeScan",
                "SELECT " + LOG_COLUMNS + " FROM " + LOG_TABLE
                        + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ?" + NEWEST_FIRST,
                ONE_ENTERPRISE, DEC_FROM, DEC_TO);
    }

    @Test
    void 平台人员和系统任务那一桶行数多_按时间倒序取一页_只扫一页多一点() {
        // 0 号企业 12 月有四千来行。取最新 50 行不能把它们全扫一遍
        check("平台桶（enterprise_id = 0）+ 时间范围（12 月，最新 50 行）", 200, DECEMBER, "TableRangeScan",
                "SELECT " + LOG_COLUMNS + " FROM " + LOG_TABLE
                        + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ?" + NEWEST_FIRST,
                0L, DEC_FROM, DEC_TO);
    }

    @Test
    void 往下翻页用上一页最后一行的位置接着取_不用越翻越慢的偏移量() {
        LocalDate day = LocalDate.of(2026, 12, 16);
        Long lastId = admin.queryForObject("SELECT MIN(audit_id) FROM " + LOG_TABLE
                + " WHERE enterprise_id = 0 AND audit_date = ?", Long.class, day);

        check("平台桶翻页（从 12 月 16 日的某一行接着往前取 50 行）", 400, DECEMBER, "TableRangeScan",
                "SELECT " + LOG_COLUMNS + " FROM " + LOG_TABLE
                        + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date <= ?"
                        + " AND (audit_date < ? OR audit_id < ?)" + NEWEST_FIRST,
                0L, DEC_FROM, day, day, lastId);
    }

    @Test
    void 跨两个月查_只碰这两个月的分区() {
        check("企业 + 时间范围（跨 11 月、12 月，最新 50 行）", 300, Set.of("p202611", "p202612"), "TableRangeScan",
                "SELECT " + LOG_COLUMNS + " FROM " + LOG_TABLE
                        + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ?" + NEWEST_FIRST,
                ONE_ENTERPRISE, LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 15));
    }

    @Test
    void 按操作人加时间范围查_走操作人索引_只读一页() {
        // 这个人 12 月有近两百行。索引以行标识结尾，取最新 50 行顺着索引读 50 条、回表 50 行就够了
        check("操作人 + 时间范围（平台桶里一个人的 12 月，最新 50 行）", 150, DECEMBER, "IndexRangeScan:idx_actor",
                "SELECT " + LOG_COLUMNS + " FROM " + LOG_TABLE
                        + " WHERE enterprise_id = ? AND actor_user_id = ? AND audit_date >= ? AND audit_date < ?"
                        + NEWEST_FIRST,
                0L, 505L, DEC_FROM, DEC_TO);
    }

    @Test
    void 按操作类型加时间范围查_走操作类型索引只读一页_不走索引时最多扫这家企业这段时间() {
        String where = " FROM " + LOG_TABLE
                + " WHERE enterprise_id = ? AND category = ? AND audit_date >= ? AND audit_date < ?" + NEWEST_FIRST;

        // 少见的类型（12 月四千来行里只有九十来行），指定走操作类型索引：顺着索引读一页
        check("操作类型 + 时间范围（平台桶里“密钥操作”的 12 月，最新 50 行，指定走操作类型索引）", 150, DECEMBER,
                "IndexRangeScan:idx_category",
                "SELECT /*+ USE_INDEX(" + LOG_TABLE + ", idx_category) */ " + LOG_COLUMNS + where,
                0L, "KEY_OPERATION", DEC_FROM, DEC_TO);
        // 同一条查询不指定索引：优化器按全表的统计估这个类型有多常见。这个类型在别的企业里常见、在这一桶里少见时，
        // 它会估错，挑“顺着主键倒着读、边读边筛”。这时最多把这家企业这段时间的行扫一遍，不会更多。
        // 检索接口（T-M7-02）按类型筛选时可以像上面那样指定索引
        check("操作类型 + 时间范围（同上，不指定索引，由优化器挑）", 5_000, DECEMBER, "RangeScan",
                "SELECT " + LOG_COLUMNS + where, 0L, "KEY_OPERATION", DEC_FROM, DEC_TO);
        // 常见的类型（占七成）：怎么走都只读一页多一点
        check("操作类型 + 时间范围（平台桶里“登录”的 12 月，最新 50 行）", 200, DECEMBER, "RangeScan",
                "SELECT " + LOG_COLUMNS + where, 0L, "LOGIN", DEC_FROM, DEC_TO);
    }

    @Test
    void 数据使用透明账本_平台的人动过某家企业的数据_走被操作企业索引() {
        check("被操作企业 + 时间范围（平台桶里动过某家企业的，11 月和 12 月）", 150, Set.of("p202611", "p202612"),
                "IndexRangeScan:idx_target",
                "SELECT " + LOG_COLUMNS + " FROM " + LOG_TABLE
                        + " WHERE enterprise_id = ? AND target_enterprise_id = ? AND audit_date >= ? AND audit_date < ?"
                        + NEWEST_FIRST,
                0L, ONE_ENTERPRISE, FIRST_DAY, DEC_TO);
    }

    @Test
    void 取一次操作的开始行和结果行_在这家企业这两天的范围里找() {
        LocalDate day = LocalDate.of(2026, 12, 16);
        Long opId = admin.queryForObject("SELECT MIN(op_id) FROM " + LOG_TABLE
                + " WHERE enterprise_id = 0 AND audit_date = ?", Long.class, day);
        // 结果行可能落在开始行的第二天（操作跨了零点），所以日期范围是“开始那天和后一天”
        String sql = " FROM " + LOG_TABLE + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date <= ?"
                + " AND op_id = ? ORDER BY audit_date, audit_id LIMIT 10";

        check("一次操作的各行（平台桶两天里按操作标识找）", 500, DECEMBER, "TableRangeScan", "SELECT " + LOG_COLUMNS + sql,
                0L, day, day.plusDays(1), opId);

        assertThat(app.queryForList("SELECT outcome" + sql, String.class, 0L, day, day.plusDays(1), opId))
                .containsExactly("STARTED", "SUCCESS");
    }

    @Test
    void 数一个时间范围里有多少行_扫的就是这个范围_不会更多() {
        check("计数（平台桶 12 月的总行数）", 5_000, DECEMBER, "TableRangeScan",
                "SELECT COUNT(*) FROM " + LOG_TABLE
                        + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ?",
                0L, DEC_FROM, DEC_TO);
    }

    // ---------------------------------------------------------------- 查询审计

    private static final String QUERY_COLUMNS = "audit_id, audit_date, occurred_at, channel, includes_price, "
            + "actor_user_id, view_code, hit_cells, masked_cells, export_no, request_id";
    private static final long ONE_UPSTREAM = FIRST_UPSTREAM + 3;

    @Test
    void 查询审计_按企业加时间范围查() {
        check("查询审计：企业 + 时间范围（一家上游的 12 月，最新 50 行）", 200, DECEMBER, "TableRangeScan",
                "SELECT " + QUERY_COLUMNS + " FROM " + QUERY_TABLE
                        + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ?" + NEWEST_FIRST,
                ONE_UPSTREAM, DEC_FROM, DEC_TO);
    }

    @Test
    void 查询审计_单独筛出含价格的查询和导出_在这家企业的时间范围里筛() {
        // SEC-11：含价格的单独筛得出来。没有为它单建索引，是在“企业 + 时间”的范围里过滤，扫的行数不超过这个范围
        check("查询审计：只看含价格的（一家上游的 12 月）", 600, DECEMBER, "TableRangeScan",
                "SELECT " + QUERY_COLUMNS + " FROM " + QUERY_TABLE
                        + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? AND includes_price = 1"
                        + NEWEST_FIRST,
                ONE_UPSTREAM, DEC_FROM, DEC_TO);
        check("查询审计：只看导出（一家上游的 12 月）", 600, DECEMBER, "TableRangeScan",
                "SELECT " + QUERY_COLUMNS + " FROM " + QUERY_TABLE
                        + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? AND channel = ?"
                        + NEWEST_FIRST,
                ONE_UPSTREAM, DEC_FROM, DEC_TO, "EXPORT");
    }

    @Test
    void 查询审计_按账号加时间范围查_走账号索引() {
        check("查询审计：账号 + 时间范围（一个账号的 12 月，最新 50 行）", 150, DECEMBER, "IndexRangeScan:idx_actor",
                "SELECT " + QUERY_COLUMNS + " FROM " + QUERY_TABLE
                        + " WHERE enterprise_id = ? AND actor_user_id = ? AND audit_date >= ? AND audit_date < ?"
                        + NEWEST_FIRST,
                ONE_UPSTREAM, 2000L * 4 + 3, DEC_FROM, DEC_TO);
    }

    // ---------------------------------------------------------------- 单次留痕的耗时

    @Test
    void 记一次操作要写两行_量一下给业务操作加了多少耗时() {
        IdGenerator ids = NEXT_ID::incrementAndGet;
        DefaultAuditLogger logger = new DefaultAuditLogger(ids, new ChainedAppender<>(ids::nextId, AuditDigest::of,
                new JdbcAuditLogStore(app, AuditItDb.transaction(app), LOG_TABLE), Duration.ofSeconds(3)),
                Clock.system(AuditItDb.ZONE), "sdp-biz-api");
        RequestContext.setCurrentUser(new CurrentUser(77L, 9_419_999L, PortalSide.DOWNSTREAM, Set.of("ENT_ADMIN")));
        try {
            int times = 200;
            long[] nanos = new long[times];
            for (int i = 0; i < times; i++) {
                long started = System.nanoTime();
                logger.run(AuditEvent.of(AuditAction.PARAM_CHANGE).object("PARAM", "P-1").summary("性能自检").build(),
                        operation -> { });
                nanos[i] = System.nanoTime() - started;
            }
            Arrays.sort(nanos);
            double average = Arrays.stream(nanos).average().orElse(0) / 1_000_000.0;
            double p95 = nanos[times * 95 / 100] / 1_000_000.0;
            report("单次留痕（开始行 + 结果行，各一个事务）：%d 次，平均 %.1f 毫秒，95%% 在 %.1f 毫秒以内，最慢 %.1f 毫秒", times,
                    average, p95, nanos[times - 1] / 1_000_000.0);
            // 只防“慢了一个数量级”；实际数字看报告
            assertThat(p95).as("单次留痕的耗时").isLessThan(500.0);
        } finally {
            RequestContext.clear();
        }
    }
}
