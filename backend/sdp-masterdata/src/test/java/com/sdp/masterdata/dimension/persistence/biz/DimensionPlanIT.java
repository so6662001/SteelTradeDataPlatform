package com.sdp.masterdata.dimension.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.dimension.DimDef.SpecNorm;
import com.sdp.masterdata.dimension.DimensionChange.AddAlias;
import com.sdp.masterdata.dimension.DimensionChange.AddStdValue;
import com.sdp.masterdata.dimension.DimensionChange.RegisterCandidate;
import com.sdp.masterdata.dimension.DimensionChange.SaveMergeGroup;
import com.sdp.masterdata.dimension.DimensionChange.SaveTheoryWeight;
import com.sdp.masterdata.dimension.NormalizedSpec;
import com.sdp.masterdata.dimension.ProductDimensions;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import com.sdp.testsupport.guard.Violation;
import java.math.BigDecimal;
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
 * 性能自检：这几张表上线时是几十到几百行（初始数据 256 个标准取值、61 行对照表）。这里在初始数据以外再灌进
 * 远大于它的数据（150 个品名，每个品名 2 个维度各 40 个取值、20 个别名、8 版分段、30 个型号的理论重量；
 * 200 个公称口径、300 个合并组、3000 条变更日志），更新统计信息以后逐条看查询语句的执行计划和实际扫描的行数，再量各个操作的耗时。
 * 表是照迁移脚本建的临时表（it_dim_plan_ 开头）；每张表灌的行数都不到 2 万，每批 500 行。
 *
 * <p>两类语句分开看：
 * <ul>
 *   <li>走索引的：计划里不许有全表扫描、全索引扫描，扫描行数不超过预算；</li>
 *   <li>“整张表读出来”的三条（全部维度定义、全部披露路径、整张公称口径对照表）：本来就是要把表读一遍，
 *       写成主键上的范围，只要求扫描行数不超过表的大小。</li>
 * </ul>
 * 实测的数字写在 backend/README.md“统计维度、分段与取值表”和任务汇报里。
 */
@SdpIntegrationTest
class DimensionPlanIT {

    private static final int PRODUCTS = 150;
    private static final int VALUES_PER_DIM = 40;
    private static final int ALIASES_PER_PRODUCT = 20;
    private static final int VERSIONS = 4;
    private static final int BANDS = 6;
    private static final int MEMBERS_PER_SCHEME = 10;
    private static final int WEIGHTS_PER_PRODUCT = 30;
    private static final int DN_CODES = 200;
    private static final int GROUPS = 300;
    private static final int LOGS = 3000;
    /** 每 10 条变更日志里 1 条要回补。 */
    private static final int BACKFILL_EVERY = 10;

    private static final long FIRST_PRODUCT_ID = 9_590_000_000_000L;
    private static final long FIRST_VALUE_ID = 9_591_000_000_000L;
    private static final long FIRST_ALIAS_ID = 9_591_100_000_000L;
    private static final long FIRST_SCHEME_ID = 9_591_200_000_000L;
    private static final long FIRST_BAND_ID = 9_591_300_000_000L;
    private static final long FIRST_MAP_ID = 9_591_400_000_000L;
    private static final long FIRST_GROUP_ID = 9_591_500_000_000L;
    private static final long FIRST_WEIGHT_ID = 9_591_600_000_000L;
    private static final long FIRST_LOG_ID = 9_591_700_000_000L;

    private static final long DIM1 = 71031;
    private static final long DIM2 = 71032;
    private static final long HOT_COIL = 700201;
    private static final long WELDED_PIPE = 700501;
    private static final long SQUARE_TUBE = 700504;
    private static final long H_BEAM = 700601;
    private static final long I_BEAM = 700602;
    private static final long THICKNESS = 71021;

    private static DimensionItDb db;
    private static ExplainGuard guard;
    private static int dnRows;
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Violation> FAILED = new ArrayList<>();

