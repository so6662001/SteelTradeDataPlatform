package com.sdp.enterprise.scope.persistence.biz;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.qualification.BuyerGroupLookup;
import com.sdp.enterprise.qualification.InMemoryQualificationCategoryLookup;
import com.sdp.enterprise.qualification.QualificationChangeApplications;
import com.sdp.enterprise.qualification.QualificationNotifier;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.persistence.biz.JdbcMaterialItemStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.enterprise.qualification.persistence.biz.QualificationTables;
import com.sdp.enterprise.scope.CategoryPoolLookup;
import com.sdp.enterprise.scope.ScopeChange;
import com.sdp.enterprise.scope.ScopeChangeExecutor;
import com.sdp.enterprise.scope.ScopeChangeNotifier;
import com.sdp.enterprise.scope.ScopeChangeProperties;
import com.sdp.enterprise.scope.ScopeChangeQueries;
import com.sdp.enterprise.scope.ScopeChangeRecord;
import com.sdp.enterprise.scope.ScopeChangeService;
import com.sdp.enterprise.scope.ScopeChangeStatus;
import com.sdp.enterprise.scope.ScopeChangeType;
import com.sdp.enterprise.scope.ScopeChangeViews.BuyerScope;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeDetail;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeView;
import com.sdp.enterprise.scope.ScopeChangeViews.FrequentView;
import com.sdp.enterprise.scope.ScopeChangeViews.OutOfScopeView;
import com.sdp.enterprise.scope.ScopeChangeViews.Overview;
import com.sdp.enterprise.scope.ScopeImpactLookup;
import com.sdp.enterprise.scope.ScopeItDb;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore.Filter;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Operator;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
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
 * 可见范围变更每一条查询的执行计划和耗时（性能自检）。在 it_scp_perf_ 临时表里造 1000 家厂家（各是一个购买主体、
 * 一份资格、两个登记的大类）、3000 张变更单和它们的大类、6000 条操作记录、3000 行范围外请求，一共 19000 行
 * （一条语句最多 500 行），逐条看：不能有全表扫描、走的是设计的索引、扫描行数在预算内。
 * 结果写到 target/scope-perf-report.txt。
 *
 * <p>上游厂家的量级是几百到几千家，一家一年也就几张变更单，这里的规模已经是偏大的估计。
 */
class ScopeQueryPlanIT {

    static final int LOAD_BATCH = 500;

