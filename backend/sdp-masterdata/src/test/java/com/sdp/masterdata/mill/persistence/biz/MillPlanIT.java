package com.sdp.masterdata.mill.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.material.persistence.biz.MaterialItDb;
import com.sdp.masterdata.mill.MillChange.LinkBrand;
import com.sdp.masterdata.mill.MillChange.SaveBrandMatching;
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
 * 性能自检：生产厂家与品牌是小表（测试环境的种子里 7 个生产厂家、9 个品牌）。这里按接近预期上限的规模灌数据
 * （500 个生产厂家、2000 个品牌、每个品牌 2 个适用的大类、每个大类里名称加 2 个别名，
 * 合计 500 + 2000 + 4000 + 12000 = 1.85 万行，守着共用环境“一条测试不超过 2 万行”的上限；
 * 每 10 个品牌里有 1 个关联了企业，一家企业名下 4 个），更新统计信息以后，逐条看查询语句的执行计划和实际扫描的行数，
 * 再量一下各个操作的耗时。表是照迁移脚本建的临时表（it_mat_mpl_ 开头）。
 */
@SdpIntegrationTest
class MillPlanIT {

    private static final int MILLS = 500;
    private static final int BRANDS = 2000;
    private static final int ALIASES_PER_BRAND = 2;
    private static final int OWNERS = 50;
    private static final long FIRST_MILL_ID = 9_593_400_000_000L;
    private static final long FIRST_BRAND_ID = 9_593_500_000_000L;
    private static final long FIRST_SCOPE_ID = 9_593_600_000_000L;
    private static final long FIRST_WORD_ID = 9_593_700_000_000L;
    /** O 线测试用的企业标识段。 */
    private static final long FIRST_OWNER = 9_593_100L;
    private static final List<String> CODES = List.copyOf(MaterialItDb.CATEGORIES.keySet());
    private static final String PIPE = "PIPE";

    private static MaterialItDb db;
    private static ExplainGuard guard;
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Violation> FAILED = new ArrayList<>();

    @BeforeAll
    static void load() {
        db = new MaterialItDb("mpl");
        db.create();
        guard = new ExplainGuard((sql, args) -> db.biz.queryForList(sql, args));

        List<Object[]> mills = new ArrayList<>();
        for (int m = 0; m < MILLS; m++) {
            mills.add(new Object[] {FIRST_MILL_ID + m, "性能自检厂" + m, "性能自检厂" + m});
        }
        List<Object[]> brands = new ArrayList<>();
        List<Object[]> scopes = new ArrayList<>();
        List<Object[]> words = new ArrayList<>();
        for (int b = 0; b < BRANDS; b++) {
            long brandId = FIRST_BRAND_ID + b;
            Long owner = b % 10 == 0 ? owner(b / 10 % OWNERS) : null;
            brands.add(new Object[] {brandId, FIRST_MILL_ID + b % MILLS, name(b), owner, owner == null ? null : "商标注册号",
                    b % 40 == 39 ? "DISABLED" : "ENABLED"});
            for (int c = 0; c < 2; c++) {
                String code = CODES.get((b + c) % CODES.size());
                scopes.add(new Object[] {FIRST_SCOPE_ID + b * 10L + c, brandId, code});
                long wordId = FIRST_WORD_ID + b * 100L + c * 10L;
                words.add(new Object[] {wordId, brandId, code, name(b), name(b).toLowerCase(), "NAME"});
                for (int a = 1; a <= ALIASES_PER_BRAND; a++) {
                    words.add(new Object[] {wordId + a, brandId, code, alias(b, a), alias(b, a).toLowerCase(), "ALIAS"});
                }
            }
        }
        insert("INSERT INTO " + db.millNames.mill() + " (mill_id, name, name_norm, group_name, row_version, "
                + "created_by, created_at, updated_by, updated_at) VALUES ", "(?,?,?,NULL,0,0,NOW(3),0,NOW(3))", mills);
        insert("INSERT INTO " + db.millNames.brand() + " (brand_id, mill_id, name, standard_value, "
                + "owner_enterprise_id, owner_basis, link_note, status, row_version, created_by, created_at, "
                + "updated_by, updated_at) VALUES ", "(?,?,?,0,?,?,NULL,?,0,0,NOW(3),0,NOW(3))", brands);
        insert("INSERT INTO " + db.millNames.brandCategory() + " (id, brand_id, category_code, created_by, "
                + "created_at) VALUES ", "(?,?,?,0,NOW(3))", scopes);
        insert("INSERT INTO " + db.millNames.brandAlias() + " (alias_id, brand_id, category_code, alias, alias_norm, "
                + "kind, created_by, created_at) VALUES ", "(?,?,?,?,?,?,0,NOW(3))", words);
        for (String table : List.of(db.millNames.mill(), db.millNames.brand(), db.millNames.brandCategory(),
                db.millNames.brandAlias())) {
            db.admin.execute("ANALYZE TABLE " + table);
        }
        for (int o = 0; o < OWNERS; o++) {
            db.qualifications.put(owner(o), CODES);
        }
        MaterialItDb.login();
    }

