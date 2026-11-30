package com.sdp.masterdata.category.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.category.CategoryChange.ChangeAcceptance;
import com.sdp.masterdata.category.CategoryChange.CompatSpec;
import com.sdp.masterdata.category.CategoryChange.CreateProduct;
import com.sdp.masterdata.category.CategoryChange.SaveCompatRules;
import com.sdp.masterdata.category.CategoryChange.UpdateProduct;
import com.sdp.masterdata.category.CategoryDirectory.CategoryTree;
import com.sdp.masterdata.category.CompatRule.Handling;
import com.sdp.masterdata.category.CompatRule.Verdict;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import com.sdp.testsupport.guard.Violation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 性能自检：品类树是小表（上线时 9 个大类、38 个品名），这里按远大于它的规模灌数据
 * （200 个大类、每个大类 30 个品名加 1 个归口项，每个品名 3 条兼容性规则），更新统计信息以后，
 * 逐条看查询语句的执行计划和实际扫描的行数，再量一下各个操作的耗时。
 * 表是照迁移脚本建的临时表（it_cat_plan_ 开头）。
 *
 * <p>两类语句分开看：
 * <ul>
 *   <li>走索引的：计划里不许有全表扫描、全索引扫描，扫描行数不超过预算；</li>
 *   <li>“整棵树一次读出来”用的五条（全部大类、全部品名、全部配置、全部模板、全部维度）：本来就是要把表读一遍，
 *       写成主键上的范围，只要求扫描行数不超过表的大小。实测的数字写在 backend/README.md“品类树、品名与计量”和任务汇报里。</li>
 * </ul>
 */
@SdpIntegrationTest
class CategoryPlanIT {

    private static final int CATEGORIES = 200;
    private static final int PRODUCTS_PER_CATEGORY = 30;
    private static final int RULES_PER_PRODUCT = 3;
    private static final int LOGS = 3000;
    private static final long FIRST_CATEGORY_ID = 9_540_000_000_000L;
    private static final long FIRST_PRODUCT_ID = 9_541_000_000_000L;
    private static final long FIRST_LOG_ID = 9_542_000_000_000L;
    /** 按数量计量的大类：每 10 个里 1 个。 */
    private static final int QUANTITY_EVERY = 10;

    private static CategoryItDb db;
    private static ExplainGuard guard;
    private static int categoryRows;
    private static int productRows;
    private static int compatRows;
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Violation> FAILED = new ArrayList<>();

    @BeforeAll
    static void load() {
        db = new CategoryItDb("plan");
        db.create();
        guard = new ExplainGuard((sql, args) -> db.biz.queryForList(sql, args));

        List<Object[]> categories = new ArrayList<>();
        List<Object[]> products = new ArrayList<>();
        List<Object[]> configs = new ArrayList<>();
        List<Object[]> conversions = new ArrayList<>();
        List<Object[]> rules = new ArrayList<>();
        for (int c = 0; c < CATEGORIES; c++) {
            long categoryId = FIRST_CATEGORY_ID + c;
            boolean quantity = c % QUANTITY_EVERY == 9;
            categories.add(new Object[] {categoryId, String.format("IT_PLAN_%03d", c), "性能自检大类" + c, quantity ? 0 : 1,
                    quantity ? "QUANTITY" : "TONNAGE", c % 7 == 6 ? 0 : 1, 4, 1000 + c * 10,
                    c % 25 == 24 ? "DISABLED" : "ENABLED"});
            for (int p = 0; p <= PRODUCTS_PER_CATEGORY; p++) {
                long productId = productId(c, p);
                boolean longTail = p == PRODUCTS_PER_CATEGORY;
                String name = longTail ? "其他品名" : "性能自检品名" + c + "-" + p;
                long templateId = longTail || quantity ? 7105 : 7101 + (c % 4);
                products.add(new Object[] {productId, categoryId, name, longTail ? "#" + categoryId : name, templateId,
                        quantity && !longTail ? "个" : null, templateId == 7104 ? "KG" : null,
                        templateId == 7104 ? "PER_METER" : null, longTail ? 1 : 0, longTail ? 9990 : (p + 1) * 10});
                configs.add(new Object[] {productId, longTail ? 1 : 2 + p % 4});
                if (longTail) {
                    continue;
                }
                if (quantity) {
                    conversions.add(new Object[] {productId * 10, productId, "只", 1});
                    conversions.add(new Object[] {productId * 10 + 1, productId, "箱", 100});
                }
                for (int r = 0; r < RULES_PER_PRODUCT; r++) {
                    boolean legal = r < 2;
                    rules.add(new Object[] {productId * 10 + r, productId, "GRADE" + (legal ? r : 0),
                            legal ? "LEGAL" : "ILLEGAL", legal ? "NONE" : "TO_MAPPING_QUEUE"});
                }
            }
        }
        insert("INSERT INTO " + db.names.category() + " (category_id, category_code, name, steel, measure_type, "
                + "accepted, target_depth, sort_no, status, row_version, created_by, created_at, updated_by, "
                + "updated_at) VALUES ", "(?,?,?,?,?,?,?,?,?,0,0,NOW(3),0,NOW(3))", categories);
        insert("INSERT INTO " + db.names.product() + " (product_id, category_id, name, name_key, template_id, "
                + "std_quantity_unit, dim2_type, kg_basis, long_tail, sort_no, status, row_version, created_by, "
                + "created_at, updated_by, updated_at) VALUES ", "(?,?,?,?,?,?,?,?,?,?,'ENABLED',0,0,NOW(3),0,NOW(3))",
                products);
        insert("INSERT INTO " + db.names.config() + " (product_id, std_depth, updated_by, updated_at) VALUES ",
                "(?,?,0,NOW(3))", configs);
        insert("INSERT INTO " + db.names.conversion() + " (conv_id, product_id, upload_unit, factor, created_by, "
                + "created_at) VALUES ", "(?,?,?,?,0,NOW(3))", conversions);
        insert("INSERT INTO " + db.names.compat() + " (compat_id, product_id, material_code, verdict, spec_range, "
                + "handling, created_by, created_at) VALUES ", "(?,?,?,?,NULL,?,0,NOW(3))", rules);
        List<Object[]> logs = new ArrayList<>();
        for (int i = 0; i < LOGS; i++) {
            logs.add(new Object[] {FIRST_LOG_ID + i, "PRODUCT", Long.toString(productId(i % CATEGORIES, 0)),
                    "性能自检品名", "UPDATE", "改了名称", "MC-PLAN-" + i});
        }
        insert("INSERT INTO " + db.log + " (log_id, object_type, object_id, object_name, action, content, impact, "
                + "change_ref, operator_id, operator_name, occurred_at) VALUES ", "(?,?,?,?,?,?,NULL,?,0,'系统',NOW(3))",
                logs);
        categoryRows = 9 + categories.size();
        productRows = 38 + products.size();
        compatRows = 47 + rules.size();
        for (String table : List.of(db.names.category(), db.names.product(), db.names.config(),
                db.names.conversion(), db.names.compat(), db.names.template(), db.names.templateDim(), db.log)) {
            db.admin.execute("ANALYZE TABLE " + table);
        }
        CategoryItDb.login();
    }

