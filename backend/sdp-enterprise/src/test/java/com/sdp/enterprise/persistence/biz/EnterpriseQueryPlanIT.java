package com.sdp.enterprise.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.enterprise.DownstreamEnterprise;
import com.sdp.enterprise.DownstreamEnterpriseFilter;
import com.sdp.enterprise.EnterpriseItDb;
import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.status.SectorStatus;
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
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * 性能自检：在一批企业的临时表上，看本模块每一条查询的执行计划（实际执行，取实际扫描行数）和耗时。
 * 对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行；普通接口 P95 不超过 500 毫秒。
 * 计划和耗时写到 target/enterprise-perf-report.txt，写汇报时引用。
 *
 * <p>规模：平时的 verify 里是 2 万家企业（五张临时表合起来约 6 万行）。20 万家只在手工触发时跑，
 * 命令行加 {@code -Dsdp.perf.enterprises=200000}（写法见 backend/README.md 的“企业与购买主体”一节）。
 * 共用测试环境的 TiKV 内存上限是 3 GB，以前每次 verify 都用一条语句灌 20 万行，把它撑到重启过，所以：
 * 平时不要调大规模；造数据一条语句最多写 {@value #LOAD_BATCH} 行，在一个连接上一条一条顺序写；跑完删表。
 *
 * <p>数据（企业总数记作 N，i 从 0 到 N 减 1，企业标识是 1000000 加 i；括号里是 N 等于 2 万、20 万时的数）：
 * 每 40 家里 1 家只有上游身份（500、5000 家，各有一个购买主体），其余（19500、195000 家）是下游企业；
 * 名称是“城市＋钢贸＋六位序号＋有限公司”，20 个城市轮着来，所以“上海”开头的占二十分之一（1000、1 万家）；
 * 板块状态按 i 除以 100 的余数分：0 至 79 正常，80 至 89 入驻中，90 至 95 已暂停，96 退出冷静期，97 至 99 已退出；
 * 入驻来源：余数是 7 的是平台运营邀请（百里挑一），其余三种轮着来；
 * 每家下游企业一条已发出的状态变更事件，另有 N 除以 4000 条待发出（5、50 条）；
 * 已生效的归并关系：一个购买主体下有 195 家，另外每 400 家里有 1 家（共 244、694 条）。
 *
 * <p>每一条查询该走哪个索引、扫描多少行以内、多少毫秒以内，这些断言不随规模变。只有两处的期望值跟着 N 算：
 * 数据里各类企业的个数，以及“名称加一个一家都没有的状态”要翻几次才翻到头（候选是 N 除以 20 个，一次看 2000 个）。
 */
@SdpIntegrationTest
class EnterpriseQueryPlanIT {

    /** 规模的系统属性名。 */
    static final String SCALE_PROPERTY = "sdp.perf.enterprises";

    /** 平时的规模，也是允许的最小规模（再小，下面几处“翻五页”“翻到中间”的数据就不够了）。 */
    static final int DAILY_ENTERPRISES = 20_000;

    /** 手工触发时允许的最大规模。 */
    static final int MAX_ENTERPRISES = 200_000;

    /** 造数据时一条语句最多写多少行。 */
    static final int LOAD_BATCH = 500;

    /** 一次列表请求最多看多少个候选，同 EnterpriseQueries 里的上限。 */
    private static final int MAX_SCAN = 2000;

    private static final int ENTERPRISES = scale();
    private static final long FIRST_ID = 1_000_000;
    private static final long FIRST_BUYER = 7_000_000;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_ent_perf_num");
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 1, 8, 0);

    /** 在线交易类 SQL 的扫描预算和耗时上限。 */
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final double API_P95_MILLIS = 500;

    private static final List<String> REPORT = new ArrayList<>();

    /** 序号在中间的一家下游企业（除以 40 余 17）。 */
    private static final int PROBE = ENTERPRISES / 2 + 457;

    /** “上海”开头的企业有多少家。 */
    private static final int SHANGHAI = ENTERPRISES / 20;

    private static EnterpriseItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcEnterpriseStore enterprises;
    private static JdbcSectorStatusStore statuses;
    private static JdbcSectorStatusEventStore events;
    private static JdbcBuyerStore buyers;
    private static EnterpriseQueries queries;

    @BeforeAll
    static void loadData() {
        db = EnterpriseItDb.create("it_ent_perf_");
        app = db.app();
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        EnterpriseTables t = db.tables();
        enterprises = new JdbcEnterpriseStore(app, t);
        statuses = new JdbcSectorStatusStore(app, t);
        events = new JdbcSectorStatusEventStore(app, t);
        buyers = new JdbcBuyerStore(app, t);
        queries = new EnterpriseQueries(enterprises, statuses);

        long started = System.nanoTime();
        // 整个造数据的过程只占一个连接，语句一条跑完再跑下一条，每条各自提交
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));
            for (int from = 0; from < ENTERPRISES; from += LOAD_BATCH) {
                loadBatch(admin, t, from);
            }
            return null;
        });
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        for (String table : List.of(t.enterprise(), t.status(), t.event(), t.buyer(), t.member())) {
            db.admin().execute("ANALYZE TABLE " + table);
        }
        report("规模：%d 家企业（%s）", ENTERPRISES, ENTERPRISES == DAILY_ENTERPRISES ? "平时的规模"
                : "手工触发，-D" + SCALE_PROPERTY + "=" + ENTERPRISES);
        report("造数据：企业档案 %d 行，板块状态 %d 行，状态变更事件 %d 行，购买主体 %d 行，归并关系 %d 行；"
                + "一条语句最多 %d 行，单连接顺序写；共 %d 毫秒",
                count(t.enterprise()), count(t.status()), count(t.event()), count(t.buyer()), count(t.member()),
                LOAD_BATCH, loadMillis);
        assertThat(count(t.enterprise())).isEqualTo(ENTERPRISES);
        assertThat(count(t.status())).isEqualTo(ENTERPRISES / 40 * 39);
        assertThat(count(t.event())).isEqualTo(ENTERPRISES / 40 * 39 + ENTERPRISES / 4000);
        assertThat(count(t.buyer())).isEqualTo(ENTERPRISES / 40);
        assertThat(count(t.member())).isEqualTo(195 + ENTERPRISES / 400 - 1);
    }

    /** 读规模。只认 2 万到 20 万之间、4000 的整倍数（数据的分布按 40、100、400、4000 取余数，要整除才对得上）。 */
    private static int scale() {
        int enterprises = Integer.getInteger(SCALE_PROPERTY, DAILY_ENTERPRISES);
        if (enterprises < DAILY_ENTERPRISES || enterprises > MAX_ENTERPRISES || enterprises % 4000 != 0) {
            throw new IllegalArgumentException("-D" + SCALE_PROPERTY + " 要在 " + DAILY_ENTERPRISES + " 到 "
                    + MAX_ENTERPRISES + " 之间，是 4000 的整倍数：" + enterprises);
        }
        return enterprises;
    }

    /** 写序号从 from 起的 {@value #LOAD_BATCH} 家企业和它们的状态、事件、购买主体、归并关系：六条语句，每条最多这么多行。 */
    private static void loadBatch(JdbcTemplate admin, EnterpriseTables t, int from) {
        String all = "(SELECT " + from + " + n AS i FROM " + NUMBERS + ") t";
        admin.update("INSERT INTO " + t.enterprise() + " (enterprise_id, name, credit_code, upstream_identity, "
                + "downstream_identity, enterprise_type, source, joined_at, certified_at, cert_synced_at, "
                + "profile_version, created_at, updated_at) SELECT " + FIRST_ID + " + i, "
                + "CONCAT(ELT(i % 20 + 1, '上海', '北京', '天津', '重庆', '唐山', '邯郸', '无锡', '苏州', '杭州', '宁波', "
                + "'济南', '青岛', '郑州', '武汉', '长沙', '广州', '佛山', '成都', '西安', '沈阳'), '钢贸', LPAD(i, 6, '0'), "
                + "'有限公司'), CONCAT('91T', LPAD(i, 15, '0')), IF(i % 40 = 0, 1, 0), IF(i % 40 = 0, 0, 1), "
                + "'UNDETERMINED', CASE WHEN i % 100 = 7 THEN 'PLATFORM_INVITE' WHEN i % 3 = 0 THEN 'MILL_REFERRAL' "
                + "WHEN i % 3 = 1 THEN 'AGENT_REFERRAL' ELSE 'SELF_REGISTERED' END, ?, ?, ?, 1, ?, ? FROM " + all,
                BASE, BASE, BASE, BASE, BASE);
        admin.update("INSERT INTO " + t.status() + " (enterprise_id, status, status_version, status_changed_at, "
                + "paused_by, exit_requested_at, cooling_off_ends_at, created_at, updated_at) SELECT " + FIRST_ID
                + " + i, CASE WHEN i % 100 < 80 THEN 'NORMAL' WHEN i % 100 < 90 THEN 'ONBOARDING' "
                + "WHEN i % 100 < 96 THEN 'PAUSED' WHEN i % 100 = 96 THEN 'EXITING' ELSE 'EXITED' END, 1, ?, "
                + "IF(i % 100 BETWEEN 90 AND 95, 'ENTERPRISE', NULL), IF(i % 100 >= 96, ?, NULL), "
                + "IF(i % 100 >= 96, DATE_ADD(?, INTERVAL (i DIV 100) % 14 DAY), NULL), ?, ? FROM " + all
                + " WHERE i % 40 <> 0", BASE, BASE, BASE, BASE, BASE);
        admin.update("INSERT INTO " + t.event() + " (enterprise_id, status_version, event_id, transition, from_status, "
                + "to_status, actor_type, occurred_at, dispatch_state, dispatch_attempts, dispatched_at) SELECT "
                + FIRST_ID + " + i, 1, 5000000000 + i, 'ADMIT', NULL, 'ONBOARDING', 'OPERATOR', ?, 1, 1, ? FROM " + all
                + " WHERE i % 40 <> 0", BASE, BASE);
        admin.update("INSERT INTO " + t.event() + " (enterprise_id, status_version, event_id, transition, from_status, "
                + "to_status, actor_type, occurred_at, dispatch_state, dispatch_attempts) SELECT " + FIRST_ID
                + " + i, 2, 6000000000 + i, 'FIRST_VALID_REPORT', 'ONBOARDING', 'NORMAL', 'SYSTEM', ?, 0, 0 FROM "
                + all + " WHERE i % 4000 = 1", BASE);
        admin.update("INSERT INTO " + t.buyer() + " (buyer_id, buyer_type, name, principal_enterprise_id, status, "
                + "version, created_at, updated_at) SELECT " + FIRST_BUYER + " + i, 'SINGLE', "
                + "CONCAT('钢铁集团', LPAD(i, 6, '0')), " + FIRST_ID + " + i, 'ACTIVE', 1, ?, ? FROM " + all
                + " WHERE i % 40 = 0", BASE, BASE);
        // 归并关系：序号 1 至 199 的下游企业都归到第一个购买主体下（195 家）；后面每 400 家里有 1 家归到它前面那个购买主体
        admin.update("INSERT INTO " + t.member() + " (member_id, buyer_id, enterprise_id, member_role, basis, status, "
                + "open_marker, registered_by, registered_at, reviewed_by, reviewed_at, updated_at) SELECT "
                + "8000000 + i, IF(i < 200, " + FIRST_BUYER + ", " + FIRST_BUYER + " + i - 3), " + FIRST_ID + " + i, "
                + "'AFFILIATED_TRADER', 'EQUITY', 'ACTIVE', 1, 1, ?, 2, ?, ? FROM " + all
                + " WHERE (i < 200 AND i % 40 <> 0) OR (i >= 400 AND i % 400 = 3)", BASE, BASE, BASE);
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
            Files.write(target.resolve("enterprise-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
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
        System.out.println("[企业性能自检] " + line);
    }

    /**
     * 看一条查询的计划：没有全表扫描、用的是指定的扫描方式、扫描行数在预算内、耗时在上限内。
     *
     * @param access 期望的扫描方式，写成“算子名”或“算子名:索引名”
     */
    private static Plan check(String name, String access, String sql, Object... args) {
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

        plan.assertOk(SCAN_BUDGET);
        assertThat(plan.hasFullScan()).as(name + "：不能有全表扫描").isFalse();
        String[] expected = access.split(":");
        assertThat(plan.operators()).as(name + "：扫描方式").anySatisfy(operator -> {
            assertThat(operator.name()).endsWith(expected[0]);
            if (expected.length > 1) {
                assertThat(operator.accessObject()).contains("index:" + expected[1]);
            }
        });
        assertThat(median).as(name + "：耗时中位数（毫秒）").isLessThan(SQL_MILLIS);
        return plan;
    }

    /** 量一个查询入口整体的耗时（里面可能有好几条 SQL）：跑 40 次，取 P95。 */
    private static <T> T timed(String name, Supplier<T> call) {
        long[] nanos = new long[40];
        T result = null;
        for (int i = 0; i < nanos.length; i++) {
            long started = System.nanoTime();
            result = call.get();
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        double p95 = nanos[(int) Math.ceil(nanos.length * 0.95) - 1] / 1_000_000.0;
        report("%s：40 次，中位数 %.1f 毫秒，P95 %.1f 毫秒（上限 %.0f）", name, nanos[nanos.length / 2] / 1_000_000.0, p95,
                API_P95_MILLIS);
        assertThat(p95).as(name + "：P95（毫秒）").isLessThan(API_P95_MILLIS);
        return result;
    }

    private static Object[] ids(int count, long first, long step) {
        return LongStream.range(0, count).mapToObj(n -> (Object) (first + n * step)).toArray();
    }

    // ---------------------------------------------------------------- 每一条 SQL 的计划

    @Test
    void 企业档案_按企业标识和按统一社会信用代码都是点查() {
        check("企业档案 按企业标识", "Point_Get", enterprises.findSql(), idOf(PROBE));
        check("企业档案 按统一社会信用代码", "Point_Get:uk_enterprise_credit_code", enterprises.findByCreditCodeSql(),
                String.format("91T%015d", PROBE));
        check("企业档案 一次取 200 家", "Batch_Point_Get", enterprises.findByIdsSql(200),
                ids(200, idOf(ENTERPRISES / 4 + 1), 7));
    }

    @Test
    void 企业档案_按名称的开头找_走名称索引的范围_第一批和接着取都只读一批() {
        Plan first = check("企业档案 按名称开头找 第一批 200 家（“上海”开头的有 " + SHANGHAI + " 家）",
                "IndexRangeScan:idx_enterprise_name", enterprises.nameFirstPageSql(),
                JdbcEnterpriseStore.likePrefix("上海"), 200);
        assertThat(first.scannedRows()).as("读一批，不是把“上海”开头的都读出来").isLessThanOrEqualTo(600);
        // 序号在正中间的那一家是“上海”开头的（N 的一半是 20 的倍数）
        String middle = String.format("上海钢贸%06d有限公司", ENTERPRISES / 2);
        Plan next = check("企业档案 按名称开头找 从中间接着取 200 家", "IndexRangeScan:idx_enterprise_name",
                enterprises.nameNextPageSql(), JdbcEnterpriseStore.likePrefix("上海"), middle, middle, middle,
                idOf(ENTERPRISES / 2), 200);
        assertThat(next.scannedRows()).as("从上一批最后一家的位置接着读，不从头扫").isLessThanOrEqualTo(600);
    }

    @Test
    void 板块状态_点查_批量取_列表翻页_找到期的退出() {
        check("板块状态 按企业标识（开放接入网关每次受理上传读的就是这一条）", "Point_Get", statuses.findSql(),
                idOf(PROBE));
        check("板块状态 一次取 200 家", "Batch_Point_Get", statuses.findByIdsSql(200),
                ids(200, idOf(ENTERPRISES / 4 + 1), 7));
        Plan first = check("板块状态 列表第一页 101 家", "TableRangeScan", statuses.pageSql(), Long.MAX_VALUE, 101);
        assertThat(first.scannedRows()).isLessThanOrEqualTo(300);
        Plan deep = check("板块状态 列表翻到中间 101 家", "TableRangeScan", statuses.pageSql(), idOf(ENTERPRISES / 2),
                101);
        assertThat(deep.scannedRows()).as("翻到多深都只读一页").isLessThanOrEqualTo(300);
        Plan byStatus = check("板块状态 按状态筛 已暂停 200 家", "IndexRangeScan:idx_eds_status", statuses.pageByStatusSql(),
                SectorStatus.PAUSED.name(), idOf(ENTERPRISES / 2), 200);
        assertThat(byStatus.scannedRows()).isLessThanOrEqualTo(600);
        check("板块状态 找冷静期到了的企业 100 家（退出冷静期的共 " + ENTERPRISES / 100 + " 家）",
                "IndexRangeScan:idx_eds_status", statuses.dueExitsSql(), BASE.plusDays(7), 100);
    }

    @Test
    void 状态变更事件_发件箱的三条查询() {
        // 走主键（这家企业的事件只有几条）或者走待发出索引都行
        check("状态变更事件 一家企业待发出的", "RangeScan", events.pendingOfSql(), FIRST_ID + 4001, 10);
        check("状态变更事件 有待发出事件的企业 100 家", "IndexRangeScan:idx_ese_dispatch",
                events.enterprisesWithPendingSql(), 0L, 100);
        check("状态变更事件 一家企业的变更历史", "TableRangeScan", events.historyOfSql(), FIRST_ID + 4001, 50);
    }

    @Test
    void 购买主体和归并关系_点查_列表_家数_成员() {
        check("购买主体 按标识", "Point_Get", buyers.findBuyerSql(), FIRST_BUYER + 400);
        check("购买主体 按本部企业", "Point_Get:uk_buyer_principal", buyers.findBuyerByPrincipalSql(), FIRST_ID + 400);
        KeysetSpec spec = KeysetSpec.descending("buyer_id");
        List<Object> firstArgs = new ArrayList<>();
        String firstSql = buyers.activeBuyersSql(spec, null, 100, firstArgs);
        check("购买主体 列表第一页 101 个", "IndexRangeScan:idx_buyer_status", firstSql, firstArgs.toArray());
        List<Object> deepArgs = new ArrayList<>();
        String deepSql = buyers.activeBuyersSql(spec, KeysetCursor.encode(List.of(FIRST_BUYER + ENTERPRISES / 2)),
                100, deepArgs);
        Plan deep = check("购买主体 列表翻到中间 101 个", "IndexRangeScan:idx_buyer_status", deepSql, deepArgs.toArray());
        assertThat(deep.scannedRows()).isLessThanOrEqualTo(300);
        check("购买主体 家数（有效的共 " + ENTERPRISES / 40 + " 个，数的就是这么多行）", "IndexRangeScan:idx_buyer_status",
                buyers.countActiveBuyersSql());
        check("归并关系 一家企业没结束的那一条", "Point_Get:uk_bm_enterprise_open", buyers.openMemberOfSql(), FIRST_ID + 403);
        check("归并关系 一组企业（200 家）没结束的", "Batch_Point_Get", buyers.openMembersOfSql(200),
                ids(200, FIRST_ID + 1, 1));
        // 资格统计按购买主体归并着数时（T-M1-23），每批 200 家企业读上面那一条，再按主键读它们归并到的购买主体
        Plan group = check("购买主体 一组（200 个）按标识", "Batch_Point_Get", buyers.buyersByIdsSql(200),
                ids(200, FIRST_BUYER, 40));
        assertThat(group.scannedRows()).isLessThanOrEqualTo(200);
        check("归并关系 一个购买主体下已生效的（195 家）", "IndexRangeScan:idx_bm_buyer", buyers.membersSql(), FIRST_BUYER,
                MemberStatus.ACTIVE.name(), 200);
        check("归并关系 一组购买主体（101 个）各有多少已生效的关联企业", "IndexRangeScan:idx_bm_buyer",
                buyers.countActiveMembersSql(101), ids(101, FIRST_BUYER, 40));
    }

    // ---------------------------------------------------------------- 列表入口：结果对不对、整体耗时

    private static long idOf(int i) {
        return FIRST_ID + i;
    }

    private static List<Long> idsOf(KeysetPage<DownstreamEnterprise> page) {
        return page.items().stream().map(DownstreamEnterprise::enterpriseId).toList();
    }

    @Test
    void 列表_不筛_按企业标识从大到小_只有下游企业_翻页接得上() {
        KeysetPage<DownstreamEnterprise> first = timed("下游企业列表 不筛 第一页 20 家",
                () -> queries.pageDownstream(DownstreamEnterpriseFilter.NONE, null, 20));
        // 从最后一家往下数，跳过只有上游身份的（序号是 40 的倍数）
        int n = ENTERPRISES;
        assertThat(idsOf(first)).hasSize(20).startsWith(idOf(n - 1), idOf(n - 2)).endsWith(idOf(n - 20));
        KeysetPage<DownstreamEnterprise> second = queries.pageDownstream(DownstreamEnterpriseFilter.NONE,
                first.nextCursor(), 20);
        assertThat(idsOf(second)).hasSize(20).startsWith(idOf(n - 21)).endsWith(idOf(n - 39), idOf(n - 41));
        timed("下游企业列表 不筛 每页 100 家 翻到中间", () -> queries.pageDownstream(DownstreamEnterpriseFilter.NONE,
                KeysetCursor.encode(List.of(idOf(n / 2))), 100));
    }

    @Test
    void 列表_按状态筛_走状态索引() {
        DownstreamEnterpriseFilter exiting = new DownstreamEnterpriseFilter(null, SectorStatus.EXITING, null);
        KeysetPage<DownstreamEnterprise> page = timed("下游企业列表 筛退出冷静期 第一页 20 家",
                () -> queries.pageDownstream(exiting, null, 20));
        assertThat(page.items()).hasSize(20)
                .allSatisfy(item -> assertThat(item.status().status()).isEqualTo(SectorStatus.EXITING));
        assertThat(idsOf(page)).startsWith(idOf(ENTERPRISES - 4), idOf(ENTERPRISES - 104));
        assertThat(page.hasMore()).isTrue();
    }

    @Test
    void 列表_按入驻来源筛_百里挑一的来源_一页可能不满_顺着游标翻能把符合的都翻出来_不重不漏() {
        DownstreamEnterpriseFilter invited = new DownstreamEnterpriseFilter(null, null, EnterpriseSource.PLATFORM_INVITE);
        KeysetPage<DownstreamEnterprise> first = timed("下游企业列表 筛平台运营邀请（百里挑一）第一页 50 家：一次看满 2000 个候选",
                () -> queries.pageDownstream(invited, null, 50));
        // 2000 个候选里符合的只有 20 家左右，凑不满 50 家，但还有下一页
        assertThat(first.items()).isNotEmpty().hasSizeLessThan(50)
                .allSatisfy(item -> assertThat(item.profile().source()).isEqualTo(EnterpriseSource.PLATFORM_INVITE));
        assertThat(first.hasMore()).isTrue();

        List<Long> collected = new ArrayList<>(idsOf(first));
        String cursor = first.nextCursor();
        for (int i = 0; i < 4 && cursor != null; i++) {
            KeysetPage<DownstreamEnterprise> next = queries.pageDownstream(invited, cursor, 50);
            collected.addAll(idsOf(next));
            cursor = next.nextCursor();
        }
        // 序号除以 100 余 7 的（都不是 40 的倍数），从大到小
        List<Long> expected = LongStream.iterate(ENTERPRISES - 93, i -> i - 100).limit(collected.size())
                .mapToObj(i -> FIRST_ID + i).toList();
        assertThat(collected).hasSizeGreaterThan(80).isEqualTo(expected);

        DownstreamEnterpriseFilter both = new DownstreamEnterpriseFilter(null, SectorStatus.NORMAL,
                EnterpriseSource.PLATFORM_INVITE);
        KeysetPage<DownstreamEnterprise> normalInvited = timed("下游企业列表 筛正常加平台运营邀请 第一页 20 家",
                () -> queries.pageDownstream(both, null, 20));
        assertThat(idsOf(normalInvited)).hasSize(20).startsWith(idOf(ENTERPRISES - 93), idOf(ENTERPRISES - 193));
    }

    @Test
    void 列表_按名称的开头找_只出下游企业_按名称排_可以再筛状态() {
        // 序号 100 至 199 里名称以“上海”开头的是 100、120、140、160、180，其中 120、160 只有上游身份
        KeysetPage<DownstreamEnterprise> few = timed("下游企业列表 名称以“上海钢贸0001”开头",
                () -> queries.pageDownstream(new DownstreamEnterpriseFilter("上海钢贸0001", null, null), null, 20));
        assertThat(idsOf(few)).containsExactly(idOf(100), idOf(140), idOf(180));
        assertThat(few.hasMore()).isFalse();

        DownstreamEnterpriseFilter shanghai = new DownstreamEnterpriseFilter("上海", null, null);
        KeysetPage<DownstreamEnterprise> first = timed("下游企业列表 名称以“上海”开头（" + SHANGHAI + " 家）第一页 20 家",
                () -> queries.pageDownstream(shanghai, null, 20));
        assertThat(first.items()).hasSize(20)
                .allSatisfy(item -> assertThat(item.profile().name()).startsWith("上海"));
        assertThat(first.items().stream().map(item -> item.profile().name()).toList()).isSorted();
        KeysetPage<DownstreamEnterprise> second = queries.pageDownstream(shanghai, first.nextCursor(), 20);
        assertThat(idsOf(second)).hasSize(20).doesNotContainAnyElementsOf(idsOf(first));
        assertThat(second.items().get(0).profile().name())
                .isGreaterThan(first.items().get(19).profile().name());

        // “上海”开头的序号都是 20 的倍数，其中入驻中的是除以 200 余 180 的
        DownstreamEnterpriseFilter onboarding = new DownstreamEnterpriseFilter("上海", SectorStatus.ONBOARDING, null);
        KeysetPage<DownstreamEnterprise> filtered = timed("下游企业列表 名称以“上海”开头加筛入驻中 第一页 20 家",
                () -> queries.pageDownstream(onboarding, null, 20));
        assertThat(idsOf(filtered)).hasSize(20).startsWith(idOf(180), idOf(380), idOf(580));
    }

    @Test
    void 列表_按名称找又筛一个一家都没有的状态_最坏的情况_每次看满候选就返回_翻到头为止() {
        // “上海”开头的企业没有一家是已暂停的：每一页都是空的，但在把“上海”开头的看完之前一直有下一页。
        // 一次最多看 2000 个候选：20 万家时候选 1 万个，要 5 到 6 次；2 万家时候选 1000 个，一次就看完了
        //（“看满 2000 个就先返回”在 2 万家时由上面“按入驻来源筛”的那个测试走到，按名称找的这一支只有调大规模才走到）
        DownstreamEnterpriseFilter none = new DownstreamEnterpriseFilter("上海", SectorStatus.PAUSED, null);
        int least = (SHANGHAI + MAX_SCAN - 1) / MAX_SCAN;
        KeysetPage<DownstreamEnterprise> first = timed("下游企业列表 最坏情况：名称以“上海”开头加筛已暂停（没有符合的），候选 "
                + SHANGHAI + " 个，一次最多看 " + MAX_SCAN + " 个", () -> queries.pageDownstream(none, null, 20));
        assertThat(first.items()).isEmpty();
        assertThat(first.hasMore()).as("候选不到 " + MAX_SCAN + " 个就一次看完，否则还有下一页").isEqualTo(SHANGHAI >= MAX_SCAN);
        int requests = 1;
        String cursor = first.nextCursor();
        while (cursor != null) {
            KeysetPage<DownstreamEnterprise> next = queries.pageDownstream(none, cursor, 20);
            assertThat(next.items()).isEmpty();
            cursor = next.nextCursor();
            requests++;
            assertThat(requests).as(SHANGHAI + " 个候选，一次看 " + MAX_SCAN + " 个").isLessThanOrEqualTo(least + 1);
        }
        assertThat(requests).isGreaterThanOrEqualTo(least);
    }

    @Test
    void 列表_关键字全是数字_按企业标识精确找() {
        KeysetPage<DownstreamEnterprise> one = timed("下游企业列表 按企业标识找",
                () -> queries.pageDownstream(new DownstreamEnterpriseFilter("1000001", null, null), null, 20));
        assertThat(idsOf(one)).containsExactly(idOf(1));
        assertThat(one.hasMore()).isFalse();
        // 只有上游身份的企业不在下游企业列表里
        assertThat(queries.pageDownstream(new DownstreamEnterpriseFilter("1000000", null, null), null, 20).items())
                .isEmpty();
        // 状态不符合的筛掉（序号 1 是正常）
        assertThat(queries.pageDownstream(new DownstreamEnterpriseFilter("1000001", SectorStatus.PAUSED, null), null,
                20).items()).isEmpty();
        assertThat(queries.pageDownstream(new DownstreamEnterpriseFilter("999", null, null), null, 20).items())
                .isEmpty();
    }

    @Test
    void 列表_关键字里的百分号和下划线按字面匹配_不当通配符() {
        assertThat(queries.pageDownstream(new DownstreamEnterpriseFilter("上海%", null, null), null, 20).items())
                .isEmpty();
        assertThat(queries.pageDownstream(new DownstreamEnterpriseFilter("上海钢贸00010_", null, null), null, 20)
                .items()).isEmpty();
        assertThat(queries.pageDownstream(new DownstreamEnterpriseFilter("%", null, null), null, 20).items())
                .isEmpty();
    }

    @Test
    void 列表_游标不对或者和筛选条件对不上_按参数格式错误拒绝() {
        assertThatThrownBy(() -> queries.pageDownstream(DownstreamEnterpriseFilter.NONE, "不是游标", 20))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT));
        String nameCursor = queries.pageDownstream(new DownstreamEnterpriseFilter("上海", null, null), null, 20)
                .nextCursor();
        assertThatThrownBy(() -> queries.pageDownstream(DownstreamEnterpriseFilter.NONE, nameCursor, 20))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> queries.pageDownstream(DownstreamEnterpriseFilter.NONE, null, 101))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> queries.pageDownstream(DownstreamEnterpriseFilter.NONE, null, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 单家下游企业_两次点查() {
        assertThat(timed("单家下游企业（详情用）", () -> queries.findDownstream(idOf(PROBE)))).isPresent();
        assertThat(queries.findDownstream(idOf(40))).as("只有上游身份的不是下游企业").isEmpty();
        assertThat(queries.findDownstream(1)).isEmpty();
    }
}
