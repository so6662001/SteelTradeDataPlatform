package com.sdp.testsupport.guard;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 连真的 TiDB 看一条 SQL 的执行计划：有没有全表扫描、有没有做分区裁剪、扫描行数有没有超预算。
 *
 * <p>这个类不直接用 JDBC（架构规则不允许），由测试把“怎么执行查询”传进来：
 * <pre>
 * ExplainGuard guard = new ExplainGuard((sql, args) -&gt; jdbcTemplate.queryForList(sql, args));
 * guard.analyze("SELECT line_id, qty FROM sales_line WHERE enterprise_id = ? AND biz_date &gt;= ? AND biz_date &lt; ?",
 *         enterpriseId, from, to).assertOk(2_000);
 * </pre>
 *
 * 执行计划跟数据量和统计信息有关：测试里先造几万行数据并执行 ANALYZE TABLE，再来检查。
 */
public final class ExplainGuard {

    /** 执行一条查询，返回每行“列名到值”。 */
    @FunctionalInterface
    public interface QueryRunner {
        List<Map<String, Object>> query(String sql, Object... args);
    }

    private static final Pattern OPERATOR = Pattern.compile("([A-Za-z_]+)_\\d+");
    private static final Pattern PARTITION = Pattern.compile("partition:([\\w,]+)");
    private static final Pattern PROCESS_KEYS = Pattern.compile("total_process_keys: ?(\\d+)");

    private final QueryRunner runner;

    public ExplainGuard(QueryRunner runner) {
        this.runner = runner;
    }

    /** 只看计划，不执行。扫描行数用的是优化器的估计值。 */
    public Plan explain(String sql, Object... args) {
        return new Plan(sql, runner.query("EXPLAIN " + sql, args), false);
    }

    /** 真的执行一遍（只用于查询语句），扫描行数是实际值。 */
    public Plan analyze(String sql, Object... args) {
        if (!sql.trim().toUpperCase(Locale.ROOT).startsWith("SELECT")) {
            throw new IllegalArgumentException("analyze 会真的执行语句，只用于 SELECT；写入语句用 explain");
        }
        return new Plan(sql, runner.query("EXPLAIN ANALYZE " + sql, args), true);
    }

    /** 计划里的一个算子。 */
    public record Operator(String name, double estimatedRows, long actualRows, String accessObject,
            String operatorInfo, long processedKeys) {

        public boolean isScan() {
            return name.endsWith("Scan") || name.equals("Point_Get") || name.equals("Batch_Point_Get");
        }

        public boolean isFullScan() {
            return name.equals("TableFullScan") || name.equals("IndexFullScan");
        }
    }

    /** 一条 SQL 的执行计划。 */
    public static final class Plan {

        private final String sql;
        private final boolean analyzed;
        private final List<Operator> operators = new ArrayList<>();

        private Plan(String sql, List<Map<String, Object>> rows, boolean analyzed) {
            this.sql = sql;
            this.analyzed = analyzed;
            for (Map<String, Object> row : rows) {
                String id = text(row, "id");
                Matcher matcher = OPERATOR.matcher(id);
                String name = matcher.find() ? matcher.group(1) : id.trim();
                Matcher keys = PROCESS_KEYS.matcher(text(row, "execution info"));
                operators.add(new Operator(name, number(row, "estRows"), (long) number(row, "actRows"),
                        text(row, "access object"), text(row, "operator info"),
                        keys.find() ? Long.parseLong(keys.group(1)) : 0));
            }
            if (operators.isEmpty()) {
                throw new IllegalStateException("没有拿到执行计划");
            }
        }

        public List<Operator> operators() {
            return operators;
        }

        public boolean hasFullScan() {
            return operators.stream().anyMatch(Operator::isFullScan);
        }

        /** 计划访问了哪些分区。没分区的表是空的；没有做裁剪时里面是 all。 */
        public Set<String> partitions() {
            Set<String> partitions = new LinkedHashSet<>();
            for (Operator operator : operators) {
                Matcher matcher = PARTITION.matcher(operator.accessObject());
                while (matcher.find()) {
                    partitions.addAll(List.of(matcher.group(1).split(",")));
                }
            }
            return partitions;
        }

        /** 扫描行数。执行过的取实际值（存储层处理的键数和扫描算子的行数里大的那个），没执行的取估计值。 */
        public long scannedRows() {
            if (!analyzed) {
                return (long) Math.ceil(operators.stream().filter(Operator::isScan)
                        .mapToDouble(Operator::estimatedRows).sum());
            }
            long keys = operators.stream().filter(Operator::isScan).mapToLong(Operator::processedKeys).sum();
            long rows = operators.stream().filter(Operator::isScan).mapToLong(Operator::actualRows).sum();
            return Math.max(keys, rows);
        }

        /**
         * 检查这个计划。
         *
         * @param scanBudget 扫描行数的预算
         */
        public List<Violation> check(long scanBudget) {
            List<Violation> violations = new ArrayList<>();
            String where = sql.length() <= 120 ? sql : sql.substring(0, 120) + "…";
            for (Operator operator : operators) {
                if (operator.isFullScan()) {
                    violations.add(new Violation(GuardRule.PLAN_FULL_SCAN, where,
                            "计划里有 " + operator.name() + "（" + operator.accessObject() + "）"));
                }
            }
            if (partitions().contains("all")) {
                violations.add(new Violation(GuardRule.PLAN_PARTITION_ALL, where, "计划访问了全部分区（partition:all），业务日期范围没有起作用"));
            }
            long scanned = scannedRows();
            if (scanned > scanBudget) {
                violations.add(new Violation(GuardRule.PLAN_SCAN_BUDGET, where,
                        (analyzed ? "实际扫描 " : "估计扫描 ") + scanned + " 行，预算 " + scanBudget + " 行"));
            }
            return violations;
        }

        /** 不满足就失败。 */
        public void assertOk(long scanBudget) {
            Violation.assertNone(check(scanBudget));
        }

        private static String text(Map<String, Object> row, String column) {
            Object value = row.get(column);
            return value == null ? "" : value.toString();
        }

        private static double number(Map<String, Object> row, String column) {
            Object value = row.get(column);
            if (value == null) {
                return 0;
            }
            try {
                return Double.parseDouble(value.toString());
            } catch (NumberFormatException e) {
                return 0;
            }
        }
    }
}
