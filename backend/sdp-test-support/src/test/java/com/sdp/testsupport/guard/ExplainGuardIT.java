package com.sdp.testsupport.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import com.sdp.testsupport.it.ItDb;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 连真的 TiDB 看执行计划：造一张三个月分区、三万六千行的“大表”，
 * 合规的查询放行，全表扫描、没做分区裁剪、扫描行数超预算的被拦住。
 * 表名以 it_ 开头，测试结束时删掉。
 */
@SdpIntegrationTest
class ExplainGuardIT {

    /** 这个类里有违规例子和合规例子的规则。GuardRuleExamplesTest 用它确认每条规则都有例子。 */
    static final Set<GuardRule> RULES_WITH_EXAMPLES = EnumSet.of(GuardRule.PLAN_FULL_SCAN,
            GuardRule.PLAN_PARTITION_ALL, GuardRule.PLAN_SCAN_BUDGET);

    private static final String TABLE = "it_guard_sales_line";
    private static final int ENTERPRISES = 20;
    private static final int ROWS_PER_ENTERPRISE_PER_MONTH = 600;
    private static final List<LocalDate> MONTHS = List.of(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1),
            LocalDate.of(2026, 3, 1));

    private static JdbcTemplate jdbc;
    private static ExplainGuard guard;

    @BeforeAll
    static void 造数据() {
        jdbc = ItDb.admin(SdpDatabase.DETAIL);
        ItDb.drop(SdpDatabase.DETAIL, TABLE);
        jdbc.execute(GuardSamples.SALES_LINE.replace("CREATE TABLE sales_line", "CREATE TABLE " + TABLE)
                .replace("PARTITION p202602 VALUES LESS THAN ('2026-03-01')",
                        "PARTITION p202602 VALUES LESS THAN ('2026-03-01'),\n"
                                + "    PARTITION p202603 VALUES LESS THAN ('2026-04-01')"));
        long lineId = 1;
        for (LocalDate month : MONTHS) {
            for (int enterprise = 1; enterprise <= ENTERPRISES; enterprise++) {
                // 一条语句 600 行，一家企业一个月一条
                StringBuilder sql = new StringBuilder("INSERT INTO " + TABLE
                        + " (enterprise_id, biz_date, line_id, sku_id, doc_no, qty, price_enc, created_at) VALUES ");
                List<Object> args = new ArrayList<>();
                for (int i = 0; i < ROWS_PER_ENTERPRISE_PER_MONTH; i++) {
                    sql.append(i == 0 ? "" : ",").append("(?,?,?,?,?,?,NULL,NOW(3))");
                    args.add(1000L + enterprise);
                    args.add(month.plusDays(i % 28));
                    args.add(lineId);
                    args.add(lineId % 50);
                    args.add("D" + lineId);
                    args.add(1);
                    lineId++;
                }
                jdbc.update(sql.toString(), args.toArray());
            }
        }
        jdbc.execute("ANALYZE TABLE " + TABLE);
        guard = new ExplainGuard((sql, args) -> jdbc.queryForList(sql, args));
    }

    @AfterAll
    static void 清理() {
        ItDb.drop(SdpDatabase.DETAIL, TABLE);
    }

    private static List<GuardRule> rules(List<Violation> violations) {
        return violations.stream().map(Violation::rule).distinct().toList();
    }

    @Test
    void 合规_带企业标识和业务日期范围_是主键范围扫描_只进一个分区_扫描行数在预算内() {
        Plan plan = guard.analyze("SELECT line_id, sku_id, qty FROM " + TABLE
                + " WHERE enterprise_id = ? AND biz_date >= ? AND biz_date < ?",
                1001L, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 1));

        assertThat(plan.check(1_000)).isEmpty();
        plan.assertOk(1_000);
        assertThat(plan.hasFullScan()).isFalse();
        assertThat(plan.partitions()).containsExactly("p202602");
        assertThat(plan.operators()).anyMatch(operator -> operator.name().equals("TableRangeScan"));
        // 一家企业一个月正好 600 行，别家的、别的月份的一行都没碰
        assertThat(plan.scannedRows()).isEqualTo(ROWS_PER_ENTERPRISE_PER_MONTH);
    }

    @Test
    void 合规_只看计划不执行_用估计行数对预算() {
        Plan plan = guard.explain("SELECT line_id, qty FROM " + TABLE
                + " WHERE enterprise_id = ? AND biz_date BETWEEN ? AND ?",
                1002L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

        assertThat(plan.check(2_000)).isEmpty();
        assertThat(plan.partitions()).containsExactly("p202601");
        assertThat(plan.scannedRows()).isBetween(100L, 2_000L);
    }

    @Test
    void 合规_键集分页只扫一页多一点() {
        KeysetSpec spec = KeysetSpec.descending("biz_date", "line_id");
        String sql = "SELECT biz_date, line_id, qty FROM " + TABLE + " WHERE enterprise_id = ? AND biz_date >= ? AND "
                + spec.predicate() + " ORDER BY " + spec.orderBy() + " LIMIT " + spec.fetchSize(50);

        Plan plan = guard.analyze(sql, 1003L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 15), 999_999L);

        assertThat(plan.check(200)).isEmpty();
        assertThat(plan.scannedRows()).isLessThanOrEqualTo(200);
    }

    @Test
    void 合规_走企业标识开头的二级索引() {
        Plan plan = guard.analyze("SELECT line_id FROM " + TABLE + " WHERE enterprise_id = ? AND sku_id = ? "
                + "AND biz_date >= ? AND biz_date < ?", 1004L, 7L, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 4, 1));

        assertThat(plan.check(1_000)).isEmpty();
    }

    @Test
    void 违规_不带企业标识_全表扫描被拦住() {
        Plan plan = guard.explain("SELECT line_id, qty FROM " + TABLE + " WHERE biz_date >= ? AND biz_date < ?",
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 1));

        assertThat(plan.hasFullScan()).isTrue();
        assertThat(rules(plan.check(Long.MAX_VALUE))).containsExactly(GuardRule.PLAN_FULL_SCAN);
        assertThatThrownBy(() -> plan.assertOk(Long.MAX_VALUE)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("PLAN_FULL_SCAN").hasMessageContaining("TableFullScan");
    }

    @Test
    void 违规_按单据号查却没有可用的索引前缀_全表或全索引扫描被拦住() {
        Plan plan = guard.explain("SELECT line_id FROM " + TABLE + " WHERE doc_no = ?", "D100");

        assertThat(rules(plan.check(Long.MAX_VALUE))).contains(GuardRule.PLAN_FULL_SCAN);
    }

    @Test
    void 违规_不带业务日期_没有做分区裁剪被拦住() {
        Plan plan = guard.analyze("SELECT line_id, qty FROM " + TABLE + " WHERE enterprise_id = ?", 1005L);

        assertThat(plan.partitions()).containsExactly("all");
        assertThat(rules(plan.check(Long.MAX_VALUE))).containsExactly(GuardRule.PLAN_PARTITION_ALL);
    }

    @Test
    void 违规_扫描行数超过预算被拦住() {
        String sql = "SELECT line_id, qty FROM " + TABLE + " WHERE enterprise_id = ? AND biz_date >= ? AND biz_date < ?";
        Object[] args = {1006L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1)};

        // 两个月 1200 行：预算 1000 行不够，1200 行正好够
        Plan plan = guard.analyze(sql, args);
        assertThat(plan.scannedRows()).isEqualTo(2L * ROWS_PER_ENTERPRISE_PER_MONTH);
        assertThat(rules(plan.check(1_000))).containsExactly(GuardRule.PLAN_SCAN_BUDGET);
        assertThat(plan.check(1_000).get(0).message()).contains("实际扫描 1200 行").contains("预算 1000 行");
        assertThat(plan.check(1_200)).isEmpty();
        // 只看计划时用估计值，同样会被拦住
        assertThat(rules(guard.explain(sql, args).check(100))).containsExactly(GuardRule.PLAN_SCAN_BUDGET);
    }

    @Test
    void 文本检查和执行计划的结论一致_文本检查放行的查询计划也合规() {
        MigrationCatalog catalog = MigrationCatalog.builder()
                .script("detail", "V1__it.sql", GuardSamples.SALES_LINE.replace("sales_line", TABLE))
                .partitionsConf("sdp_detail." + TABLE + " 3 14 archive -\n").build();
        SqlGuard sqlGuard = new SqlGuard(catalog);
        String good = "SELECT line_id, qty FROM " + TABLE + " WHERE enterprise_id = ? AND biz_date = ?";
        String bad = "SELECT line_id, qty FROM " + TABLE + " WHERE sku_id = ?";

        assertThat(sqlGuard.check("detail", good, "例子")).isEmpty();
        assertThat(guard.analyze(good, 1007L, LocalDate.of(2026, 3, 5)).check(100)).isEmpty();
        assertThat(rules(sqlGuard.check("detail", bad, "例子"))).containsExactly(GuardRule.SQL_BIG_ENTERPRISE,
                GuardRule.SQL_BIG_DATE_RANGE);
        assertThat(rules(guard.explain(bad, 7L).check(Long.MAX_VALUE))).contains(GuardRule.PLAN_FULL_SCAN);
    }

    @Test
    void 写入语句只能看计划_不会被真的执行() {
        assertThatThrownBy(() -> guard.analyze("DELETE FROM " + TABLE + " WHERE enterprise_id = ?", 1001L))
                .isInstanceOf(IllegalArgumentException.class);

        Plan plan = guard.explain("DELETE FROM " + TABLE + " WHERE enterprise_id = ? AND biz_date = ?", 1001L,
                LocalDate.of(2026, 1, 1));
        assertThat(plan.check(1_000)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + TABLE + " WHERE enterprise_id = ? AND biz_date = ?",
                Long.class, 1001L, LocalDate.of(2026, 1, 1))).isPositive();
    }
}
