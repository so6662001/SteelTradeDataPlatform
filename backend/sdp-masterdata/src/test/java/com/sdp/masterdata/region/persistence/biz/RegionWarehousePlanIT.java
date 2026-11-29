package com.sdp.masterdata.region.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.region.Region;
import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.RegionSyncInput;
import com.sdp.masterdata.region.RegionSyncService;
import com.sdp.masterdata.region.WarehouseCommands;
import com.sdp.masterdata.region.WarehouseNames;
import com.sdp.masterdata.region.WarehouseStatus;
import com.sdp.masterdata.region.WarehouseView;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import com.sdp.testsupport.guard.Violation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 性能自检：按需求里的规模灌数据（行政区划三千多个代码，标准仓库约 3900 个、名称加别名约 1.5 万个词），
 * 更新统计信息以后，逐条看查询语句的执行计划和实际扫描的行数，再量一下各个操作的耗时。
 * 表是照迁移脚本建的临时表（it_region_plan_ 开头）。
 *
 * <p>两类语句分开看：
 * <ul>
 *   <li>走索引的：计划里不许有全表扫描、全索引扫描，扫描行数不超过预算；</li>
 *   <li>明知道要把整张表或者整个索引读一遍的（按关键字的包含匹配、概况里的计数、同步时读全部代码）：
 *       只要求扫描行数不超过表的大小。这几条和“查询走索引”有出入，表都是几千到一万多行的字典，
 *       原因和实测的数字写在 backend/README.md“地区与标准仓库”和任务汇报里。</li>
 * </ul>
 */
@SdpIntegrationTest
class RegionWarehousePlanIT {

    private static final int DISTRICTS_PER_CITY = 9;
    private static final int WAREHOUSES = 3900;
    /** 一个热门的市里放多少个仓库（其余的平摊到别的市）。 */
    private static final int HOT_CITY_WAREHOUSES = 400;
    private static final int ALIASES_PER_WAREHOUSE = 3;
    private static final String HOT_CITY = "320500";
    private static final long FIRST_ID = 9_520_000_000_000L;
    /** 取一页（20 条，多取 1 条）时扫描行数的预算：索引里的 21 行加上回表的 21 行，再留出存储层一次多读的余量。 */
    private static final long PAGE_BUDGET = 128;
    /** 在一个市里筛选时扫描行数的预算：这个市的索引读一遍，加上回表。 */
    private static final long CITY_BUDGET = 2L * (HOT_CITY_WAREHOUSES + 40);

    private static RegionItDb db;
    private static ExplainGuard guard;
    private static int regionRows;
    private static int wordRows;
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Violation> FAILED = new ArrayList<>();