    private static final int MILLS = 1000;
    private static final int CHANGES = MILLS * 3;
    private static final long FIRST_ENTERPRISE = 9_631_000L;
    private static final long FIRST_BUYER = 5_000_000L;
    private static final long FIRST_QUALIFICATION = 6_000_000L;
    private static final long FIRST_APPLICATION = 7_000_000L;
    private static final long FIRST_CHANGE = 8_000_000L;
    private static final long FIRST_RECORD = 9_000_000L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_scp_perf_num");
    /** 和时钟一致：东八区 2026-12-01 10:00。 */
    private static final Instant NOW = Instant.parse("2026-12-01T02:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 1, 8, 0);

    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final double API_P95_MILLIS = 500;

    private static final List<String> REPORT = new ArrayList<>();

    /** 序号在中间的一张待复核的变更单（除以 20 余 1）。 */
    private static final int PROBE = CHANGES / 2 + 1;

    private static ScopeItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcScopeChangeStore changes;
    private static JdbcScopeOutRequestStore outRequests;

    @BeforeAll
    static void loadData() {
        db = ScopeItDb.create("it_scp_perf_");
        app = db.app();
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        ScopeTables t = db.scopeTables();
        changes = new JdbcScopeChangeStore(app, t);
        outRequests = new JdbcScopeOutRequestStore(app, t);

        long started = System.nanoTime();
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));
            for (int from = 0; from < MILLS; from += LOAD_BATCH) {
                loadMills(admin, from);
            }
            for (int from = 0; from < CHANGES; from += LOAD_BATCH) {
                loadChanges(admin, t, from);
            }
            return null;
        });
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        List<String> loaded = List.of(db.enterpriseTables().buyer(), db.tables().qualification(),
                db.tables().category(), t.change(), t.category(), t.record(), t.outRequest());
        loaded.forEach(table -> db.admin().execute("ANALYZE TABLE " + table));
        report("规模：%d 家厂家，各是一个购买主体、一份已通过的资格、两个登记的大类；每家三张变更单", MILLS);
        report("造数据：购买主体 %d 行，资格 %d 行，登记的资格大类 %d 行，变更单 %d 行，变更单的大类 %d 行，操作记录 %d 行，"
                + "范围外请求 %d 行，合计 %d 行；一条语句最多 %d 行，单连接顺序写；共 %d 毫秒",
                count(loaded.get(0)), count(loaded.get(1)), count(loaded.get(2)), count(loaded.get(3)),
                count(loaded.get(4)), count(loaded.get(5)), count(loaded.get(6)),
                loaded.stream().mapToLong(ScopeQueryPlanIT::count).sum(), LOAD_BATCH, loadMillis);
        assertThat(count(t.change())).isEqualTo(CHANGES);
        assertThat(count(t.category())).isEqualTo(CHANGES);
        assertThat(count(t.record())).isEqualTo(CHANGES * 2L);
        assertThat(count(t.outRequest())).isEqualTo(MILLS * 3L);
        assertThat(loaded.stream().mapToLong(ScopeQueryPlanIT::count).sum()).as("一条测试写的行数").isLessThanOrEqualTo(20_000);
    }

    /** 写序号从 from 起的 500 家厂家：购买主体、资格、两个登记的大类，和三天里各一行范围外请求。 */
    private static void loadMills(JdbcTemplate admin, int from) {
        QualificationTables q = db.tables();
        String all = "(SELECT " + from + " + n AS i FROM " + NUMBERS + ") t";
        String name = "CONCAT('钢厂', LPAD(i, 6, '0'), '有限公司')";
        admin.update("INSERT INTO " + db.enterpriseTables().buyer() + " (buyer_id, buyer_type, name, "
                + "principal_enterprise_id, status, merged_into_buyer_id, version, created_at, updated_at) SELECT "
                + FIRST_BUYER + " + i, 'SINGLE', " + name + ", " + FIRST_ENTERPRISE + " + i, 'ACTIVE', NULL, 1, ?, ? FROM "
                + all, BASE, BASE);
        admin.update("INSERT INTO " + q.qualification() + " (qualification_id, enterprise_id, enterprise_name, status, "
                + "status_version, has_steel, has_non_steel, valid_from, valid_to, current_application_id, "
                + "status_changed_at, created_at, updated_at) SELECT " + FIRST_QUALIFICATION + " + i, "
                + FIRST_ENTERPRISE + " + i, " + name + ", 'APPROVED', 3, 1, 0, ?, ?, " + FIRST_APPLICATION + " + i, ?, ?, "
                + "? FROM " + all, TODAY.minusDays(200), TODAY.plusDays(165), BASE, BASE, BASE);
        for (String code : List.of("CONSTRUCTION_STEEL", "PIPE")) {
            admin.update("INSERT INTO " + q.category() + " (qualification_id, category_code, enterprise_id, steel, "
                    + "product_ids, status, valid_from, valid_to, source_application_id, created_at, updated_at) SELECT "
                    + FIRST_QUALIFICATION + " + i, '" + code + "', " + FIRST_ENTERPRISE + " + i, 1, '700101', 'ACTIVE', "
                    + "?, ?, " + FIRST_APPLICATION + " + i, ?, ? FROM " + all, TODAY.minusDays(200),
                    TODAY.plusDays(165), BASE, BASE);
        }
        // 今天、3 天前、10 天前各一行：近 7 天的窗口里有两天
        for (int daysAgo : List.of(0, 3, 10)) {
            admin.update("INSERT INTO " + db.scopeTables().outRequest() + " (stat_date, enterprise_id, account_key, "
                    + "category_code, entry, enterprise_name, account_label, request_count, last_at, created_at, "
                    + "updated_at) SELECT ?, " + FIRST_ENTERPRISE + " + i, CONCAT('U:', i), 'MEDIUM_PLATE', "
                    + "IF(i % 2 = 0, 'EXPORT', 'PAGE'), " + name + ", '经办人', 1 + i % 5, "
                    + "DATE_ADD(?, INTERVAL i SECOND), ?, ? FROM " + all, TODAY.minusDays(daysAgo),
                    TODAY.minusDays(daysAgo).atTime(9, 0), BASE, BASE);
        }
    }

    /**
     * 写序号从 from 起的 500 张变更单。一家厂家三张（序号除以 3 是厂家的序号），各是一个大类。序号除以 20 的余数决定状态：
     * 0 待资格审核，1 待复核，2 待生效，3 已驳回，4 已撤回，其余 15 种已执行。已执行的生效日从今天往前按序号错开 200 天，
     * 待生效的在今天前后各 20 天里。序号除以 3 余 0 的是增加（带一份资格变更的申请），别的是减少。
     */
    private static void loadChanges(JdbcTemplate admin, ScopeTables t, int from) {
        String all = "(SELECT " + from + " + n AS c FROM " + NUMBERS + ") t";
        String status = "CASE c % 20 WHEN 0 THEN 'PENDING_QUALIFICATION' WHEN 1 THEN 'PENDING_REVIEW' WHEN 2 THEN "
                + "'PENDING_EFFECTIVE' WHEN 3 THEN 'REJECTED' WHEN 4 THEN 'WITHDRAWN' ELSE 'EXECUTED' END";
        String open = "c % 20 <= 2";
        String name = "CONCAT('钢厂', LPAD(c DIV 3, 6, '0'), '有限公司')";
        String effective = "CASE WHEN c % 20 >= 5 THEN DATE_SUB(?, INTERVAL (c % 200) DAY) WHEN c % 20 = 2 THEN "
                + "DATE_ADD(?, INTERVAL (c % 40) - 20 DAY) ELSE NULL END";
        admin.update("INSERT INTO " + t.change() + " (change_id, change_no, buyer_id, buyer_name, enterprise_id, "
                + "enterprise_name, qualification_id, change_type, origin, status, status_version, reason, "
                + "effective_date, impact_available, application_id, application_no, submitted_by, submitted_by_name, "
                + "submitted_at, reviewer_id, reviewer_name, reviewed_at, review_note, executed_at, created_at, "
                + "updated_at) SELECT " + FIRST_CHANGE + " + c, CONCAT('SC-20261101-', LPAD(c, 6, '0')), "
                + FIRST_BUYER + " + c DIV 3, " + name + ", " + FIRST_ENTERPRISE + " + c DIV 3, " + name + ", "
                + FIRST_QUALIFICATION + " + c DIV 3, IF(c % 3 = 0, 'ADD', 'REDUCE'), IF(c % 7 = 0 AND c % 3 <> 0, "
                + "'OPERATOR', 'MILL'), " + status + ", 3, '产线调整', " + effective + ", 0, IF(c % 3 = 0, "
                + FIRST_APPLICATION + " + 100000 + c, NULL), IF(c % 3 = 0, CONCAT('QA-20261101-', LPAD(c, 6, '0')), "
                + "NULL), 501, '经办人', DATE_ADD(?, INTERVAL c MINUTE), IF(c % 20 >= 2, 502, NULL), IF(c % 20 >= 2, "
                + "'复核人', NULL), IF(c % 20 >= 2, ?, NULL), NULL, IF(c % 20 >= 5, ?, NULL), ?, ? FROM " + all,
                TODAY, TODAY, BASE, BASE, BASE, BASE, BASE);
        admin.update("INSERT INTO " + t.category() + " (change_id, category_code, enterprise_id, steel, product_ids, "
                + "pool_enterprises, export_files, scheduled_tasks, query_plans, open_enterprise_id, created_at, "
                + "updated_at) SELECT " + FIRST_CHANGE + " + c, CASE c % 3 WHEN 0 THEN 'MEDIUM_PLATE' WHEN 1 THEN 'PIPE' "
                + "ELSE 'CONSTRUCTION_STEEL' END, " + FIRST_ENTERPRISE + " + c DIV 3, 1, '700101', NULL, NULL, NULL, "
                + "NULL, IF(" + open + ", " + FIRST_ENTERPRISE + " + c DIV 3, NULL), ?, ? FROM " + all, BASE, BASE);
        for (int step = 0; step < 2; step++) {
            admin.update("INSERT INTO " + t.record() + " (record_id, change_id, change_no, buyer_name, enterprise_id, "
                    + "enterprise_name, action, to_status, actor, operator_id, operator_name, note, created_at) SELECT "
                    + FIRST_RECORD + " + c * 2 + " + step + ", " + FIRST_CHANGE + " + c, CONCAT('SC-20261101-', "
                    + "LPAD(c, 6, '0')), " + name + ", " + FIRST_ENTERPRISE + " + c DIV 3, " + name + ", '"
                    + (step == 0 ? "SUBMIT" : "REVIEW_APPROVE") + "', '"
                    + (step == 0 ? "PENDING_REVIEW" : "PENDING_EFFECTIVE") + "', '"
                    + (step == 0 ? "ENTERPRISE_ADMIN" : "OPERATOR") + "', 501, '经办人', NULL, ? FROM " + all, BASE);
        }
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
            Files.write(target.resolve("scope-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------------------------------------------------------------- 每一条 SQL 的计划

    @Test
    void 变更单_按标识和按资格变更的申请都是点查_一批是批量点查() {
        check("变更单 按变更单标识", "Point_Get", changes.findSql(), changeId(PROBE));
        check("变更单 按资格变更的申请（资格审核出结论时找变更单）", "Point_Get:uk_sc_application",
                changes.findByApplicationSql(), FIRST_APPLICATION + 100_000 + 1500);
        Object[] ids = IntStream.range(0, 50).mapToObj(i -> (Object) changeId(PROBE + i)).toArray();
        Plan many = check("变更单 一批 50 张（可见范围列表里带上没办完的变更单）", "Batch_Point_Get",
                changes.findAllSql(50), ids);
        assertThat(many.scannedRows()).isLessThanOrEqualTo(100);
    }

    @Test
    void 变更单_按状态看列表走状态和变更单标识的索引_不分状态走主键_都只读一页() {
        Plan first = check("变更单 待复核 第一页 21 张（待复核的共 150 张）", "IndexRangeScan:idx_sc_status_id",
                changes.pageSql(new Filter(null, ScopeChangeStatus.PENDING_REVIEW, null), new ArrayList<>()),
                ScopeChangeStatus.PENDING_REVIEW.name(), Long.MAX_VALUE, 21);
        assertThat(first.scannedRows()).isLessThanOrEqualTo(63);
        Plan deep = check("变更单 已执行 从中间接着取 21 张（已执行的共 2250 张）", "IndexRangeScan:idx_sc_status_id",
                changes.pageSql(new Filter(null, ScopeChangeStatus.EXECUTED, null), new ArrayList<>()),
                ScopeChangeStatus.EXECUTED.name(), changeId(PROBE), 21);
        assertThat(deep.scannedRows()).isLessThanOrEqualTo(63);
        Plan all = check("变更单 不分状态 第一页 21 张", "TableRangeScan", changes.pageSql(Filter.NONE, new ArrayList<>()),
                Long.MAX_VALUE, 21);
        assertThat(all.scannedRows()).isLessThanOrEqualTo(63);
        // 带筛选：先按索引顺序读，再过滤，最坏读完这个状态的全部（没办完的变更单的量级是几十到几百）
        List<Object> args = new ArrayList<>();
        String filtered = changes.pageSql(new Filter(ScopeChangeType.REDUCE, ScopeChangeStatus.PENDING_REVIEW, "钢厂0007"),
                args);
        args.add(Long.MAX_VALUE);
        args.add(21);
        Plan narrowed = check("变更单 待复核 只看减少的、名称含“钢厂0007” 第一页 21 张", "IndexRangeScan:idx_sc_status_id",
                filtered, args.toArray());
        assertThat(narrowed.scannedRows()).isLessThanOrEqualTo(CHANGES / 20 * 3L);
    }

    @Test
    void 变更单_一家企业自己的走企业和变更单标识的索引() {
        Plan mine = check("变更单 一家企业的 最近 50 张（厂家看自己的；这家有 3 张）", "IndexRangeScan:idx_sc_enterprise",
                changes.listOfEnterpriseSql(), enterpriseId(MILLS / 2), 50);
        assertThat(mine.scannedRows()).isLessThanOrEqualTo(9);
    }

    @Test
    void 变更单_调度任务取到了生效日的_监控取近期已执行的_指标卡数没办完的_都走状态开头的索引() {
        Plan due = check("变更单 调度任务取待生效、生效日到了的 一批 100 张（待生效的共 150 张，到期的约一半）",
                "IndexRangeScan:idx_sc_status_effective", changes.dueSql(),
                ScopeChangeStatus.PENDING_EFFECTIVE.name(), TODAY, 100);
        assertThat(due.scannedRows()).isLessThanOrEqualTo(300);
        Plan executed = check("变更单 近 90 天已执行的 最多 2000 张（监控反复增减；约 1000 张）",
                "IndexRangeScan:idx_sc_status_effective", changes.executedSinceSql(),
                ScopeChangeStatus.EXECUTED.name(), TODAY.minusDays(89), 2000);
        assertThat(executed.scannedRows()).isLessThanOrEqualTo(CHANGES);
        Plan open = check("变更单 数没有办完的（指标卡；读三个状态的索引，共 450 张）", "IndexRangeScan:idx_sc_status_id",
                changes.countOpenSql());
        assertThat(open.scannedRows()).isLessThanOrEqualTo(CHANGES / 20 * 3 * 3L);
    }

    @Test
    void 变更单的大类_一张的和一批的走主键的范围_企业被占着的大类走唯一键() {
        check("变更单的大类 一张变更单的", "TableRangeScan", changes.categoriesOfSql(1), changeId(PROBE));
        Object[] ids = IntStream.range(0, 50).mapToObj(i -> (Object) changeId(PROBE + i)).toArray();
        Plan many = check("变更单的大类 一批 50 张变更单的", "TableRangeScan", changes.categoriesOfSql(50), ids);
        assertThat(many.scannedRows()).isLessThanOrEqualTo(150);
        Object[] enterprises = IntStream.range(0, 50).mapToObj(i -> (Object) enterpriseId(MILLS / 2 + i)).toArray();
        Plan held = check("变更单的大类 50 家企业现在被没办完的变更单占着的（发起时查、可见范围列表里查）",
                "IndexRangeScan:uk_scc_open", changes.openCategoriesSql(50), enterprises);
        assertThat(held.scannedRows()).isLessThanOrEqualTo(150);
    }

    @Test
    void 操作记录_一张变更单的走变更单和记录标识的索引_全部记录按主键倒着读一页() {
        Plan one = check("操作记录 一张变更单的 最近 200 条（这张有 2 条）", "IndexRangeScan:idx_scr_change",
                changes.recordsOfSql(), changeId(PROBE), 200);
        assertThat(one.scannedRows()).isLessThanOrEqualTo(6);
        Plan page = check("操作记录 全部记录 第一页 21 条", "TableRangeScan", changes.recordsPageSql(), Long.MAX_VALUE, 21);
        assertThat(page.scannedRows()).isLessThanOrEqualTo(63);
        Plan deep = check("操作记录 全部记录 从中间接着取 21 条", "TableRangeScan", changes.recordsPageSql(),
                FIRST_RECORD + CHANGES, 21);
        assertThat(deep.scannedRows()).isLessThanOrEqualTo(63);
    }

    @Test
    void 范围外请求_按天取主键的范围_只读窗口里的几天() {
        Plan since = check("范围外请求 近 7 天各账号、大类、入口合计 最近的 200 条（窗口里 2000 行，窗口外 1000 行不读）",
                "TableRangeScan", outRequests.sinceSql(), TODAY.minusDays(6), 200);
        assertThat(since.scannedRows()).isLessThanOrEqualTo(MILLS * 2L * 2);
        Plan totals = check("范围外请求 近 7 天一共多少次、几家企业（指标卡）", "TableRangeScan", outRequests.totalsSql(),
                TODAY.minusDays(6));
        assertThat(totals.scannedRows()).isLessThanOrEqualTo(MILLS * 2L * 2);
    }

    // ---------------------------------------------------------------- 几个入口整体的耗时

    @Test
    void 运营和厂家的几个入口_合起来的耗时_结果对得上() {
        TestClock clock = new TestClock(NOW);
        InMemoryQualificationCategoryLookup categories = InMemoryQualificationCategoryLookup.prototypeCatalog();
        JdbcQualificationStore qualifications = new JdbcQualificationStore(app, db.tables());
        JdbcQualificationApplicationStore applications = new JdbcQualificationApplicationStore(app, db.tables());
        BuyerQueries buyers = new BuyerQueries(new JdbcBuyerStore(app, db.enterpriseTables()));
        ScopeChangeNotifier notifier = new ScopeChangeNotifier(null);
        TestIds ids = new TestIds();
        InMemoryAuditLogger audit = new InMemoryAuditLogger();
        ScopeChangeExecutor executor = new ScopeChangeExecutor(changes, qualifications,
                new QualificationScopeQueries(qualifications, new BuyerGroupLookup(buyers), clock), notifier, ids,
                audit, db.appTransaction(), clock);
        ScopeChangeService service = new ScopeChangeService(changes, qualifications,
                new QualificationChangeApplications(qualifications, applications,
                        new JdbcMaterialItemStore(app, db.tables()), categories, new QualificationNotifier(null), ids),
                categories, buyers, ScopeImpactLookup.UNAVAILABLE, notifier, executor, ids, audit,
                db.appTransaction(), clock);
        ScopeChangeQueries queries = new ScopeChangeQueries(changes, outRequests, qualifications, applications,
                categories, buyers, CategoryPoolLookup.UNAVAILABLE, new ScopeChangeProperties(), clock);
        CurrentUser operator = operator(501);

        KeysetPage<ChangeView> pending = timed("运营看待复核的变更单 一页 20 张（变更单、涉及的大类）",
                () -> call(operator, () -> service.page(null, ScopeChangeStatus.PENDING_REVIEW, null, null, 20)));
        assertThat(pending.items()).hasSize(20);
        assertThat(pending.nextCursor()).isNotNull();
        assertThat(pending.items()).allMatch(item -> item.categories().size() == 1
                && item.change().status() == ScopeChangeStatus.PENDING_REVIEW);

        ChangeDetail detail = timed("运营看一张变更单的详情（变更单、大类、操作记录）",
                () -> call(operator, () -> service.detail(changeId(PROBE))));
        assertThat(detail.view().change().status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
        assertThat(detail.records()).hasSize(2);

        KeysetPage<ScopeChangeRecord> records = timed("运营看操作记录 一页 20 条",
                () -> call(operator, () -> service.records(null, 20)));
        assertThat(records.items()).hasSize(20);

        long mill = enterpriseId(MILLS / 2);
        List<ChangeView> mine = timed("厂家看自己的变更单（资格、变更单、涉及的大类）",
                () -> call(upstreamAdmin(mill), service::mine));
        assertThat(mine).hasSize(3);
        assertThat(mine).extracting(view -> view.change().enterpriseId()).containsOnly(mill);

        Overview overview = timed("指标卡（没办完的三个数、范围外请求、反复增减）", () -> call(operator, queries::overview));
        assertThat(overview.pendingQualification()).isEqualTo(CHANGES / 20);
        assertThat(overview.pendingReview()).isEqualTo(CHANGES / 20);
        assertThat(overview.pendingEffective()).isEqualTo(CHANGES / 20);
        assertThat(overview.outOfScopeEnterprises()).isEqualTo(MILLS);
        assertThat(overview.outOfScopeRequests()).isEqualTo(MILLS / 5 * (1 + 2 + 3 + 4 + 5) * 2L);

        KeysetPage<BuyerScope> scopes = timed("各购买主体的可见范围 一页 50 个（购买主体、成员、资格、登记的大类、没办完的变更单）",
                () -> call(operator, () -> queries.buyerScopes(null, ScopeChangeQueries.MAX_PAGE_SIZE)));
        assertThat(scopes.items()).hasSize(50);
        assertThat(scopes.nextCursor()).isNotNull();
        assertThat(scopes.items()).allMatch(scope -> scope.categories().size() >= 2 && scope.memberCount() == 1);

        OutOfScopeView out = timed("监控：近 7 天对范围外品类的请求 最近的 200 条",
                () -> call(operator, queries::outOfScopeRequests));
        assertThat(out.items()).hasSize(200);
        assertThat(out.items()).extracting(item -> item.lastAt()).isSortedAccordingTo((a, b) -> b.compareTo(a));

        FrequentView frequent = timed("监控：近 90 天反复增减资格大类的厂家（读已执行的变更单和它们的大类，在内存里归并）",
                () -> call(operator, queries::frequentChanges));
        // 一家的三张变更单各是不同的大类，谁也到不了两次
        assertThat(frequent.items()).isEmpty();
        List<ScopeChange> executed = changes.executedSince(TODAY.minusDays(89), 2000);
        assertThat(executed).hasSizeBetween(900, 1100);
    }

    // ---------------------------------------------------------------- 小工具

    private static <T> T call(CurrentUser user, Supplier<T> work) {
        AtomicReference<T> result = new AtomicReference<>();
        as(user, () -> result.set(work.get()));
        return result.get();
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[可见范围变更性能自检] " + line);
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

    /** 量一个查询入口整体的耗时（里面有好几条 SQL）：跑 40 次，取 P95。 */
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

    private static long changeId(int c) {
        return FIRST_CHANGE + c;
    }

    private static long enterpriseId(int i) {
        return FIRST_ENTERPRISE + i;
    }
}
