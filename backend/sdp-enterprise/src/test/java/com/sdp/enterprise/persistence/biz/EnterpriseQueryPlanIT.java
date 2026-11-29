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
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 性能自检：在 20 万家企业的临时表上，看本模块每一条查询的执行计划（实际执行，取实际扫描行数）和耗时。
 * 对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行；普通接口 P95 不超过 500 毫秒。
 * 计划和耗时写到 target/enterprise-perf-report.txt，写汇报时引用。
 *
 * <p>数据（i 从 0 到 199999，企业标识是 1000000 加 i）：
 * 每 40 家里 1 家只有上游身份（共 5000 家，各有一个购买主体），其余 195000 家是下游企业；
 * 名称是“城市＋钢贸＋六位序号＋有限公司”，20 个城市轮着来，所以“上海”开头的有 1 万家；
 * 板块状态按 i 除以 100 的余数分：0 至 79 正常，80 至 89 入驻中，90 至 95 已暂停，96 退出冷静期，97 至 99 已退出；
 * 入驻来源：余数是 7 的是平台运营邀请（百里挑一），其余三种轮着来；
 * 每家下游企业一条已发出的状态变更事件，另有约 50 条待发出；500 多条已生效的归并关系，其中一个购买主体下有 195 家。
 */
@SdpIntegrationTest
class EnterpriseQueryPlanIT {

