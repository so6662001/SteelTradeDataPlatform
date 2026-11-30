package com.sdp.masterdata.material.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.material.MaterialChange.SaveGradeAliases;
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
 * 性能自检：材质牌号是小表（上线时 23 个牌号、102 个词）。这里按接近预期上限的规模灌数据
 * （2000 个牌号、每个牌号 1 个标准写法加 3 个别名共 8000 个词、2000 条变更日志，合计 1.2 万行，
 * 守着共用环境“一条测试不超过 2 万行”的上限），更新统计信息以后，逐条看查询语句的执行计划和实际扫描的行数，
 * 再量一下各个操作的耗时。表是照迁移脚本建的临时表（it_mat_gpl_ 开头）。
 */
@SdpIntegrationTest
class MaterialPlanIT {

    private static final int GRADES = 2000;
    private static final int ALIASES_PER_GRADE = 3;
    private static final int LOGS = 2000;
    private static final long FIRST_GRADE_ID = 9_593_100_000_000L;
    private static final long FIRST_WORD_ID = 9_593_200_000_000L;
    private static final long FIRST_LOG_ID = 9_593_300_000_000L;

    private static MaterialItDb db;
    private static ExplainGuard guard;
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Violation> FAILED = new ArrayList<>();

    @BeforeAll
    static void load() {
        db = new MaterialItDb("gpl");
        db.create();
        guard = new ExplainGuard((sql, args) -> db.biz.queryForList(sql, args));

        List<Object[]> grades = new ArrayList<>();
        List<Object[]> words = new ArrayList<>();
        for (int g = 0; g < GRADES; g++) {
            long gradeId = FIRST_GRADE_ID + g;
            String code = code(g);
            grades.add(new Object[] {gradeId, code, "性能自检钢种" + g % 40, g % 50 == 49 ? "DISABLED" : "ENABLED"});
            words.add(new Object[] {FIRST_WORD_ID + g * 10L, gradeId, code, code.toLowerCase(), "NAME"});
            for (int a = 1; a <= ALIASES_PER_GRADE; a++) {
                String alias = alias(g, a);
                words.add(new Object[] {FIRST_WORD_ID + g * 10L + a, gradeId, alias, alias.toLowerCase(), "ALIAS"});
            }
        }
        insert("INSERT INTO " + db.materialNames.grade() + " (grade_id, grade_code, steel_family, standard, gb_grade, "
                + "astm_grade, jis_grade, en_grade, status, row_version, created_by, created_at, updated_by, "
                + "updated_at) VALUES ", "(?,?,?,NULL,NULL,NULL,NULL,NULL,?,0,0,NOW(3),0,NOW(3))", grades);
        insert("INSERT INTO " + db.materialNames.alias() + " (alias_id, grade_id, alias, alias_norm, kind, created_by, "
                + "created_at) VALUES ", "(?,?,?,?,?,0,NOW(3))", words);
        List<Object[]> logs = new ArrayList<>();
        for (int i = 0; i < LOGS; i++) {
            logs.add(new Object[] {FIRST_LOG_ID + i, Long.toString(FIRST_GRADE_ID + i % GRADES), code(i % GRADES),
                    "MC-PLAN-" + i});
        }
        insert("INSERT INTO " + db.itName("md_material_change_log") + " (log_id, object_type, object_id, "
                + "object_name, action, content, impact, change_ref, operator_id, operator_name, occurred_at) VALUES ",
                "(?,'GRADE',?,?,'ALIAS','加了别名',NULL,?,0,'系统',NOW(3))", logs);
        for (String table : List.of(db.materialNames.grade(), db.materialNames.alias(),
                db.itName("md_material_change_log"))) {
            db.admin.execute("ANALYZE TABLE " + table);
        }
        MaterialItDb.login();
    }

    @AfterAll
    static void dropTables() {
        MaterialItDb.logout();
        System.out.println("==== 材质牌号与别名：执行计划和耗时（牌号 " + (23 + GRADES) + " 行，词 "
                + (102 + GRADES * (1 + ALIASES_PER_GRADE)) + " 行，变更日志 " + LOGS + " 行）====");
        REPORT.forEach(System.out::println);
        db.close();
    }