    @AfterAll
    static void dropTables() {
        MaterialItDb.logout();
        System.out.println("==== 生产厂家与品牌：执行计划和耗时（生产厂家 " + (7 + MILLS) + " 行，品牌 " + (9 + BRANDS)
                + " 行，适用的大类 " + (13 + BRANDS * 2) + " 行，词 " + (43 + BRANDS * 2 * (1 + ALIASES_PER_BRAND))
                + " 行）====");
        REPORT.forEach(System.out::println);
        db.close();
    }

    private static long owner(int o) {
        return FIRST_OWNER + o;
    }

    private static String name(int b) {
        return "ITB" + b;
    }

    private static String alias(int b, int a) {
        return "ITB" + b + "简称" + a;
    }

    /** 适用于管材的品牌的序号里的第 i 个。 */
    private static int pipeBrand(int i) {
        // 品牌 b 适用于 CODES[b % 9] 和 CODES[(b + 1) % 9]
        return i * CODES.size() + CODES.indexOf(PIPE);
    }

    private static void insert(String head, String tuple, List<Object[]> rows) {
        int chunk = 500;
        for (int from = 0; from < rows.size(); from += chunk) {
            List<Object[]> part = rows.subList(from, Math.min(rows.size(), from + chunk));
            List<Object> args = new ArrayList<>();
            part.forEach(row -> args.addAll(Arrays.asList(row)));
            db.admin.update(head + String.join(",", Collections.nCopies(part.size(), tuple)), args.toArray());
        }
    }