    private static final int ENTERPRISES = 200_000;
    private static final long FIRST_ID = 1_000_000;
    private static final long FIRST_BUYER = 7_000_000;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_ent_perf_num");
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 1, 8, 0);

    /** 在线交易类 SQL 的扫描预算和耗时上限。 */
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final double API_P95_MILLIS = 500;

    private static final List<String> REPORT = new ArrayList<>();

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

        JdbcTemplate admin = db.admin();
        admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
        admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
        admin.batchUpdate("INSERT INTO " + NUMBERS + " (n) VALUES (?)",
                LongStream.range(0, 1000).mapToObj(n -> new Object[] {n}).toList());
        String all = "(SELECT a.n * 1000 + b.n AS i FROM " + NUMBERS + " a JOIN " + NUMBERS + " b WHERE a.n < "
                + ENTERPRISES / 1000 + ") t";
        long started = System.nanoTime();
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
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        for (String table : List.of(t.enterprise(), t.status(), t.event(), t.buyer(), t.member())) {
            admin.execute("ANALYZE TABLE " + table);
        }
        report("造数据：企业档案 %d 行，板块状态 %d 行，状态变更事件 %d 行，购买主体 %d 行，归并关系 %d 行；共 %d 毫秒",
                count(t.enterprise()), count(t.status()), count(t.event()), count(t.buyer()), count(t.member()),
                loadMillis);
        assertThat(count(t.enterprise())).isEqualTo(ENTERPRISES);
        assertThat(count(t.status())).isEqualTo(195_000);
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
        check("企业档案 按企业标识", "Point_Get", enterprises.findSql(), FIRST_ID + 123_457);
        check("企业档案 按统一社会信用代码", "Point_Get:uk_enterprise_credit_code", enterprises.findByCreditCodeSql(),
                "91T" + "000000000123457");
        check("企业档案 一次取 200 家", "Batch_Point_Get", enterprises.findByIdsSql(200), ids(200, FIRST_ID + 50_001, 7));
    }

    @Test
    void 企业档案_按名称的开头找_走名称索引的范围_第一批和接着取都只读一批() {
        Plan first = check("企业档案 按名称开头找 第一批 200 家（“上海”开头的有 1 万家）", "IndexRangeScan:idx_enterprise_name",
                enterprises.nameFirstPageSql(), JdbcEnterpriseStore.likePrefix("上海"), 200);
        assertThat(first.scannedRows()).as("读一批，不是把 1 万家都读出来").isLessThanOrEqualTo(600);
        Plan next = check("企业档案 按名称开头找 从中间接着取 200 家", "IndexRangeScan:idx_enterprise_name",
                enterprises.nameNextPageSql(), JdbcEnterpriseStore.likePrefix("上海"), "上海钢贸100000有限公司",
                "上海钢贸100000有限公司", "上海钢贸100000有限公司", FIRST_ID + 100_000, 200);
        assertThat(next.scannedRows()).as("从上一批最后一家的位置接着读，不从头扫").isLessThanOrEqualTo(600);
    }

    @Test
    void 板块状态_点查_批量取_列表翻页_找到期的退出() {
        check("板块状态 按企业标识（开放接入网关每次受理上传读的就是这一条）", "Point_Get", statuses.findSql(),
                FIRST_ID + 123_457);
        check("板块状态 一次取 200 家", "Batch_Point_Get", statuses.findByIdsSql(200), ids(200, FIRST_ID + 50_001, 7));
        Plan first = check("板块状态 列表第一页 101 家", "TableRangeScan", statuses.pageSql(), Long.MAX_VALUE, 101);
        assertThat(first.scannedRows()).isLessThanOrEqualTo(300);
        Plan deep = check("板块状态 列表翻到中间 101 家", "TableRangeScan", statuses.pageSql(), FIRST_ID + 100_000, 101);
        assertThat(deep.scannedRows()).as("翻到多深都只读一页").isLessThanOrEqualTo(300);
        Plan byStatus = check("板块状态 按状态筛 已暂停 200 家", "IndexRangeScan:idx_eds_status", statuses.pageByStatusSql(),
                SectorStatus.PAUSED.name(), FIRST_ID + 100_000, 200);
        assertThat(byStatus.scannedRows()).isLessThanOrEqualTo(600);
        check("板块状态 找冷静期到了的企业 100 家（退出冷静期的共 1950 家）", "IndexRangeScan:idx_eds_status",
                statuses.dueExitsSql(), BASE.plusDays(7), 100);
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
        String deepSql = buyers.activeBuyersSql(spec, KeysetCursor.encode(List.of(FIRST_BUYER + 100_000)), 100,
                deepArgs);
        Plan deep = check("购买主体 列表翻到中间 101 个", "IndexRangeScan:idx_buyer_status", deepSql, deepArgs.toArray());
        assertThat(deep.scannedRows()).isLessThanOrEqualTo(300);
        check("购买主体 家数（有效的共 5000 个，数的就是这么多行）", "IndexRangeScan:idx_buyer_status",
                buyers.countActiveBuyersSql());
        check("归并关系 一家企业没结束的那一条", "Point_Get:uk_bm_enterprise_open", buyers.openMemberOfSql(), FIRST_ID + 403);
        check("归并关系 一组企业（200 家）没结束的", "Batch_Point_Get", buyers.openMembersOfSql(200),
                ids(200, FIRST_ID + 1, 1));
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
        // 199999 往下数，跳过只有上游身份的（序号是 40 的倍数）
        assertThat(idsOf(first)).hasSize(20).startsWith(idOf(199_999), idOf(199_998)).endsWith(idOf(199_980));
        KeysetPage<DownstreamEnterprise> second = queries.pageDownstream(DownstreamEnterpriseFilter.NONE,
                first.nextCursor(), 20);
        assertThat(idsOf(second)).hasSize(20).startsWith(idOf(199_979)).endsWith(idOf(199_961), idOf(199_959));
        timed("下游企业列表 不筛 每页 100 家 翻到中间", () -> queries.pageDownstream(DownstreamEnterpriseFilter.NONE,
                KeysetCursor.encode(List.of(idOf(100_000))), 100));
    }

    @Test
    void 列表_按状态筛_走状态索引() {
        DownstreamEnterpriseFilter exiting = new DownstreamEnterpriseFilter(null, SectorStatus.EXITING, null);
        KeysetPage<DownstreamEnterprise> page = timed("下游企业列表 筛退出冷静期 第一页 20 家",
                () -> queries.pageDownstream(exiting, null, 20));
        assertThat(page.items()).hasSize(20)
                .allSatisfy(item -> assertThat(item.status().status()).isEqualTo(SectorStatus.EXITING));
        assertThat(idsOf(page)).startsWith(idOf(199_996), idOf(199_896));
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
        List<Long> expected = LongStream.iterate(199_907, i -> i - 100).limit(collected.size())
                .mapToObj(i -> FIRST_ID + i).toList();
        assertThat(collected).hasSizeGreaterThan(80).isEqualTo(expected);

        DownstreamEnterpriseFilter both = new DownstreamEnterpriseFilter(null, SectorStatus.NORMAL,
                EnterpriseSource.PLATFORM_INVITE);
        KeysetPage<DownstreamEnterprise> normalInvited = timed("下游企业列表 筛正常加平台运营邀请 第一页 20 家",
                () -> queries.pageDownstream(both, null, 20));
        assertThat(idsOf(normalInvited)).hasSize(20).startsWith(idOf(199_907), idOf(199_807));
    }

    @Test
    void 列表_按名称的开头找_只出下游企业_按名称排_可以再筛状态() {
        // 序号 100 至 199 里名称以“上海”开头的是 100、120、140、160、180，其中 120、160 只有上游身份
        KeysetPage<DownstreamEnterprise> few = timed("下游企业列表 名称以“上海钢贸0001”开头",
                () -> queries.pageDownstream(new DownstreamEnterpriseFilter("上海钢贸0001", null, null), null, 20));
        assertThat(idsOf(few)).containsExactly(idOf(100), idOf(140), idOf(180));
        assertThat(few.hasMore()).isFalse();

        DownstreamEnterpriseFilter shanghai = new DownstreamEnterpriseFilter("上海", null, null);
        KeysetPage<DownstreamEnterprise> first = timed("下游企业列表 名称以“上海”开头（1 万家）第一页 20 家",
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
        // “上海”开头的企业没有一家是已暂停的：每一页都是空的，但在看完 1 万家之前一直有下一页
        DownstreamEnterpriseFilter none = new DownstreamEnterpriseFilter("上海", SectorStatus.PAUSED, null);
        KeysetPage<DownstreamEnterprise> first = timed("下游企业列表 最坏情况：名称以“上海”开头加筛已暂停（没有符合的），一次看满 2000 个候选",
                () -> queries.pageDownstream(none, null, 20));
        assertThat(first.items()).isEmpty();
        assertThat(first.hasMore()).isTrue();
        int requests = 1;
        String cursor = first.nextCursor();
        while (cursor != null) {
            KeysetPage<DownstreamEnterprise> next = queries.pageDownstream(none, cursor, 20);
            assertThat(next.items()).isEmpty();
            cursor = next.nextCursor();
            requests++;
            assertThat(requests).as("1 万个候选，一次看 2000 个").isLessThanOrEqualTo(6);
        }
        assertThat(requests).isGreaterThanOrEqualTo(5);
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
        assertThat(timed("单家下游企业（详情用）", () -> queries.findDownstream(idOf(123_457)))).isPresent();
        assertThat(queries.findDownstream(idOf(40))).as("只有上游身份的不是下游企业").isEmpty();
        assertThat(queries.findDownstream(1)).isEmpty();
    }
}