    private static String code(int g) {
        return "ITG" + g;
    }

    private static String alias(int g, int a) {
        return "ITG" + g + "别名" + a;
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

    // ---------------------------------------------------------------- 执行计划

    @Test
    void 牌号_按标识_按标准牌号取_翻页_都走索引() {
        indexed("牌号：按标识取一个", 1, db.materialStore.findGradeSql(), FIRST_GRADE_ID + 777);
        Object[] ids = new Object[50];
        Object[] codes = new Object[50];
        for (int i = 0; i < 50; i++) {
            ids[i] = FIRST_GRADE_ID + i * 37L;
            codes[i] = code(i * 37);
        }
        indexed("牌号：按标识取一批（50 个）", 50, db.materialStore.findGradesSql(50), ids);
        indexed("牌号：按标准牌号取一个", 2, db.materialStore.findGradesByCodesSql(1), "HRB400E");
        indexed("牌号：按标准牌号取一批（50 个）", 2 * 50, db.materialStore.findGradesByCodesSql(50), codes);
        indexed("牌号：第一页（50 个）", 51, db.materialStore.pageGradesSql(51), 0L);
        indexed("牌号：接着取（50 个）", 51, db.materialStore.pageGradesSql(51), FIRST_GRADE_ID + 1000);
    }

    @Test
    void 词_按归一以后的写法取_按牌号取_都走索引() {
        indexed("词：按写法取一个", 2, db.materialStore.findWordsSql(1), "hrb400e");
        Object[] norms = new Object[100];
        for (int i = 0; i < 100; i++) {
            norms[i] = alias(i * 19, 1 + i % ALIASES_PER_GRADE).toLowerCase();
        }
        indexed("词：按写法取一批（100 个）", 2 * 100, db.materialStore.findWordsSql(100), norms);
        Object[] ids = new Object[50];
        for (int i = 0; i < 50; i++) {
            ids[i] = FIRST_GRADE_ID + i * 37L;
        }
        indexed("词：一批牌号的（50 个牌号）", 2L * 50 * (1 + ALIASES_PER_GRADE), db.materialStore.wordsOfSql(50), ids);
        indexed("词：一个牌号的", 2L * (1 + ALIASES_PER_GRADE), db.materialStore.wordsOfSql(1), FIRST_GRADE_ID + 777);
    }

    @Test
    void 变更日志_从新到旧翻页_走主键() {
        indexed("变更日志：第一页", 51, db.changeLogs.pageSql(51), Long.MAX_VALUE);
        indexed("变更日志：接着取", 51, db.changeLogs.pageSql(51), FIRST_LOG_ID + 1000);
    }

    // ---------------------------------------------------------------- 耗时

    @Test
    void 各个操作的耗时() {
        List<String> batch = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            batch.add(alias(i * 19, 1 + i % ALIASES_PER_GRADE));
        }
        timed("一个写法归到牌号", 300, 100, () -> db.materials.resolve("itg777别名2"));
        timed("一批写法一起归（100 个）", 100, 300, () -> db.materials.resolveAll(batch));
        timed("兼容性规则核对牌号（20 个）", 200, 100, () -> db.materials.unknown(batch.subList(0, 20)));
        timed("牌号列表一页（50 个，带别名）", 100, 300, () -> db.materials.page(null, 50));
        timed("变更日志一页（20 条）", 200, 100, () -> db.changeLogs.page(null, 20));

        int[] n = {0};
        timed("生效：保存一个牌号的别名", 30, 1000, () -> {
            int i = n[0]++;
            return db.materialChanges.apply(new SaveGradeAliases(FIRST_GRADE_ID + i,
                    List.of(alias(i, 1), alias(i, 2), "ITG" + i + "新别名")), MaterialItDb.context("MC-PLAN"));
        });
        assertThat(db.materials.resolve("ITG0新别名")).isPresent();
    }
}