    @AfterAll
    static void dropTables() {
        CategoryItDb.logout();
        System.out.println("==== 品类树、品名与计量：执行计划和耗时（大类 " + categoryRows + " 行，品名 " + productRows
                + " 行，兼容性规则 " + compatRows + " 行，变更日志 " + LOGS + " 行）====");
        REPORT.forEach(System.out::println);
        db.close();
    }

    private static long productId(int category, int product) {
        return FIRST_PRODUCT_ID + category * 100L + product;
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

    /** 走索引的语句：不许有全表、全索引扫描，扫描行数不超过预算。 */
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

    /** 本来就要把表读一遍的语句：扫描行数不超过表的大小。 */
    private static void wholeTable(String label, long tableRows, String sql, Object... args) {
        Plan plan = guard.analyze(sql, args);
        REPORT.add(String.format("  [读整表] %-30s 扫描 %5d 行（表 %d 行）  %s", label, plan.scannedRows(), tableRows,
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
        REPORT.add(String.format("  [耗时]   %-30s p50=%.1f ms  p95=%.1f ms（%d 次，上限 %.0f ms）", label, p50, p95,
                rounds, p95LimitMillis));
        // 上限放得宽，只用来发现数量级的问题；测试环境是单机的 TiDB，和别的线共用
        assertThat(p95).as(label + " 的 p95 耗时（毫秒）").isLessThan(p95LimitMillis);
    }

    // ---------------------------------------------------------------- 执行计划

    @Test
    void 大类_按标识_按编码_按名称取_都走索引() {
        indexed("大类：按标识取一个", 1, db.store.findCategorySql(), FIRST_CATEGORY_ID + 77);
        Object[] codes = new Object[20];
        for (int i = 0; i < codes.length; i++) {
            codes[i] = String.format("IT_PLAN_%03d", i * 9);
        }
        indexed("大类：按编码取一批（20 个）", 2 * 20, db.store.findCategoriesByCodesSql(20), codes);
        indexed("大类：按编码取一个", 2, db.store.findCategoriesByCodesSql(1), "CONSTRUCTION_STEEL");
        indexed("大类：按名称取", 2, db.store.findCategoryByNameSql(), "性能自检大类77");
    }

    @Test
    void 品名_按标识_按大类_按名称取_取配置_都走索引() {
        long id = productId(77, 5);
        indexed("品名：按标识取一个", 1, db.store.findProductSql(), id);
        indexed("品名：一个大类的全部（31 个）", 2L * (PRODUCTS_PER_CATEGORY + 1), db.store.productsOfSql(),
                FIRST_CATEGORY_ID + 77);
        indexed("品名：按名称判重", 2, db.store.findProductByNameKeySql(), "性能自检品名77-5");
        indexed("品名：一个大类的归口项", 2, db.store.findProductByNameKeySql(),
                JdbcCategoryStore.longTailKey(FIRST_CATEGORY_ID + 77));
        Object[] ids = new Object[PRODUCTS_PER_CATEGORY + 1];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = productId(77, i);
        }
        indexed("配置：一批品名的（31 个）", ids.length, db.store.configsSql(ids.length), ids);
    }

    @Test
    void 换算关系_兼容性规则_变更日志_都走索引() {
        long quantityProduct = productId(9, 5);
        indexed("换算：一个品名的", 2 * 2, db.store.conversionsOfSql(), quantityProduct);
        long id = productId(77, 5);
        indexed("兼容性规则：一个品名的", 2L * RULES_PER_PRODUCT, db.store.compatRulesOfSql(), id);
        indexed("兼容性规则：一个品名配一个牌号", 2 * 2, db.store.compatRulesOfMaterialSql(), id, "GRADE0");
        indexed("变更日志：第一页", 51, db.changeLogs.pageSql(51), Long.MAX_VALUE);
        indexed("变更日志：接着取", 51, db.changeLogs.pageSql(51), FIRST_LOG_ID + 1500);
    }

    @Test
    void 整棵树一次读出来_五条语句各把一张表读一遍() {
        wholeTable("树：全部大类", categoryRows, db.store.allCategoriesSql());
        wholeTable("树：全部品名", productRows, db.store.allProductsSql());
        wholeTable("树：全部品名的配置", productRows, db.store.allConfigsSql());
        wholeTable("树：全部模板", 5, db.store.allTemplatesSql());
        wholeTable("树：全部模板的维度", 8, db.store.allTemplateDimsSql());

        CategoryTree tree = db.directory.tree();
        assertThat(tree.categories()).hasSize(categoryRows);
        assertThat(tree.categories().stream().mapToInt(n -> n.products().size()).sum()).isEqualTo(productRows);
        assertThat(tree.categories()).allSatisfy(node -> assertThat(node.products().get(node.products().size() - 1)
                .product().longTail()).isTrue());
    }

    // ---------------------------------------------------------------- 耗时

    @Test
    void 各个操作的耗时() {
        long id = productId(77, 5);
        long quantityProduct = productId(9, 5);
        timed("整棵树一次读出来（" + categoryRows + " 个大类、" + productRows + " 个品名）", 50, 1000, () -> db.directory.tree());
        timed("按一组大类编码回答（5 个）", 300, 100, () -> db.directory.lookup(List.of("CONSTRUCTION_STEEL",
                "IT_PLAN_009", "IT_PLAN_024", "AUX_MATERIAL", "IT_NOT_THERE")));
        timed("一个品名的详情", 200, 200, () -> db.admins.product(id));
        timed("全部模板", 200, 100, () -> db.admins.templates());
        timed("上传单位和标准单位比", 300, 100, () -> db.directory.matchUnit(quantityProduct, "箱"));
        timed("品名配牌号合不合法", 300, 100, () -> db.directory.checkCompat(id, "GRADE0"));
        timed("变更日志一页（20 条）", 200, 100, () -> db.admins.changeLogs(null, 20));

        int[] n = {0};
        timed("生效：新增品名", 30, 1000, () -> db.changes.apply(new CreateProduct(FIRST_CATEGORY_ID + 3,
                "性能自检新增品名" + (++n[0]), null, "CONSTRUCTION", null, null), CategoryItDb.context("MC-PLAN")));
        int[] m = {0};
        timed("生效：品名改名", 30, 1000, () -> db.changes.apply(UpdateProduct.rename(
                productId(5 + m[0] / PRODUCTS_PER_CATEGORY, m[0] % PRODUCTS_PER_CATEGORY),
                "性能自检改名" + (m[0]++)), CategoryItDb.context("MC-PLAN")));
        int[] k = {0};
        timed("生效：保存兼容性规则（20 条）", 20, 1000, () -> {
            List<CompatSpec> specs = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                specs.add(new CompatSpec("NEW" + k[0] + "-" + i, Verdict.LEGAL, null, Handling.NONE));
            }
            k[0]++;
            return db.changes.apply(new SaveCompatRules(id, specs), CategoryItDb.context("MC-PLAN"));
        });
        boolean[] flag = {false};
        timed("生效：调整受理范围（2 个大类）", 20, 1000, () -> {
            boolean accepted = flag[0];
            flag[0] = !flag[0];
            return db.changes.apply(new ChangeAcceptance(Map.of("IT_PLAN_001", accepted, "IT_PLAN_002", accepted)),
                    CategoryItDb.context("MC-PLAN"));
        });
    }
}