    @BeforeAll
    static void load() {
        db = new DimensionItDb("plan");
        db.create();
        guard = new ExplainGuard((sql, args) -> db.biz.queryForList(sql, args));

        List<Object[]> values = new ArrayList<>();
        List<Object[]> aliases = new ArrayList<>();
        List<Object[]> schemes = new ArrayList<>();
        List<Object[]> bands = new ArrayList<>();
        List<Object[]> members = new ArrayList<>();
        List<Object[]> weights = new ArrayList<>();
        for (int p = 0; p < PRODUCTS; p++) {
            long productId = FIRST_PRODUCT_ID + p;
            for (int v = 0; v < VALUES_PER_DIM; v++) {
                String spec = "IT" + v;
                values.add(new Object[] {valueId(p, 0, v), productId, DIM1, spec, spec, null, spec, (v + 1) * 10,
                        v % 13 == 12 ? "DISABLED" : "ENABLED"});
                BigDecimal wall = new BigDecimal(100 + v * 25).movePointLeft(2).stripTrailingZeros();
                values.add(new Object[] {valueId(p, 1, v), productId, DIM2, wall.toPlainString(),
                        wall.toPlainString(), wall, wall.toPlainString(), (v + 1) * 10,
                        v % 11 == 10 ? "CANDIDATE" : "ENABLED"});
            }
            for (int a = 0; a < ALIASES_PER_PRODUCT; a++) {
                // 一半是全部企业的，一半只对一家企业
                aliases.add(new Object[] {FIRST_ALIAS_ID + p * 100L + a, productId, DIM1, "别名" + a / 2,
                        a % 2 == 0 ? 0 : DimensionItDb.ENTERPRISE_ID + a, "别名" + a / 2, valueId(p, 0, a / 2)});
            }
            for (int d = 0; d < 2; d++) {
                for (int version = 1; version <= VERSIONS; version++) {
                    long schemeId = FIRST_SCHEME_ID + p * 100L + d * 10L + version;
                    schemes.add(new Object[] {schemeId, productId, d == 0 ? DIM1 : DIM2, d == 0 ? "GROUP" : "CUT",
                            version, version == VERSIONS ? "ACTIVE" : "RETIRED"});
                    for (int b = 1; b <= BANDS; b++) {
                        long bandId = FIRST_BAND_ID + schemeId % 100_000_000L * 10 + b;
                        bands.add(new Object[] {bandId, schemeId, b, "段" + b, d == 0 || b == 1 ? null : b * 2,
                                d == 0 || b == BANDS ? null : (b + 1) * 2});
                    }
                    if (d == 0) {
                        for (int m = 0; m < MEMBERS_PER_SCHEME; m++) {
                            members.add(new Object[] {schemeId, "IT" + m, "IT" + m,
                                    FIRST_BAND_ID + schemeId % 100_000_000L * 10 + 1 + m % BANDS});
                        }
                    }
                }
            }
            for (int w = 0; w < WEIGHTS_PER_PRODUCT; w++) {
                weights.add(new Object[] {FIRST_WEIGHT_ID + p * 100L + w, productId, "型号" + w, "型号" + w,
                        new BigDecimal(10 + w)});
            }
        }
        List<Object[]> dnEntries = new ArrayList<>();
        for (int n = 0; n < DN_CODES; n++) {
            // 外径从 10000 毫米起、一个一百，和真的对照表隔得远，不会让别的写法对上
            String dn = "DN" + (9000 + n);
            int od = 10_000 + n * 100;
            dnEntries.add(new Object[] {FIRST_MAP_ID + n * 10L, dn, "STD_OD", "OD:" + od, Integer.toString(od), od});
            dnEntries.add(new Object[] {FIRST_MAP_ID + n * 10L + 1, dn, "OD", "OD:" + (od + 3),
                    Integer.toString(od + 3), od + 3});
            dnEntries.add(new Object[] {FIRST_MAP_ID + n * 10L + 2, dn, "INCH", "IN:性能自检" + n + "寸",
                    "性能自检" + n + "寸", null});
        }
        List<Object[]> groups = new ArrayList<>();
        for (int g = 0; g < GROUPS; g++) {
            for (int m = 0; m < 3; m++) {
                String spec = (5000 + g) + "*" + (6000 + m);
                groups.add(new Object[] {"SQUARE_TUBE", spec, spec, FIRST_GROUP_ID + g});
            }
        }
        List<Object[]> logs = new ArrayList<>();
        for (int i = 0; i < LOGS; i++) {
            boolean backfill = i % BACKFILL_EVERY == 0;
            logs.add(new Object[] {FIRST_LOG_ID + i, backfill ? "ALIAS_ADD" : "VALUE_ADD", backfill ? 1 : 0,
                    backfill ? "ALIAS" : "STD_VALUE", Long.toString(valueId(i % PRODUCTS, 0, 0)), "IT0",
                    FIRST_PRODUCT_ID + i % PRODUCTS, DIM1, backfill ? "别名" + i : null, "IT0",
                    backfill ? "BACKFILL" : "NONE", "性能自检的变更", "MC-PLAN-" + i});
        }

        insert("INSERT INTO " + db.names.value() + " (value_id, product_id, dim_id, code, match_key, num_value, "
                + "display_name, sort_no, status, row_version, created_by, created_at, updated_by, updated_at) VALUES ",
                "(?,?,?,?,?,?,?,?,?,0,0,NOW(3),0,NOW(3))", values);
        insert("INSERT INTO " + db.names.alias() + " (alias_id, product_id, dim_id, match_key, enterprise_id, "
                + "alias_text, value_id, created_by, created_at) VALUES ", "(?,?,?,?,?,?,?,0,NOW(3))", aliases);
        insert("INSERT INTO " + db.names.scheme() + " (scheme_id, product_id, dim_id, band_kind, version_no, "
                + "effective_date, status, created_by, created_at) VALUES ", "(?,?,?,?,?,'2026-11-01',?,0,NOW(3))",
                schemes);
        insert("INSERT INTO " + db.names.band() + " (band_id, scheme_id, seq, name, lower_bound, upper_bound) VALUES ",
                "(?,?,?,?,?,?)", bands);
        insert("INSERT INTO " + db.names.member() + " (scheme_id, match_key, spec_code, band_id) VALUES ",
                "(?,?,?,?)", members);
        insert("INSERT INTO " + db.names.weight() + " (weight_id, product_id, model_code, match_key, kg_per_meter, "
                + "standard, row_version, created_by, created_at, updated_by, updated_at) VALUES ",
                "(?,?,?,?,?,NULL,0,0,NOW(3),0,NOW(3))", weights);
        insert("INSERT INTO " + db.names.dnMap() + " (map_id, dn_code, entry_kind, match_key, entry_text, num_value, "
                + "created_by, created_at) VALUES ", "(?,?,?,?,?,?,0,NOW(3))", dnEntries);
        insert("INSERT INTO " + db.names.mergeGroup() + " (spec_norm, match_key, spec_code, group_id, created_by, "
                + "created_at) VALUES ", "(?,?,?,?,0,NOW(3))", groups);
        insert("INSERT INTO " + db.log + " (log_id, change_type, from_pending, object_type, object_id, object_name, "
                + "product_id, dim_id, enterprise_id, raw_text, target_code, history_handling, content, impact, "
                + "change_ref, operator_id, operator_name, reviewed_at, occurred_at) VALUES ",
                "(?,?,?,?,?,?,?,?,0,?,?,?,?,NULL,?,0,'系统',NOW(3),NOW(3))", logs);
        dnRows = db.count("md_dim_dn_map");
        for (String table : db.itTables()) {
            db.admin.execute("ANALYZE TABLE " + table);
        }
        REPORT.add(String.format("  [数据量] 标准取值 %d 行，别名 %d 行，分段版本 %d 行，段 %d 行，段的成员 %d 行，"
                + "理论重量 %d 行，对照表 %d 行，合并组成员 %d 行，变更日志 %d 行", db.count("md_dim_std_value"),
                db.count("md_dim_std_alias"), db.count("md_dim_band_scheme"), db.count("md_dim_band"),
                db.count("md_dim_band_member"), db.count("md_dim_theory_weight"), dnRows,
                db.count("md_dim_merge_group"), db.count("md_dim_change_log")));
        DimensionItDb.login();
    }

