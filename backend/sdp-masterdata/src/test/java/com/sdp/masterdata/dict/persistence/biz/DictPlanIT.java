package com.sdp.masterdata.dict.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictCache;
import com.sdp.masterdata.dict.DictContent;
import com.sdp.masterdata.dict.DictJson;
import com.sdp.masterdata.dict.DictSharedCache;
import com.sdp.masterdata.dict.redis.RedisDictSharedCache;
import com.sdp.masterdata.dict.redis.RedisIt;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import com.sdp.testsupport.guard.Violation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * 性能自检：字典读的每一条 SQL 的执行计划和实际扫描的行数，缓存命中和没命中时各条路径的耗时。
 *
 * <p>字典本来就是小表（几十到几百行），读的办法是“整张读出来在内存里拼”，所以这里看的是：版本号核对是不是点查
 * （它是每个信任期都要做一次的）；整张读的那些有没有走成全表扫描算子、扫描的行数是不是就是表里的行数。
 * 先在迁移里的初始数据上看一遍（和现在的测试环境一样大），再把会长大的两张表灌到上线以后的量级
 * （行政区划加 3000 个县级、标准取值加 5000 个、分段加 1000 套历史版本）看一遍。表是照迁移脚本建的临时表（it_dic_plan_ 开头），
 * Redis 的键在 it:dic:plan: 下面，跑完都删掉。结果打印出来，也写到 target/dict-plan-report.txt。
 */
@SdpIntegrationTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DictPlanIT {

    private static final int EXTRA_REGIONS = 3000;
    private static final int EXTRA_VALUES = 5000;
    private static final int OLD_SCHEMES = 1000;
    private static final int ROUNDS = 30;

    private static DictItDb db;
    private static ExplainGuard guard;
    private static RedisDictSharedCache redis;
    private static String prefix;
    private static final List<String> REPORT = new ArrayList<>();

    @BeforeAll
    static void create() {
        db = new DictItDb("plan");
        db.create();
        analyzeTables();
        guard = new ExplainGuard((sql, args) -> db.biz.queryForList(sql, args));
        redis = new RedisDictSharedCache(RedisIt.settings());
        prefix = RedisIt.prefix("plan");
    }

    @AfterAll
    static void drop() throws IOException {
        System.out.println("==== 字典接口与缓存：执行计划和耗时 ====");
        REPORT.forEach(System.out::println);
        Path report = Path.of("target", "dict-plan-report.txt");
        Files.createDirectories(report.getParent());
        Files.write(report, REPORT, StandardCharsets.UTF_8);
        try {
            RedisIt.deleteAll(redis, prefix);
            assertThat(RedisIt.keys(redis, RedisIt.LINE_PREFIX + "plan:")).as("跑完没有留下键").isEmpty();
        } finally {
            redis.close();
            db.close();
        }
    }

    private static void analyzeTables() {
        for (String table : db.tables()) {
            db.admin.execute("ANALYZE TABLE " + db.t(table));
        }
    }

    private static int rows(String table) {
        return db.admin.queryForObject("SELECT COUNT(*) FROM " + db.t(table), Integer.class);
    }

    // ---------------------------------------------------------------- 执行计划

    /** 每条语句读的是哪张表（整张读的，扫描行数的预算就是这张表的行数）。 */
    private static Map<String, String> tableOf() {
        Map<String, String> tables = new LinkedHashMap<>();
        tables.put("categories", "md_category");
        tables.put("products", "md_product");
        tables.put("templates", "md_dimension_template");
        tables.put("templateDims", "md_dimension_template_dim");
        tables.put("unitConversions", "md_product_unit_conv");
        tables.put("dimDefs", "md_dim_def");
        tables.put("activeBandSchemes", "md_dim_band_scheme");
        tables.put("enabledStdValues", "md_dim_std_value");
        tables.put("sharedStdAliases", "md_dim_std_alias");
        tables.put("dnEntries", "md_dim_dn_map");
        tables.put("mergeGroups", "md_dim_merge_group");
        tables.put("theoryWeights", "md_dim_theory_weight");
        tables.put("enabledGrades", "md_material_grade");
        tables.put("gradeAliases", "md_material_alias");
        tables.put("mills", "md_mill");
        tables.put("enabledBrands", "md_brand");
        tables.put("brandCategories", "md_brand_category");
        tables.put("brandAliases", "md_brand_alias");
        tables.put("enabledRegions", "md_region");
        return tables;
    }

    private static void checkPlans(String phase) {
        Map<String, String> statements = db.store.statements();
        Map<String, String> tableOf = tableOf();
        List<Long> schemeIds = db.admin.queryForList("SELECT scheme_id FROM " + db.t("md_dim_band_scheme")
                + " WHERE status = 'ACTIVE' ORDER BY scheme_id LIMIT 2", Long.class);
        assertThat(schemeIds).hasSize(2);
        List<Violation> failed = new ArrayList<>();
        REPORT.add("-- 执行计划（" + phase + "）：语句名  扫描行数/预算  扫描算子(访问对象)");
        for (Map.Entry<String, String> statement : statements.entrySet()) {
            String name = statement.getKey();
            String sql = statement.getValue();
            Object[] args;
            long budget;
            switch (name) {
                case "version" -> {
                    args = new Object[] {DictType.BANDS.code()};
                    budget = 1;
                }
                case "versionPair" -> {
                    args = new Object[] {DictType.DIMENSION_TEMPLATES.code(), DictType.CATEGORY.code()};
                    budget = 2;
                }
                case "latestSync" -> {
                    args = new Object[0];
                    budget = 1;
                }
                case "bands" -> {
                    args = schemeIds.toArray();
                    // 先走索引再回表，一行算两次
                    budget = 2 * db.admin.queryForObject("SELECT COUNT(*) FROM " + db.t("md_dim_band")
                            + " WHERE scheme_id IN (?, ?)", Long.class, args);
                }
                case "bandMembers" -> {
                    args = schemeIds.toArray();
                    budget = db.admin.queryForObject("SELECT COUNT(*) FROM " + db.t("md_dim_band_member")
                            + " WHERE scheme_id IN (?, ?)", Long.class, args);
                }
                default -> {
                    args = new Object[0];
                    String table = tableOf.get(name);
                    assertThat(table).as("语句 " + name + " 要在这里登记它读的是哪张表").isNotNull();
                    budget = rows(table);
                }
            }
            Plan plan = guard.analyze(sql, args);
            REPORT.add(String.format("  %-18s %5d/%-5d %s", name, plan.scannedRows(), budget,
                    plan.operators().stream().filter(ExplainGuard.Operator::isScan)
                            .map(op -> op.name() + "(" + op.accessObject().replaceAll("table:\\w+,? ?", "").trim()
                                    + ")")
                            .collect(Collectors.joining(" + "))));
            failed.addAll(plan.check(budget));
        }
        Violation.assertNone(failed);
    }

    @Test
    @Order(1)
    void 每条语句的执行计划_初始数据() {
        REPORT.add("-- 数据量（初始数据）：" + db.tables().stream().map(table -> table + " " + rows(table))
                .collect(Collectors.joining("，")));
        checkPlans("初始数据");
    }

    @Test
    @Order(1)
    void 核对版本号是点查() {
        Plan one = guard.analyze(db.store.versionSql(1), DictType.BANDS.code());
        Plan two = guard.analyze(db.store.versionSql(2), DictType.DIMENSION_TEMPLATES.code(), DictType.CATEGORY.code());
        Plan sync = guard.analyze(db.store.latestSyncSql());

        // 一种和两种用的是同一条语句（IN 里一个或两个），都是按主键直接取
        assertThat(one.operators()).extracting(ExplainGuard.Operator::name).containsExactly("Batch_Point_Get");
        assertThat(one.scannedRows()).isEqualTo(1);
        assertThat(two.operators()).extracting(ExplainGuard.Operator::name).containsExactly("Batch_Point_Get");
        assertThat(two.scannedRows()).isEqualTo(2);
        assertThat(sync.hasFullScan()).isFalse();
        assertThat(sync.scannedRows()).as("最近一批同步：唯一索引倒着取一行").isLessThanOrEqualTo(1);
    }

    // ---------------------------------------------------------------- 耗时

    @Test
    @Order(2)
    void 各条路径的耗时_初始数据() {
        timings("初始数据");
    }

    @Test
    @Order(3)
    void 灌到上线以后的量级再看一遍_执行计划和耗时() {
        List<Object[]> regions = new ArrayList<>();
        for (int i = 0; i < EXTRA_REGIONS; i++) {
            // 县级代码：前四位是地级的，后两位从 01 起；这里只为了凑行数，挂在 320500 下面
            regions.add(new Object[] {String.format("9%05d", i), "IT_T_M1_06 县级 " + i});
        }
        insert("INSERT INTO " + db.t("md_region") + " (region_code, name, level, parent_code, status, "
                + "successor_code, sync_id, created_at, updated_at) VALUES ", "(?,?,3,'320500','ENABLED',NULL,1,"
                + "NOW(3),NOW(3))", regions);
        List<Object[]> values = new ArrayList<>();
        for (int i = 0; i < EXTRA_VALUES; i++) {
            String code = "IT" + i;
            values.add(new Object[] {9_625_100_000_000L + i, 700101L + (i % 3), code, code, code, 100_000 + i});
        }
        insert("INSERT INTO " + db.t("md_dim_std_value") + " (value_id, product_id, dim_id, code, match_key, "
                + "num_value, display_name, sort_no, status, row_version, created_by, created_at, updated_by, "
                + "updated_at) VALUES ", "(?,?,71011,?,?,NULL,?,?,'ENABLED',0,0,NOW(3),0,NOW(3))", values);
        // 分段的历史版本：每发一版分段，旧的一版留着不删。这里放 1000 套已经被取代的，每套 3 段、3 个成员
        List<Object[]> schemes = new ArrayList<>();
        List<Object[]> bands = new ArrayList<>();
        List<Object[]> members = new ArrayList<>();
        for (int i = 0; i < OLD_SCHEMES; i++) {
            long schemeId = 9_625_200_000_000L + i;
            schemes.add(new Object[] {schemeId, 9_625_300_000L + i / 50, 100 + i % 50});
            for (int seq = 1; seq <= 3; seq++) {
                long bandId = 9_625_400_000_000L + i * 10L + seq;
                bands.add(new Object[] {bandId, schemeId, seq, "IT 段 " + seq});
                members.add(new Object[] {schemeId, "IT" + seq, "IT" + seq, bandId});
            }
        }
        insert("INSERT INTO " + db.t("md_dim_band_scheme") + " (scheme_id, product_id, dim_id, band_kind, "
                + "version_no, effective_date, status, created_by, created_at) VALUES ",
                "(?,?,71011,'GROUP',?,'2026-01-01','RETIRED',0,NOW(3))", schemes);
        insert("INSERT INTO " + db.t("md_dim_band") + " (band_id, scheme_id, seq, name, lower_bound, upper_bound) "
                + "VALUES ", "(?,?,?,?,NULL,NULL)", bands);
        insert("INSERT INTO " + db.t("md_dim_band_member") + " (scheme_id, match_key, spec_code, band_id) VALUES ",
                "(?,?,?,?)", members);
        analyzeTables();
        REPORT.add("-- 数据量（灌大以后）：md_region " + rows("md_region") + "，md_dim_std_value "
                + rows("md_dim_std_value") + "，md_dim_band_scheme " + rows("md_dim_band_scheme") + "，md_dim_band "
                + rows("md_dim_band") + "，md_dim_band_member " + rows("md_dim_band_member") + "，别的不变");

        checkPlans("灌大以后");
        timings("灌大以后");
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

    private static DictCache cache(DictSharedCache shared, Duration trust, String keyPrefix) {
        return new DictCache(db.assembler(), shared, new DictCache.Settings(trust, Duration.ofSeconds(60),
                Duration.ofMinutes(5), 4_000_000, Duration.ofSeconds(5), keyPrefix));
    }

    private static void timings(String phase) {
        String keyPrefix = prefix + (phase.equals("初始数据") ? "a:" : "b:");
        DictJson json = new DictJson();
        REPORT.add("-- 耗时（" + phase + "，毫秒，每条 " + ROUNDS + " 次，p50/p95）："
                + "字典  条目数  文字长度  | 三级都没有（读库装配并存进 Redis） | 进程内没有、Redis 有 | 过了信任期、版本号没变 | 信任期内");
        for (DictType type : DictType.values()) {
            DictContent content = db.assembler().load(type);
            int chars = json.write(content).length();
            assertThat(chars).as(type.code() + " 的文字长度没有超过共用缓存一个值的上限").isLessThan(4_000_000);

            // 三级都没有：新的实例，Redis 里的键先删掉
            double[] cold = timed(() -> {
                RedisIt.deleteAll(redis, keyPrefix);
                return cache(redis, Duration.ZERO, keyPrefix);
            }, fresh -> fresh.get(type));
            // 进程内没有、Redis 有：新的实例
            cache(redis, Duration.ZERO, keyPrefix).get(type);
            double[] sharedHit = timed(() -> cache(redis, Duration.ZERO, keyPrefix), fresh -> {
                DictContent got = fresh.get(type);
                assertThat(fresh.stats().sharedHits()).isEqualTo(1);
                return got;
            });
            // 过了信任期、版本号没变：同一个实例，每次都核对
            DictCache checking = cache(redis, Duration.ZERO, keyPrefix);
            checking.get(type);
            double[] versionMatch = timed(() -> checking, same -> same.get(type));
            assertThat(checking.stats().dbLoads()).isZero();
            // 信任期内：一次读写都没有
            DictCache trusting = cache(redis, Duration.ofHours(1), keyPrefix);
            trusting.get(type);
            double[] localHit = timed(() -> trusting, same -> same.get(type));
            assertThat(trusting.stats().localHits()).isGreaterThanOrEqualTo(ROUNDS);

            REPORT.add(String.format("  %-20s %5d %8d | %7.1f/%-7.1f | %6.1f/%-6.1f | %5.2f/%-5.2f | %.4f/%.4f",
                    type.code(), content.items().size(), chars, cold[0], cold[1], sharedHit[0], sharedHit[1],
                    versionMatch[0], versionMatch[1], localHit[0], localHit[1]));
            // 上限放得宽，只用来发现数量级的问题；测试环境是单机的 TiDB 和 Redis，和别的线共用
            assertThat(cold[1]).as(type.code() + " 读库装配的 p95（毫秒）").isLessThan(3000);
            assertThat(sharedHit[1]).as(type.code() + " 从 Redis 取的 p95（毫秒）").isLessThan(1500);
            assertThat(versionMatch[1]).as(type.code() + " 核对版本号的 p95（毫秒）").isLessThan(300);
            assertThat(localHit[1]).as(type.code() + " 信任期内的 p95（毫秒）").isLessThan(5);
        }
    }

    /** 量 work 的耗时；prepare 不算在里面。返回 p50、p95，毫秒。 */
    private static <T> double[] timed(Supplier<T> prepare, Function<T, Object> work) {
        work.apply(prepare.get());
        long[] nanos = new long[ROUNDS];
        for (int i = 0; i < ROUNDS; i++) {
            T subject = prepare.get();
            long start = System.nanoTime();
            work.apply(subject);
            nanos[i] = System.nanoTime() - start;
        }
        Arrays.sort(nanos);
        return new double[] {nanos[ROUNDS / 2] / 1_000_000.0,
                nanos[Math.min(ROUNDS - 1, (int) (ROUNDS * 0.95))] / 1_000_000.0};
    }
}