    /** 不许有全表、全索引扫描，扫描行数不超过预算。 */
    private static void indexed(String label, long budget, String sql, Object... args) {
        Plan plan = guard.analyze(sql, args);
        REPORT.add(String.format("  [走索引] %-30s 扫描 %5d 行（预算 %d）  %s", label, plan.scannedRows(), budget,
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
        REPORT.add(String.format("  [耗时]   %-30s p50=%.1f ms  p95=%.1f ms（%d 次，上限 %.0f ms）", label, p50, p95,
                rounds, p95LimitMillis));
        // 上限放得宽，只用来发现数量级的问题；测试环境是单机的 TiDB，和别的线共用
        assertThat(p95).as(label + " 的 p95 耗时（毫秒）").isLessThan(p95LimitMillis);
    }

    private static Object[] brandIds(int count, int step) {
        Object[] ids = new Object[count];
        for (int i = 0; i < count; i++) {
            ids[i] = FIRST_BRAND_ID + (long) i * step;
        }
        return ids;
    }

    // ---------------------------------------------------------------- 执行计划

    @Test
    void 生产厂家_按标识_按归一以后的名称取_都走索引() {
        indexed("生产厂家：按标识取一个", 1, db.millStore.findMillSql(), FIRST_MILL_ID + 77);
        Object[] ids = new Object[50];
        for (int i = 0; i < 50; i++) {
            ids[i] = FIRST_MILL_ID + i * 9L;
        }
        indexed("生产厂家：按标识取一批（50 个）", 50, db.millStore.findMillsSql(50), ids);
        indexed("生产厂家：按名称判重", 2, db.millStore.findMillByNormSql(), "性能自检厂77");
    }

    @Test
    void 品牌_按标识_按归属企业取_翻页_都走索引() {
        indexed("品牌：按标识取一个", 1, db.millStore.findBrandSql(), FIRST_BRAND_ID + 777);
        indexed("品牌：按标识取一批（50 个）", 50, db.millStore.findBrandsSql(50), brandIds(50, 37));
        // 一家企业名下 4 个品牌
        indexed("品牌：一家企业名下的", 2 * 4, db.millStore.brandsOwnedBySql(1), owner(7));
        indexed("品牌：三家企业名下的", 2 * 12, db.millStore.brandsOwnedBySql(3), owner(7), owner(8), owner(9));
        indexed("品牌：没有品牌的企业", 2, db.millStore.brandsOwnedBySql(1), 9_593_999L);
        indexed("品牌：第一页（50 个）", 51, db.millStore.pageBrandsSql(51), 0L);
        indexed("品牌：接着取（50 个）", 51, db.millStore.pageBrandsSql(51), FIRST_BRAND_ID + 1000);
        indexed("品牌：一个大类的第一页（50 个）", 51, db.millStore.pageBrandIdsOfCategorySql(51), PIPE, 0L);
        indexed("品牌：一个大类的接着取", 51, db.millStore.pageBrandIdsOfCategorySql(51), PIPE, FIRST_BRAND_ID + 1000);
    }

    @Test
    void 适用的大类和词_按品牌取_按大类加写法取_都走索引() {
        indexed("适用的大类：一批品牌的（50 个）", 2L * 50 * 2, db.millStore.categoriesOfSql(50), brandIds(50, 37));
        indexed("适用的大类：一个品牌的", 2 * 2, db.millStore.categoriesOfSql(1), FIRST_BRAND_ID + 777);
        indexed("词：大类里按写法取一个", 2, db.millStore.findWordsSql(1), PIPE, name(pipeBrand(5)).toLowerCase());
        Object[] args = new Object[101];
        args[0] = PIPE;
        for (int i = 0; i < 100; i++) {
            args[i + 1] = alias(pipeBrand(i), 1 + i % ALIASES_PER_BRAND).toLowerCase();
        }
        indexed("词：大类里按写法取一批（100 个）", 2 * 100, db.millStore.findWordsSql(100), args);
        indexed("词：一批品牌的（50 个品牌）", 2L * 50 * 2 * (1 + ALIASES_PER_BRAND), db.millStore.wordsOfSql(50),
                brandIds(50, 37));
        indexed("词：一个品牌的", 2L * 2 * (1 + ALIASES_PER_BRAND), db.millStore.wordsOfSql(1), FIRST_BRAND_ID + 777);
    }

    // ---------------------------------------------------------------- 耗时

    @Test
    void 各个操作的耗时() {
        List<String> batch = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            batch.add(alias(pipeBrand(i), 1 + i % ALIASES_PER_BRAND));
        }
        assertThat(db.brands.resolveAll(PIPE, batch)).hasSizeGreaterThan(90);
        // 品牌 0 关联在企业 owner(0) 名下，适用于 CODES[0]
        assertThat(db.brands.isOwnBrand(owner(0), FIRST_BRAND_ID, CODES.get(0))).isTrue();

        timed("一个写法在大类里归到品牌", 300, 100, () -> db.brands.resolve(PIPE, name(pipeBrand(5))));
        timed("一批写法一起归（100 个）", 100, 300, () -> db.brands.resolveAll(PIPE, batch));
        timed("是不是本厂品牌", 300, 100, () -> db.brands.isOwnBrand(owner(0), FIRST_BRAND_ID, CODES.get(0)));
        timed("一个购买主体（3 家企业）在一个大类里的本厂品牌", 200, 200,
                () -> db.brands.ownBrandIds(List.of(owner(0), owner(1), owner(2)), CODES.get(0)));
        timed("品牌列表一页（50 个，带厂家、大类、别名）", 100, 300, () -> db.brands.page(null, null, 50));
        timed("一个大类的品牌列表一页（50 个）", 100, 300, () -> db.brands.page(PIPE, null, 50));

        int[] n = {0};
        timed("生效：品牌关联到企业", 30, 1000, () -> {
            int b = 1 + 10 * n[0]++;
            return db.millChanges.apply(new LinkBrand(FIRST_BRAND_ID + b, owner(3), "商标注册号 " + b),
                    MaterialItDb.context("MC-PLAN"));
        });
        int[] m = {0};
        timed("生效：保存品牌适用的大类和别名", 30, 1000, () -> {
            int b = 2 + 10 * m[0]++;
            return db.millChanges.apply(new SaveBrandMatching(FIRST_BRAND_ID + b,
                    List.of(CODES.get(b % CODES.size()), CODES.get((b + 1) % CODES.size())),
                    List.of(alias(b, 1), alias(b, 2), "ITB" + b + "新简称")), MaterialItDb.context("MC-PLAN"));
        });
    }
}