    @AfterAll
    static void dropTables() {
        DimensionItDb.logout();
        System.out.println("==== 统计维度、分段与取值表：执行计划和耗时 ====");
        REPORT.forEach(System.out::println);
        db.close();
    }

    private static long valueId(int product, int dim, int value) {
        return FIRST_VALUE_ID + product * 1000L + dim * 100L + value;
    }

    private static void insert(String head, String tuple, List<Object[]> rows) {
        int chunk = 500;
        assertThat(rows.size()).as("一张表灌的行数").isLessThanOrEqualTo(20_000);
        for (int from = 0; from < rows.size(); from += chunk) {
            List<Object[]> part = rows.subList(from, Math.min(rows.size(), from + chunk));
            List<Object> args = new ArrayList<>();
            part.forEach(row -> args.addAll(Arrays.asList(row)));
            db.admin.update(head + String.join(",", Collections.nCopies(part.size(), tuple)), args.toArray());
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

    /** 本来就要把表读一遍的语句：扫描行数不超过表的大小。 */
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

    // ---------------------------------------------------------------- 执行计划

    @Test
    void 维度定义和披露路径_按维度_按模板取走索引_全部读出来的不超过表的大小() {
        indexed("维度定义：一个品名的两个维度", 4, db.store.defsOfSql(2), DIM1, DIM2, SQUARE_TUBE);
        indexed("披露路径：一个模板的", 4, db.store.rollupOfSql(), 7103L);
        wholeTable("维度定义：全部", db.count("md_dim_def"), db.store.allDefsSql());
        wholeTable("披露路径：全部", db.count("md_dim_rollup"), db.store.allRollupSql());
    }

    @Test
    void 标准取值_按品名_按标识_按写法取_都走索引() {
        long product = FIRST_PRODUCT_ID + 77;
        indexed("标准取值：一个品名的（80 个）", 2L * 2 * VALUES_PER_DIM, db.store.valuesOfSql(), product);
        indexed("标准取值：按标识取一个", 1, db.store.findValueSql(), valueId(77, 0, 5));
        indexed("标准取值：按写法取一个", 2, db.store.findValueByKeySql(), product, DIM1, "IT5");
        indexed("标准取值：按写法取一批（3 个）", 2 * 3, db.store.valuesByKeysSql(3), product, DIM1, "IT5", "IT6", "IT99");
        indexed("标准取值：真的品名的（方矩管）", 2 * 60, db.store.valuesOfSql(), SQUARE_TUBE);
    }

    @Test
    void 别名_按品名_按标识_按写法_按标准取值数_都走索引() {
        long product = FIRST_PRODUCT_ID + 77;
        indexed("别名：一个品名的（20 个）", 2L * ALIASES_PER_PRODUCT, db.store.aliasesOfSql(), product);
        indexed("别名：按标识取一个", 1, db.store.findAliasSql(), FIRST_ALIAS_ID + 77 * 100L + 3);
        indexed("别名：一种写法的（全部企业的和一家的）", 2 * 2, db.store.aliasesByKeySql(), product, DIM1, "别名3");
        indexed("别名：一个标准取值有几个", 2, db.store.countAliasesOfValueSql(), valueId(77, 0, 3));
    }

    @Test
    void 对照表和合并组_按标识取走索引_整张读出来的不超过表的大小() {
        indexed("对照表：按标识取一行", 1, db.store.findDnEntrySql(), FIRST_MAP_ID + 770);
        wholeTable("对照表：整张", dnRows, db.store.allDnEntriesSql());
        // 一族的合并组是主键的一段前缀；现在只有方矩管一族，读出来的就是这一族的全部成员
        indexed("合并组：一族的全部成员（" + (GROUPS * 3 + 6) + " 行）", GROUPS * 3 + 6, db.store.mergeGroupsOfSql(),
                SpecNorm.SQUARE_TUBE.name());
        indexed("合并组：没有成员的一族", 1, db.store.mergeGroupsOfSql(), SpecNorm.NOMINAL_DN.name());
    }

    @Test
    void 分段_现行的_最新的一版_段和成员_都走索引() {
        long product = FIRST_PRODUCT_ID + 77;
        // 一个品名两个维度各 4 版，现行的各 1 版：索引读 8 行、回表 8 行
        indexed("分段：一个品名现行的", 2L * 2 * VERSIONS, db.store.activeSchemesOfSql(), product);
        indexed("分段：一个维度最新的一版", 2, db.store.latestSchemeSql(), product, DIM1);
        long first = FIRST_SCHEME_ID + 77 * 100L + VERSIONS;
        long second = first + 10;
        indexed("分段：两版的段（12 个）", 2L * 2 * BANDS, db.store.bandsOfSql(2), first, second);
        indexed("分段：两版的成员（10 个）", MEMBERS_PER_SCHEME, db.store.membersOfSql(2), first, second);
    }

    @Test
    void 理论重量和变更日志_都走索引() {
        long product = FIRST_PRODUCT_ID + 77;
        indexed("理论重量：一个品名的（30 个）", 2L * WEIGHTS_PER_PRODUCT, db.store.weightsOfSql(), product);
        indexed("理论重量：按型号取一个", 2, db.store.findWeightSql(), product, "型号7");
        indexed("变更日志：第一页", 51, db.changeLogs.pageSql(51), Long.MAX_VALUE);
        indexed("变更日志：接着取", 51, db.changeLogs.pageSql(51), FIRST_LOG_ID + 1500);
        indexed("变更日志：按标识取一条", 1, db.changeLogs.findSql(), FIRST_LOG_ID + 1500);
        indexed("变更日志：要回补的，从头取 100 条", 2 * 100, db.changeLogs.backfillAfterSql(100), 0L);
        indexed("变更日志：要回补的，接着取 100 条", 2 * 100, db.changeLogs.backfillAfterSql(100), FIRST_LOG_ID + 1500);
    }

    // ---------------------------------------------------------------- 耗时

    @Test
    void 各个操作的耗时() {
        timed("一个品名的维度（方矩管）", 100, 500, () -> db.directory.product(SQUARE_TUBE).orElseThrow());
        timed("一个品名的维度（焊管）", 100, 500, () -> db.directory.product(WELDED_PIPE).orElseThrow());
        timed("一个品名的维度（H 型钢）", 100, 500, () -> db.directory.product(H_BEAM).orElseThrow());
        ProductDimensions tube = db.directory.product(SQUARE_TUBE).orElseThrow();
        ProductDimensions pipe = db.directory.product(WELDED_PIPE).orElseThrow();
        ProductDimensions coil = db.directory.product(HOT_COIL).orElseThrow();
        List<String> tubeSpecs = List.of("100*50*2.75", "60×60×3.0", "40*80*2.75", "33*77*2.1", "50*100");
        List<String> pipeSpecs = List.of("DN50*3.5", "60*3.5", "2寸*3.25", "20*2.75", "Φ48.3×3.5");
        List<String> coilSpecs = List.of("2.75*1250*C", "5.75×1500", "3.0*1010*6000", "2.5", "abc");
        int[] round = {0};
        timed("已经取出来的品名上归一一行（不读库）", 2000, 5, () -> {
            int i = round[0]++ % 5;
            NormalizedSpec a = tube.normalize(tubeSpecs.get(i), 0);
            NormalizedSpec b = pipe.normalize(pipeSpecs.get(i), DimensionItDb.ENTERPRISE_ID);
            NormalizedSpec c = coil.normalize(coilSpecs.get(i), 0);
            return List.of(a, b, c);
        });
        timed("取品名再归一一行（每次都读库）", 100, 500,
                () -> db.directory.normalize(SQUARE_TUBE, "100*50*2.75", 0).orElseThrow());
        timed("页面：五个模板的维度和披露路径", 100, 500, () -> db.admins.templates());
        timed("页面：规格归一的规则", 100, 500, () -> db.admins.normRules());
        timed("页面：试一试", 100, 500, () -> db.admins.trial(WELDED_PIPE, "60*3.5"));
        timed("页面：变更日志一页（20 条）", 200, 200, () -> db.admins.changeLogs(null, 20));
        timed("要回补的变更日志（一次 500 条）", 100, 300, () -> db.changeLogs.backfillAfter(0, 500));

        int[] n = {0};
        timed("校验：新增标准规格（不写库）", 30, 1000, () -> {
            db.changes.check(new AddStdValue(SQUARE_TUBE, DIM1, "210*" + (300 + n[0]++), null, null, null));
            return n;
        });
        int[] a = {0};
        timed("生效：新增标准规格", 30, 1500, () -> db.changes.apply(new AddStdValue(SQUARE_TUBE, DIM1,
                "220*" + (300 + a[0]++), null, null, null), DimensionItDb.context("MC-PLAN")));
        int[] c = {0};
        timed("生效：登记候选取值", 30, 1500, () -> db.changes.apply(new RegisterCandidate(HOT_COIL, THICKNESS,
                new BigDecimal(4001 + c[0]++).movePointLeft(2).toPlainString()), DimensionItDb.context("MC-PLAN")));
        long dn50 = db.store.findValueByKey(WELDED_PIPE, DIM1, "DN50").orElseThrow().valueId();
        int[] s = {0};
        timed("生效：登记别名", 30, 1500, () -> db.changes.apply(new AddAlias(dn50, "性能自检叫法" + s[0]++, 0, true),
                DimensionItDb.context("MC-PLAN")));
        int[] w = {0};
        timed("生效：保存理论重量", 30, 1500, () -> db.changes.apply(new SaveTheoryWeight(I_BEAM,
                (900 + w[0]++) + "a", new BigDecimal("88.5"), "GB/T 706"), DimensionItDb.context("MC-PLAN")));
        boolean[] flag = {false};
        timed("生效：调整合并组（一族 " + (GROUPS + 3) + " 个组）", 20, 1500, () -> {
            flag[0] = !flag[0];
            return db.changes.apply(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, 7600003L,
                    flag[0] ? List.of("40*80", "60*60", "80*80") : List.of("40*80", "60*60")),
                    DimensionItDb.context("MC-PLAN"));
        });
    }
}
