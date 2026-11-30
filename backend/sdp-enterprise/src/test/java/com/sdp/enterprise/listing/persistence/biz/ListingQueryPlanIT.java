package com.sdp.enterprise.listing.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.listing.CheckStatus;
import com.sdp.enterprise.listing.Listing;
import com.sdp.enterprise.listing.ListingItDb;
import com.sdp.enterprise.listing.ListingStatus;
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
 * 性能自检：在一批上架数据的临时表上，看上架、画像、申报、变更记录、匿名编号、申报核对每一条查询的执行计划
 * （实际执行，取实际扫描行数）和耗时。对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行；
 * 普通接口 P95 不超过 500 毫秒。计划和耗时写到 target/listing-perf-report.txt，写汇报时引用。
 *
 * <p>规模：2000 家企业，七张临时表合起来 16400 行，加上一张 500 行的序号表，在“一条测试往共用环境写不超过 2 万行”以内；
 * 造数据一条语句最多写 {@value #LOAD_BATCH} 行，在一个连接上一条一条顺序写；跑完删表。
 * 匿名编号表按 1 亿行设计，这里只在 3600 行上看过计划：它的读写都带企业标识走主键，行数再多计划也不变。
 *
 * <p>数据（i 从 0 到 1999，企业标识是 9526000 加 i）：状态按 i 除以 10 的余数分：0 至 5 已上架（1200 家），
 * 6、7 待审核（400 家），8 已下架（200 家），9 未上架（200 家）；进入状态的时间每三家是同一个时刻（翻页时要靠企业标识分先后）；
 * 每家一版画像、两个申报的大类、两条变更记录；余数是 0 的企业指定了两个购买主体（400 行）；已上架的企业在三个购买主体
 * 那里各有一个匿名编号（3600 行）；i 是 5 的倍数的企业在申报核对的清单里（400 行，待跟进和已提醒各一半）。
 */
@SdpIntegrationTest
class ListingQueryPlanIT {

    /** 造数据时一条语句最多写多少行。 */
    static final int LOAD_BATCH = 500;

    private static final int ENTERPRISES = 2000;
    private static final long FIRST_ENTERPRISE = 9_526_000L;
    private static final long FIRST_BUYER = 95_260_001L;
    private static final long FIRST_CHANGE = 7_000_000_000L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_lst_perf_num");
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 1, 8, 0);

    /** 在线交易类 SQL 的扫描预算和耗时上限。 */
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final double API_P95_MILLIS = 500;

    private static final List<String> REPORT = new ArrayList<>();

    /** 序号在中间的一家已上架、指定了厂家、在核对清单里的企业（除以 10 余 0）。 */
    private static final int PROBE = ENTERPRISES / 2;

    private static ListingItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcListingStore listings;
    private static JdbcDeclarationStore declarations;
    private static JdbcAnonymousCodeStore codes;
    private static JdbcDeclarationCheckStore checks;

    @BeforeAll
    static void loadData() {
        db = ListingItDb.create("it_lst_perf_");
        app = db.app();
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        ListingTables t = db.tables();
        listings = new JdbcListingStore(app, t);
        declarations = new JdbcDeclarationStore(app, t);
        codes = new JdbcAnonymousCodeStore(app, t);
        checks = new JdbcDeclarationCheckStore(app, t);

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
        List<String> tables = List.of(t.listing(), t.target(), t.anonymousCode(), t.profile(), t.declaration(),
                t.changeLog(), t.declarationCheck());
        tables.forEach(table -> db.admin().execute("ANALYZE TABLE " + table));
        report("规模：%d 家企业", ENTERPRISES);
        report("造数据：上架 %d 行，指定厂家名单 %d 行，匿名编号 %d 行，画像 %d 行，经营大类申报 %d 行，变更记录 %d 行，"
                + "申报核对 %d 行；一条语句最多 %d 行，单连接顺序写；共 %d 毫秒", count(t.listing()), count(t.target()),
                count(t.anonymousCode()), count(t.profile()), count(t.declaration()), count(t.changeLog()),
                count(t.declarationCheck()), LOAD_BATCH, loadMillis);
        assertThat(count(t.listing())).isEqualTo(ENTERPRISES);
        assertThat(count(t.target())).isEqualTo(ENTERPRISES / 10 * 2L);
        assertThat(count(t.anonymousCode())).isEqualTo(ENTERPRISES / 10 * 6 * 3L);
        assertThat(count(t.profile())).isEqualTo(ENTERPRISES);
        assertThat(count(t.declaration())).isEqualTo(ENTERPRISES * 2L);
        assertThat(count(t.changeLog())).isEqualTo(ENTERPRISES * 2L);
        assertThat(count(t.declarationCheck())).isEqualTo(ENTERPRISES / 5);
    }

    /** 写序号从 from 起的 {@value #LOAD_BATCH} 家企业的各种行：每条语句最多这么多行。 */
    private static void loadBatch(JdbcTemplate admin, ListingTables t, int from) {
        String all = "(SELECT " + from + " + n AS i FROM " + NUMBERS + ") t";
        String id = FIRST_ENTERPRISE + " + i";
        admin.update("INSERT INTO " + t.listing() + " (enterprise_id, status, version, status_changed_at, mode, "
                + "requested_mode, profile_version, pending_profile_version, latest_profile_version, listed_at, "
                + "created_at, updated_at) SELECT " + id + ", CASE WHEN i % 10 < 6 THEN 'LISTED' WHEN i % 10 < 8 THEN "
                + "'PENDING' WHEN i % 10 = 8 THEN 'DELISTED' ELSE 'NOT_LISTED' END, 2, "
                + "DATE_ADD(?, INTERVAL i DIV 3 MINUTE), CASE WHEN i % 10 = 0 THEN 'DESIGNATED' WHEN i % 10 < 4 THEN "
                + "'REAL_NAME' WHEN i % 10 < 6 THEN 'ANONYMOUS' ELSE 'NONE' END, IF(i % 10 IN (6, 7), 'REAL_NAME', NULL), "
                + "IF(i % 10 IN (6, 7, 9), 0, 1), IF(i % 10 IN (6, 7), 1, NULL), 1, IF(i % 10 < 6, ?, NULL), ?, ? FROM "
                + all, BASE, BASE, BASE, BASE);
        admin.update("INSERT INTO " + t.profile() + " (enterprise_id, version, state, province_code, city_code, "
                + "category_codes, steel_scale_band, coverage, confirmed_by, confirmed_by_name, confirmed_at, "
                + "effective_at, created_at, updated_at) SELECT " + id + ", 1, CASE WHEN i % 10 IN (6, 7) THEN 'PENDING' "
                + "WHEN i % 10 = 9 THEN 'REJECTED' ELSE 'EFFECTIVE' END, '320000', '320200', "
                + "'CONSTRUCTION_STEEL,MEDIUM_PLATE', 'FROM_5_TO_20', 'FULL', (" + id + ") * 10 + 1, '联系人', ?, "
                + "IF(i % 10 IN (6, 7, 9), NULL, ?), ?, ? FROM " + all, BASE, BASE, BASE, BASE);
        for (String code : List.of("CONSTRUCTION_STEEL", "MEDIUM_PLATE")) {
            admin.update("INSERT INTO " + t.declaration() + " (enterprise_id, category_code, version, is_main, "
                    + "effective_from, effective_to, created_at, updated_at) SELECT " + id + ", '" + code + "', 1, "
                    + ("CONSTRUCTION_STEEL".equals(code) ? 1 : 0) + ", ?, NULL, ?, ? FROM " + all, BASE, BASE, BASE);
        }
        for (int k = 0; k < 2; k++) {
            admin.update("INSERT INTO " + t.changeLog() + " (enterprise_id, change_id, change_type, transition, "
                    + "from_status, to_status, mode, profile_version, summary, effective_at, actor_type, "
                    + "actor_user_id, actor_name, occurred_at) SELECT " + id + ", " + FIRST_CHANGE + " + i * 2 + " + k
                    + ", 'STATUS', '" + (k == 0 ? "APPLY" : "APPROVE") + "', '" + (k == 0 ? "NOT_LISTED" : "PENDING")
                    + "', '" + (k == 0 ? "PENDING" : "LISTED") + "', 'REAL_NAME', 1, '造的变更记录', NULL, 'ENTERPRISE', "
                    + "(" + id + ") * 10 + 1, '联系人', ? FROM " + all, BASE);
        }
        admin.update("INSERT INTO " + t.target() + " (enterprise_id, buyer_id, active, created_at, updated_at) SELECT "
                + id + ", " + FIRST_BUYER + ", 1, ?, ? FROM " + all + " WHERE i % 10 = 0", BASE, BASE);
        admin.update("INSERT INTO " + t.target() + " (enterprise_id, buyer_id, active, created_at, updated_at) SELECT "
                + id + ", " + FIRST_BUYER + " + 1, 1, ?, ? FROM " + all + " WHERE i % 10 = 0", BASE, BASE);
        for (int b = 0; b < 3; b++) {
            admin.update("INSERT INTO " + t.anonymousCode() + " (enterprise_id, buyer_id, code_suffix, created_at) "
                    + "SELECT " + id + ", " + (FIRST_BUYER + b) + ", CONCAT('" + (char) ('A' + b) + "', LPAD(i, 4, '0')), "
                    + "? FROM " + all + " WHERE i % 10 < 6", BASE);
        }
        admin.update("INSERT INTO " + t.declarationCheck() + " (enterprise_id, status, version, months, share_percent, "
                + "declared_codes, no_data_codes, undeclared_codes, distribution, remind_count, checked_at, created_at, "
                + "updated_at) SELECT " + id + ", IF(i % 10 = 0, 'FOLLOW_UP', 'REMINDED'), 1, 3, 10, "
                + "'CONSTRUCTION_STEEL,MEDIUM_PLATE', 'MEDIUM_PLATE', 'PIPE', 'CONSTRUCTION_STEEL=80.0,PIPE=20.0', "
                + "IF(i % 10 = 0, 0, 1), ?, ?, ? FROM " + all + " WHERE i % 5 = 0", BASE, BASE, BASE);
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
            Files.write(target.resolve("listing-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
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
        System.out.println("[上架性能自检] " + line);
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

    /** 量一个查询入口整体的耗时：跑 40 次，取 P95。 */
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

    private static long enterpriseId(int i) {
        return FIRST_ENTERPRISE + i;
    }

    /** 隔 7 家取一家，取 100 家。 */
    private static List<Long> hundredEnterprises() {
        return IntStream.range(0, 100).mapToObj(n -> enterpriseId(n * 7 + 1)).toList();
    }

    // ---------------------------------------------------------------- 每一条 SQL 的计划

    @Test
    void 上架_按企业是点查() {
        check("上架 按企业（企业看自己的、每个写操作先读的都是这一条）", "Point_Get", listings.findSql(),
                enterpriseId(PROBE));
    }

    @Test
    void 上架_运营按状态看列表_走状态和进入状态时间的索引_第一页和翻到中间都只读一页() {
        Plan first = check("上架 按状态筛 待审核 第一页 101 家（待审核的共 400 家）", "IndexRangeScan:idx_listing_status",
                listings.statusFirstPageSql(), ListingStatus.PENDING.name(), 101);
        assertThat(first.scannedRows()).as("读一页，不是把待审核的都读出来").isLessThanOrEqualTo(303);
        Listing probe = listings.find(enterpriseId(PROBE + 6)).orElseThrow();
        Plan deep = check("上架 按状态筛 待审核 从中间接着取 101 家", "IndexRangeScan:idx_listing_status",
                listings.statusNextPageSql(), ListingStatus.PENDING.name(), probe.statusChangedAt(),
                probe.enterpriseId(), 101);
        assertThat(deep.scannedRows()).as("翻到多深都只读一页").isLessThanOrEqualTo(303);
        Plan listed = check("上架 按状态筛 已上架 第一页 101 家（已上架的共 1200 家，占六成）",
                "IndexRangeScan:idx_listing_status", listings.statusFirstPageSql(), ListingStatus.LISTED.name(), 101);
        assertThat(listed.scannedRows()).as("占的比例高也只读一页").isLessThanOrEqualTo(303);
    }

    @Test
    void 上架_给新的购买主体补匿名编号时分批扫已上架的企业_每批只读一批() {
        Plan first = check("上架 分批扫 已上架 第一批 100 家", "IndexRangeScan:idx_listing_status",
                listings.statusScanFirstSql(), ListingStatus.LISTED.name(), 100);
        assertThat(first.scannedRows()).isLessThanOrEqualTo(300);
        Listing probe = listings.find(enterpriseId(PROBE)).orElseThrow();
        Plan next = check("上架 分批扫 已上架 从中间接着取 100 家", "IndexRangeScan:idx_listing_status",
                listings.statusScanNextSql(), ListingStatus.LISTED.name(), probe.statusChangedAt(),
                probe.enterpriseId(), 100);
        assertThat(next.scannedRows()).isLessThanOrEqualTo(300);
    }

    @Test
    void 上架_不分状态的列表_按主键的范围_第一页和翻到中间都只读一页() {
        Plan first = check("上架 不筛 第一页 101 家", "TableRangeScan", listings.allPageSql(), Long.MAX_VALUE, 101);
        assertThat(first.scannedRows()).isLessThanOrEqualTo(303);
        Plan deep = check("上架 不筛 翻到中间 101 家", "TableRangeScan", listings.allPageSql(), enterpriseId(PROBE), 101);
        assertThat(deep.scannedRows()).as("翻到多深都只读一页").isLessThanOrEqualTo(303);
    }

    @Test
    void 指定厂家的名单_画像_变更记录_申报_都按企业走主键() {
        Plan targets = check("指定厂家的名单 一家企业的", "TableRangeScan", listings.targetsSql(), enterpriseId(PROBE));
        assertThat(targets.scannedRows()).isLessThanOrEqualTo(4);
        check("画像 一家企业的一版", "Point_Get", listings.findProfileSql(), enterpriseId(PROBE), 1);
        Plan changes = check("变更记录 一家企业的，新的在前，一页 21 条", "TableRangeScan", listings.changesSql(),
                enterpriseId(PROBE), Long.MAX_VALUE, 21);
        assertThat(changes.scannedRows()).isLessThanOrEqualTo(4);
        Plan declared = check("经营大类申报 一家企业此刻生效的", "TableRangeScan", declarations.effectiveSql(),
                enterpriseId(PROBE), BASE.plusDays(1), BASE.plusDays(1));
        assertThat(declared.scannedRows()).isLessThanOrEqualTo(4);
    }

    @Test
    void 匿名编号_一对的点查_一家企业的一页_都带企业标识走主键() {
        check("匿名编号 一家企业在一个购买主体那里的", "Point_Get", codes.findSql(), enterpriseId(PROBE), FIRST_BUYER);
        Plan page = check("匿名编号 一家企业的一页（运营看）", "TableRangeScan", codes.pageSql(), enterpriseId(PROBE), 0L,
                101);
        assertThat(page.scannedRows()).as("只读这一家的三个").isLessThanOrEqualTo(6);
    }

    @Test
    void 申报核对_点查_按状态看清单走状态索引_不分状态按主键的范围() {
        check("申报核对 按企业", "Point_Get", checks.findSql(), enterpriseId(PROBE));
        Plan status = check("申报核对 按状态筛 已提醒 一页 101 家（已提醒的共 200 家）", "IndexRangeScan:idx_ldc_status",
                checks.statusPageSql(), CheckStatus.REMINDED.name(), Long.MAX_VALUE, 101);
        assertThat(status.scannedRows()).isLessThanOrEqualTo(303);
        Plan deep = check("申报核对 按状态筛 已提醒 翻到中间 101 家", "IndexRangeScan:idx_ldc_status",
                checks.statusPageSql(), CheckStatus.REMINDED.name(), enterpriseId(PROBE), 101);
        assertThat(deep.scannedRows()).isLessThanOrEqualTo(303);
        Plan all = check("申报核对 不筛 第一页 101 家", "TableRangeScan", checks.allPageSql(), Long.MAX_VALUE, 101);
        assertThat(all.scannedRows()).isLessThanOrEqualTo(303);
    }

    // ---------------------------------------------------------------- 存取入口整体的耗时

    @Test
    void 一页一百家企业要的批量读取_每个入口的耗时() {
        List<Long> ids = hundredEnterprises();
        assertThat(timed("上架 一批 100 家企业的", () -> listings.findByIds(ids))).hasSize(100);
        assertThat(timed("画像 一批 100 家企业现行的和等审核的", () -> listings.openProfilesOf(ids))).isNotEmpty();
        assertThat(timed("经营大类申报 一批 100 家企业此刻生效的",
                () -> declarations.effectiveAt(ids, BASE.plusDays(1)))).hasSize(200);
        assertThat(timed("匿名编号 一个购买主体下面 100 家企业的（补编号时查哪些还没有）",
                () -> codes.findForEnterprises(ids, FIRST_BUYER))).isNotEmpty();
        assertThat(timed("匿名编号 一家企业在 3 个购买主体那里的", () -> codes.findForBuyers(enterpriseId(PROBE),
                List.of(FIRST_BUYER, FIRST_BUYER + 1, FIRST_BUYER + 2)))).hasSize(3);
        assertThat(timed("指定厂家的名单 这个购买主体在不在一家企业的名单里",
                () -> listings.isTarget(enterpriseId(PROBE), FIRST_BUYER))).isTrue();
    }
}