    @BeforeAll
    static void load() {
        db = new RegionItDb("plan");
        db.create();
        guard = new ExplainGuard((sql, args) -> db.biz.queryForList(sql, args));

        List<Region> cities = db.regions.upTo(RegionLevel.CITY).stream().filter(r -> r.level() == RegionLevel.CITY)
                .toList();
        // 县级：每个地级下面 9 个，代码是地级代码的前四位加 01 到 09
        List<Object[]> districts = new ArrayList<>();
        for (Region city : cities) {
            for (int i = 1; i <= DISTRICTS_PER_CITY; i++) {
                districts.add(new Object[] {city.code().substring(0, 4) + "0" + i, "测试区" + i, 3, city.code()});
            }
        }
        insert("INSERT INTO " + db.region + " (region_code, name, level, parent_code, status, successor_code, sync_id, "
                + "created_at, updated_at) VALUES ", "(?,?,?,?,'ENABLED',NULL,1,NOW(3),NOW(3))", districts);
        regionRows = 376 + districts.size();

        // 仓库：一个热门的市里 400 个，其余平摊；每 10 个里 1 个停用，每 40 个里 1 个标成疑似重复
        List<Object[]> warehouses = new ArrayList<>();
        List<Object[]> words = new ArrayList<>();
        int[] seqByCity = new int[cities.size()];
        int hot = indexOf(cities, HOT_CITY);
        for (int i = 0; i < WAREHOUSES; i++) {
            int cityIndex = i < HOT_CITY_WAREHOUSES ? hot : i % cities.size();
            Region city = cities.get(cityIndex);
            int seq = ++seqByCity[cityIndex];
            long id = FIRST_ID + i;
            String name = city.name() + "钢材物流园" + seq + "号库";
            String address = "测试路" + (i % 97) + "号" + seq + "栋";
            warehouses.add(new Object[] {id, String.format("WH-%s-%03d", city.code(), seq), name, city.parentCode(),
                    city.code(), city.code().substring(0, 4) + "0" + (1 + i % DISTRICTS_PER_CITY), seq, address,
                    WarehouseNames.normalizeAddress(address), i % 10 == 9 ? "DISABLED" : "ENABLED",
                    i % 40 == 5 ? FIRST_ID + i - 1 : null});
            words.add(new Object[] {id * 10, id, city.code(), name, WarehouseNames.normalize(name), "NAME",
                    "STANDARD"});
            for (int a = 1; a <= ALIASES_PER_WAREHOUSE; a++) {
                String alias = city.name() + seq + "号库别名" + a;
                words.add(new Object[] {id * 10 + a, id, city.code(), alias, WarehouseNames.normalize(alias), "ALIAS",
                        "MANUAL"});
            }
        }
        insert("INSERT INTO " + db.warehouse + " (warehouse_id, warehouse_code, name, province_code, city_code, "
                + "district_code, city_seq, address, address_norm, status, dup_of_id, merged_into_id, created_by, "
                + "created_at, updated_by, updated_at) VALUES ", "(?,?,?,?,?,?,?,?,?,?,?,NULL,0,NOW(3),0,NOW(3))",
                warehouses);
        insert("INSERT INTO " + db.alias + " (alias_id, warehouse_id, city_code, alias, alias_norm, kind, source, "
                + "created_by, created_at) VALUES ", "(?,?,?,?,?,?,?,0,NOW(3))", words);
        wordRows = words.size();
        // 变更日志和同步的逐条记录也放一些，翻页的语句才有东西可看
        List<Object[]> logs = new ArrayList<>();
        List<Object[]> items = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            logs.add(new Object[] {FIRST_ID + i, "WAREHOUSE", Long.toString(FIRST_ID + i), "测试库" + i, "UPDATE",
                    "改了地址"});
            items.add(new Object[] {1L, districts.get(i)[0], "ADDED", 3, "测试区", districts.get(i)[3]});
        }
        insert("INSERT INTO " + db.log + " (log_id, object_type, object_id, object_name, action, content, impact, "
                + "operator_id, operator_name, occurred_at) VALUES ", "(?,?,?,?,?,?,NULL,0,'系统',NOW(3))", logs);
        insert("INSERT INTO " + db.item + " (sync_id, region_code, change_type, level, old_name, new_name, "
                + "old_parent_code, new_parent_code, successor_code) VALUES ", "(?,?,?,?,NULL,?,NULL,?,NULL)", items);
        for (String table : List.of(db.region, db.warehouse, db.alias, db.log, db.item, db.sync)) {
            db.admin.execute("ANALYZE TABLE " + table);
        }
        RegionItDb.loginAs(9_520_201L, "性能自检");
    }

    @AfterAll
    static void dropTables() {
        RegionItDb.logout();
        System.out.println("==== 地区与标准仓库：执行计划和耗时（行政区划 " + regionRows + " 行，仓库 " + WAREHOUSES + " 行，词 "
                + wordRows + " 行）====");
        REPORT.forEach(System.out::println);
        db.close();
    }

    private static int indexOf(List<Region> cities, String code) {
        for (int i = 0; i < cities.size(); i++) {
            if (cities.get(i).code().equals(code)) {
                return i;
            }
        }
        throw new IllegalStateException(code);
    }

    private static void insert(String head, String tuple, List<Object[]> rows) {
        int chunk = 500;
        for (int from = 0; from < rows.size(); from += chunk) {
            List<Object[]> part = rows.subList(from, Math.min(rows.size(), from + chunk));
            List<Object> args = new ArrayList<>();
            part.forEach(row -> args.addAll(Arrays.asList(row)));
            db.admin.update(head + String.join(",", Collections.nCopies(part.size(), tuple)),
                    args.toArray());
        }
    }

    /** 走索引的语句：不许有全表、全索引扫描，扫描行数不超过预算。 */
    private static void indexed(String label, long budget, String sql, Object... args) {
        Plan plan = guard.analyze(sql, args);
        REPORT.add(String.format("  [走索引] %-34s 扫描 %5d 行（预算 %d）  %s", label, plan.scannedRows(), budget,
                scans(plan)));
        FAILED.addAll(plan.check(budget));
    }

    /** 一个用例里的语句都看完以后一起报，这样一次能看到全部的数字。 */
    @AfterEach
    void noViolations() {
        List<Violation> failed = List.copyOf(FAILED);
        FAILED.clear();
        Violation.assertNone(failed);
    }

    /** 明知道要整表或整个索引读一遍的语句：扫描行数不超过表的大小。 */
    private static void wholeTable(String label, long tableRows, String sql, Object... args) {
        Plan plan = guard.analyze(sql, args);
        REPORT.add(String.format("  [读整表] %-34s 扫描 %5d 行（表 %d 行）  %s", label, plan.scannedRows(), tableRows,
                scans(plan)));
        assertThat(plan.scannedRows()).as(label + " 扫描的行数").isLessThanOrEqualTo(tableRows);
    }

    private static String scans(Plan plan) {
        return plan.operators().stream().filter(ExplainGuard.Operator::isScan)
                .map(op -> op.name() + "(" + op.accessObject().replaceAll("table:\\w+,? ?", "").trim() + ")")
                .collect(Collectors.joining(" + "));
    }

    private static void timed(String label, int rounds, double p95LimitMillis, Supplier<Object> work) {
        work.get();
        long[] nanos = new long[rounds];
        for (int i = 0; i < rounds; i++) {
            long start = System.nanoTime();
            work.get();
            nanos[i] = System.nanoTime() - start;
        }
        Arrays.sort(nanos);
        double p50 = nanos[rounds / 2] / 1_000_000.0;
        double p95 = nanos[Math.min(rounds - 1, (int) (rounds * 0.95))] / 1_000_000.0;
        REPORT.add(String.format("  [耗时]   %-34s p50=%.1f ms  p95=%.1f ms（%d 次，上限 %.0f ms）", label, p50, p95,
                rounds, p95LimitMillis));
        // 上限放得宽，只用来发现数量级的问题；测试环境是单机的 TiDB，和别的线共用
        assertThat(p95).as(label + " 的 p95 耗时（毫秒）").isLessThan(p95LimitMillis);
    }

    // ---------------------------------------------------------------- 行政区划

    @Test
    void 行政区划_按代码取_取下级_取省和地级_都走索引() {
        indexed("地区：按代码取一个", 1, db.regions.findSql(), "320500");
        indexed("地区：按代码取一批（20 个）", 20, db.regions.findAllSql(20), twentyCodes());
        indexed("地区：一个上级的直接下级", 2 * 13, db.regions.childrenSql(), "320000");
        indexed("地区：省级的全部", 2 * 34, db.regions.upToSql(), 1);
        indexed("地区：省级和地级的全部", 2 * 376, db.regions.upToSql(), 2);
    }

    private static Object[] twentyCodes() {
        return db.regions.upTo(RegionLevel.CITY).stream().map(Region::code).limit(20).toArray();
    }

    @Test
    void 行政区划_按关键字查找_各级个数_读全部代码_是把整张表读一遍() {
        wholeTable("地区：按关键字查找（包含匹配）", regionRows, db.regions.searchSql(), 3, "%苏州%", "苏州%", 200);
        wholeTable("地区：各级启用的个数", regionRows, db.regions.countSql());
        wholeTable("地区：同步时读全部代码", regionRows, db.regions.loadAllSql());
    }

    @Test
    void 同步批次和变更日志_翻页都走索引() {
        indexed("同步：最新的批次", 2, db.syncs.latestSql());
        indexed("同步：按标识取批次", 1, db.syncs.findSql(), 1L);
        indexed("同步：批次列表一页", 21, db.syncs.pageSql(21), Integer.MAX_VALUE);
        indexed("同步：逐条记录第一页", 51, db.syncs.itemPageSql(false, 51), 1L);
        indexed("同步：逐条记录接着取", 51, db.syncs.itemPageSql(true, 51), 1L, "130505", "ADDED");
        indexed("变更日志：一页", 51, db.changeLogs.pageSql(51), Long.MAX_VALUE);
        indexed("变更日志：接着取", 51, db.changeLogs.pageSql(51), FIRST_ID + 1000);
    }

    // ---------------------------------------------------------------- 标准仓库

    @Test
    void 标准仓库_按标识取_列表各种筛选_都走索引() {
        long id = FIRST_ID + 1234;
        indexed("仓库：按标识取一个", 1, db.warehouses.findSql(), id);
        indexed("仓库：按标识取一批（50 个）", 50, db.warehouses.findAllSql(50), ids(50));

        List<Object> args = new ArrayList<>();
        String sql = db.warehouses.pageSql(new JdbcWarehouseStore.Filter(null, null, null, false, null), "", 21, args);
        indexed("仓库列表：不带条件的一页", PAGE_BUDGET, sql, args.toArray());

        args.clear();
        sql = db.warehouses.pageSql(new JdbcWarehouseStore.Filter(null, null, null, false, null), "WH-320500-200", 21,
                args);
        indexed("仓库列表：接着取", PAGE_BUDGET, sql, args.toArray());

        args.clear();
        sql = db.warehouses.pageSql(new JdbcWarehouseStore.Filter(JdbcWarehouseStore.Scope.CITY, HOT_CITY, null, false,
                null), "", 21, args);
        indexed("仓库列表：一个市（400 个）里的一页", PAGE_BUDGET, sql, args.toArray());

        args.clear();
        sql = db.warehouses.pageSql(new JdbcWarehouseStore.Filter(JdbcWarehouseStore.Scope.PROVINCE, "320000", null,
                false, null), "", 21, args);
        indexed("仓库列表：一个省里的一页", PAGE_BUDGET, sql, args.toArray());

        args.clear();
        sql = db.warehouses.pageSql(new JdbcWarehouseStore.Filter(JdbcWarehouseStore.Scope.DISTRICT, "320501", null,
                false, null), "", 21, args);
        indexed("仓库列表：一个区县里的一页", PAGE_BUDGET, sql, args.toArray());

        args.clear();
        sql = db.warehouses.pageSql(new JdbcWarehouseStore.Filter(JdbcWarehouseStore.Scope.CITY, HOT_CITY,
                WarehouseStatus.DISABLED, false, null), "", 21, args);
        indexed("仓库列表：一个市里停用的", CITY_BUDGET, sql, args.toArray());

        args.clear();
        sql = db.warehouses.pageSql(new JdbcWarehouseStore.Filter(JdbcWarehouseStore.Scope.CITY, HOT_CITY, null, true,
                null), "", 21, args);
        indexed("仓库列表：一个市里疑似重复的", CITY_BUDGET, sql, args.toArray());

        args.clear();
        sql = db.warehouses.pageSql(new JdbcWarehouseStore.Filter(null, null, null, false,
                Arrays.stream(ids(500)).map(Long.class::cast).toList()), "", 21, args);
        indexed("仓库列表：关键字的 500 个候选里的一页", 500, sql, args.toArray());

        indexed("仓库：编码以某段文字开头", PAGE_BUDGET, db.warehouses.codePrefixSql(), "WH-3205%", 21);
        indexed("仓库：一个市里启用的仓库的地址", CITY_BUDGET, db.warehouses.enabledAddressesSql(), HOT_CITY);
        indexed("仓库：几个地级里各有多少个", CITY_BUDGET, db.warehouses.countByRegionSql(
                JdbcWarehouseStore.Scope.CITY, 3), HOT_CITY, "320200", "370100");
        indexed("仓库：一个市里下一个序号", 2, "SELECT MAX(city_seq) FROM " + db.warehouse + " WHERE city_code = ?",
                HOT_CITY);
    }

    private static Object[] ids(int count) {
        Object[] ids = new Object[count];
        for (int i = 0; i < count; i++) {
            ids[i] = FIRST_ID + i * 7L;
        }
        return ids;
    }

    @Test
    void 标准仓库的词表_按名称精确查找_取别名_查重_都走索引() {
        String norm = WarehouseNames.normalize("苏州市钢材物流园 7 号库");
        indexed("词表：一个市里按名称精确找", 2, db.warehouses.matchSql(true), HOT_CITY, norm);
        indexed("词表：不分市按名称精确找", 5, db.warehouses.matchSql(false), norm);
        indexed("词表：一个市里查重（4 个词）", 4, db.warehouses.findInCitySql(4), HOT_CITY, norm, "x", "y", "z");
        indexed("词表：一页仓库（20 个）的全部词", 2L * 20 * (1 + ALIASES_PER_WAREHOUSE), db.warehouses.aliasesOfSql(20),
                ids(20));
        assertThat(db.directory.matchByName("苏州市钢材物流园７号库", HOT_CITY)).hasSize(1);
    }

    @Test
    void 标准仓库_按关键字的包含匹配_概况里的计数_是把整张表或整个索引读一遍() {
        wholeTable("词表：按关键字找候选（包含匹配）", wordRows, db.warehouses.keywordSql(), "%物流园7号%", 501);
        wholeTable("仓库：各状态的个数", WAREHOUSES, db.warehouses.countsSql());
        wholeTable("词表：别名的个数", wordRows, db.warehouses.aliasCountSql());
    }

    // ---------------------------------------------------------------- 耗时

    @Test
    void 各个操作的耗时() {
        long id = FIRST_ID + 2345;
        timed("D-20 仓库所在地 statRegionOf", 300, 100, () -> db.directory.statRegionOf(id));
        timed("按上传的仓库名找标准仓库（给了市）", 300, 100,
                () -> db.directory.matchByName("苏州市钢材物流园 7 号库", HOT_CITY));
        timed("按上传的仓库名找标准仓库（没给市）", 300, 100,
                () -> db.directory.matchByName("苏州市钢材物流园 7 号库", null));
        timed("地区：省级和地级的全部（376 行）", 100, 200, () -> db.regionAdmin.list(null, null, null));
        timed("地区：一个地级的下级", 200, 100, () -> db.regionAdmin.list(HOT_CITY, null, null));
        timed("地区：按关键字查找", 100, 200, () -> db.regionAdmin.list(null, "测试区3", null));
        timed("地区概况", 100, 200, () -> db.regionAdmin.summary());
        timed("仓库列表：一个市里的一页（20 条）", 100, 300, () -> db.warehouseAdmin.list(
                new WarehouseCommands.Query(HOT_CITY, null, null, false, null, 20)));
        timed("仓库列表：关键字（命中很多）的一页", 100, 500, () -> db.warehouseAdmin.list(
                new WarehouseCommands.Query(null, "物流园", null, false, null, 20)));
        timed("仓库列表：关键字（命中很少）的一页", 100, 500, () -> db.warehouseAdmin.list(
                new WarehouseCommands.Query(null, "物流园7号", null, false, null, 20)));
        timed("仓库概况", 100, 300, () -> db.warehouseAdmin.summary());

        int[] n = {0};
        timed("新增仓库（热门的市，400 个）", 30, 1000, () -> db.warehouseAdmin.create(new WarehouseCommands.Create(
                "性能自检新增库" + (++n[0]), HOT_CITY, null, "性能自检路 " + n[0] + " 号甲乙丙丁", List.of("性能别名" + n[0]),
                null)));
        List<WarehouseView> created = db.warehouseAdmin.list(new WarehouseCommands.Query(HOT_CITY, "性能自检新增库",
                null, false, null, 100)).items();
        int[] m = {0};
        timed("修改仓库（改名、改别名）", 20, 1000, () -> {
            WarehouseView view = created.get(m[0]++);
            return db.warehouseAdmin.update(view.warehouse().warehouseId(), new WarehouseCommands.Update(
                    view.warehouse().name() + "改", view.warehouse().address(), List.of("性能改别名" + m[0]),
                    WarehouseStatus.ENABLED));
        });
        int[] k = {0};
        long target = created.get(30).warehouse().warehouseId();
        timed("合并仓库", 8, 1000, () -> db.warehouseAdmin.merge(created.get(k[0]++).warehouse().warehouseId(),
                target));

        // 用一份和字典一样大的完整清单比对：读全部代码再在内存里算
        List<RegionSyncInput.Entry> entries = db.regions.loadAll().values().stream()
                .map(r -> new RegionSyncInput.Entry(r.code(), r.level() == RegionLevel.DISTRICT ? r.name() + "改"
                        : r.name(), r.level(), r.parentCode())).toList();
        RegionSyncInput input = new RegionSyncInput("性能自检", "性能自检用的清单", true, entries, List.of());
        timed("同步：比对一份 " + entries.size() + " 行的完整清单", 10, 3000, () -> db.regionSync.preview(input));
        long start = System.nanoTime();
        RegionSyncService.Preview preview = db.regionSync.preview(input);
        db.regionSync.apply(input, preview.baseSyncId());
        double millis = (System.nanoTime() - start) / 1_000_000.0;
        REPORT.add(String.format("  [耗时]   %-34s %.0f ms（1 次）", "同步：生效（" + preview.plan().changes().size()
                + " 条更名）", millis));
        assertThat(preview.plan().changes()).hasSize(regionRows - 376);
        assertThat(millis).as("同步生效的耗时（毫秒）").isLessThan(30_000.0);
    }
}
