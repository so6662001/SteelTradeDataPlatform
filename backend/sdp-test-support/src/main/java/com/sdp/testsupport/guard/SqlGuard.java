package com.sdp.testsupport.guard;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 检查一条交易库 SQL 的文本：docs/dev/architecture.md 第 3.4 节里能从文本看出来的规则。
 * 只看文本，不连数据库；执行计划由 {@link ExplainGuard} 看。
 *
 * <pre>
 * SqlGuard guard = new SqlGuard(MigrationCatalog.load(迁移脚本目录));
 * Violation.assertNone(guard.check("detail", sql, "SalesLineMapper.findPage"));
 * </pre>
 *
 * 哪些是大表、哪些按月分区、分区列是哪一列，都从迁移脚本里读，不另外维护一份清单。
 * 文本检查是保守的近似：它只认直接写出来的条件（enterprise_id = ?、enterprise_id IN (...)、
 * 业务日期的 =、IN、BETWEEN 或上下界齐全的比较）。
 */
public final class SqlGuard {

    private static final Pattern SELECT_STAR = Pattern.compile(
            "\\bSELECT (?:DISTINCT )?\\*|, ?\\* ?(?:,|FROM\\b)|\\b[A-Z_][A-Z0-9_]*\\.\\*");
    private static final Pattern OFFSET = Pattern.compile("\\bOFFSET\\b|\\bLIMIT (?:\\?|\\d+) ?, ?(?:\\?|\\d+)");
    private static final Pattern TABLE_REF = Pattern.compile(
            "\\b(FROM|JOIN|UPDATE|INTO|TABLE) ([A-Z_][A-Z0-9_.]*)(?: (?:AS )?([A-Z_][A-Z0-9_]*))?");
    private static final Pattern MORE_TABLE = Pattern.compile("^ ?, ?([A-Z_][A-Z0-9_.]*)(?: (?:AS )?([A-Z_][A-Z0-9_]*))?");
    private static final Pattern UNSUPPORTED = Pattern.compile(
            "\\bLOCK IN SHARE MODE\\b|\\bFOR SHARE\\b|\\bSKIP LOCKED\\b|\\bSQL_CALC_FOUND_ROWS\\b|\\bFOUND_ROWS ?\\("
                    + "|\\bLOCK TABLES?\\b|\\bUNLOCK TABLES\\b|^XA\\b|\\bSERIALIZABLE\\b|^CALL\\b"
                    + "|\\bINTO (OUTFILE|DUMPFILE)\\b|^HANDLER\\b|^SET GLOBAL\\b");
    private static final Pattern DOLLAR = Pattern.compile("\\$\\{(?!ew\\.)[^}]*}");
    private static final List<String> KEYWORDS = List.of("WHERE", "SET", "ON", "USING", "LEFT", "RIGHT", "INNER",
            "CROSS", "JOIN", "ORDER", "GROUP", "LIMIT", "HAVING", "FOR", "VALUES", "VALUE", "SELECT", "PARTITION",
            "FORCE", "USE", "IGNORE", "NATURAL", "UNION", "STRAIGHT_JOIN", "WINDOW", "AS");

    private final MigrationCatalog catalog;

    public SqlGuard(MigrationCatalog catalog) {
        this.catalog = catalog;
    }

    /**
     * 检查一条 SQL。
     *
     * @param database SQL 是对哪个库执行的：biz、audit、detail、pool；不知道就给 null（同名的表按大表算）
     * @param sql      SQL 文本。可以带 MyBatis 的 #{...}、${...} 占位
     * @param where    出处，写进违规信息里
     */
    public List<Violation> check(String database, String sql, String where) {
        List<Violation> violations = new ArrayList<>();
        if (DOLLAR.matcher(sql).find()) {
            violations.add(new Violation(GuardRule.SQL_DOLLAR_PLACEHOLDER, where, "用了 ${}：值会直接拼进 SQL，改用 #{}"));
        }
        String text = SqlText.normalize(sql.replaceAll("#\\{[^}]*}", "?").replaceAll("\\$\\{[^}]*}", "__expr__"))
                .toUpperCase(Locale.ROOT);
        if (SELECT_STAR.matcher(text).find()) {
            violations.add(new Violation(GuardRule.SQL_SELECT_STAR, where, "写了 SELECT *，只取用到的列"));
        }
        if ("fact".equals(database)) {
            // 分析库的 SQL 只在这里查“只取用到的列”；日期范围、数据池成员条件、扫描预算由查询执行器自己保证（architecture.md 第 7 节）
            return violations;
        }
        if (OFFSET.matcher(text).find()) {
            violations.add(new Violation(GuardRule.SQL_OFFSET, where, "用了 OFFSET 或 LIMIT m, n 翻页，改用 KeysetSpec"));
        }
        Matcher unsupported = UNSUPPORTED.matcher(text);
        if (unsupported.find()) {
            violations.add(new Violation(GuardRule.SQL_UNSUPPORTED, where, "用了不该用的写法：" + unsupported.group().trim()));
        }
        if ("audit".equals(database) && text.matches("^(UPDATE|DELETE|REPLACE|TRUNCATE)\\b.*")) {
            violations.add(new Violation(GuardRule.SQL_AUDIT_APPEND_ONLY, where, "审计库的表只能 INSERT 和 SELECT"));
        }
        checkEncryptedColumns(text, where, violations);
        checkBigTables(database, text, where, violations);
        return violations;
    }

    /** 检查一批找到的 SQL（{@link SqlSourceScanner} 的结果）。 */
    public List<Violation> checkAll(List<SqlSourceScanner.SqlSource> sources) {
        List<Violation> violations = new ArrayList<>();
        for (SqlSourceScanner.SqlSource source : sources) {
            violations.addAll(check(source.database(), source.sql(), source.where()));
        }
        return violations;
    }

    private static final Pattern GENERIC_MAPPER = Pattern.compile(
            "\\b(extends|implements)\\s+[^{;]*\\b(BaseMapper|IService|ServiceImpl)\\s*<");

    /**
     * 明细库、审计库、数据池结果库里的表都是大表。它们的 Mapper 如果继承 MyBatis-Plus 的 BaseMapper，
     * selectById、selectList、deleteById 这些通用方法生成的 SQL 不带企业标识，而且是运行时生成的，文本检查看不到。
     * 所以这三个库的 Mapper 只写明确的 SQL。
     */
    public List<Violation> checkMapperTypes(List<SqlSourceScanner.JavaSource> files) {
        List<Violation> violations = new ArrayList<>();
        for (SqlSourceScanner.JavaSource file : files) {
            String database = file.database();
            boolean bigOnly = "detail".equals(database) || "audit".equals(database) || "pool".equals(database);
            if (bigOnly && GENERIC_MAPPER.matcher(file.source()).find()) {
                violations.add(new Violation(GuardRule.SQL_GENERIC_MAPPER, file.where(),
                        "继承了 BaseMapper（或 IService、ServiceImpl）。这个库的表都是大表，SQL 要明确写出来：XML、注解或 JdbcTemplate"));
            }
        }
        return violations;
    }

    private record TableUse(TableDef table, String alias, int position, boolean insertTarget) {
    }

    private void checkBigTables(String database, String text, String where, List<Violation> violations) {
        List<TableUse> bigTables = new ArrayList<>();
        Matcher matcher = TABLE_REF.matcher(text);
        boolean dynamicTable = false;
        while (matcher.find()) {
            boolean insertTarget = matcher.group(1).equals("INTO");
            dynamicTable |= !insertTarget && matcher.group(2).equals("__EXPR__");
            addUse(bigTables, database, matcher.group(2), matcher.group(3), matcher.start(), insertTarget);
            if (matcher.group(1).equals("FROM")) {
                // FROM a, b 这种逗号连接
                int end = matcher.end();
                Matcher more = MORE_TABLE.matcher(text.substring(end));
                while (more.find()) {
                    addUse(bigTables, database, more.group(1), more.group(2), end, false);
                    end += more.end();
                    more = MORE_TABLE.matcher(text.substring(end));
                }
            }
        }
        if (dynamicTable) {
            violations.add(new Violation(GuardRule.SQL_DYNAMIC_TABLE, where,
                    "表名是运行时拼出来的，守卫检查看不出它是不是大表。表名直接写在 SQL 里"
                            + "（为了测试要换表名的，在同一个类里放 DEFAULT_TABLE 常量）"));
        }
        List<TableUse> read = bigTables.stream().filter(use -> !use.insertTarget()).toList();
        if (read.size() > 1) {
            violations.add(new Violation(GuardRule.SQL_BIG_JOIN, where, "一条 SQL 里用到了多张大表（或同一张大表多次）："
                    + read.stream().map(use -> use.table().name()).toList() + "，需要关联的数据在应用层拼"));
        }
        if (text.startsWith("DELETE ") && !read.isEmpty() && !text.matches(".*\\bLIMIT (\\?|\\d+)$")) {
            violations.add(new Violation(GuardRule.SQL_BIG_DELETE, where, "删除大表 " + read.get(0).table().name()
                    + " 的数据没有带 LIMIT。一个事务不超过 1000 行：带上 LIMIT 分批删，整月的数据用整分区处理"));
        }
        for (TableUse use : read) {
            int whereAt = text.indexOf(" WHERE ", use.position());
            String conditions = whereAt < 0 ? "" : text.substring(whereAt);
            String name = use.table().name();
            if (!hasEquality(conditions, use, "ENTERPRISE_ID")) {
                violations.add(new Violation(GuardRule.SQL_BIG_ENTERPRISE, where,
                        "访问大表 " + name + " 没有带 enterprise_id = ? 或 enterprise_id IN (...) 条件"));
            }
            String partitionColumn = use.table().partitionColumn();
            if (partitionColumn != null && !hasRange(conditions, use, partitionColumn.toUpperCase(Locale.ROOT))) {
                violations.add(new Violation(GuardRule.SQL_BIG_DATE_RANGE, where, "访问按月分区的表 " + name + " 没有带 "
                        + partitionColumn + " 的范围（=、IN、BETWEEN，或者上下界都有的比较）"));
            }
        }
    }

    private void addUse(List<TableUse> uses, String database, String rawName, String rawAlias, int position,
            boolean insertTarget) {
        String name = rawName.substring(rawName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        Optional<TableDef> table = database == null ? catalog.table(name) : catalog.table(database, name);
        if (table.isEmpty() || !table.get().big()) {
            return;
        }
        String alias = rawAlias == null || KEYWORDS.contains(rawAlias) ? null : rawAlias;
        uses.add(new TableUse(table.get(), alias, position, insertTarget));
    }

    /** 列的写法：不带前缀，或者带这张表的别名（没有别名时带表名）；带别的表的前缀不算。 */
    private static String column(TableUse use, String column) {
        String qualifier = use.alias() != null ? use.alias() : use.table().name().toUpperCase(Locale.ROOT);
        return "(?<![A-Z0-9_.])(?:" + qualifier + "\\.)?" + column + "\\b";
    }

    private static boolean hasEquality(String conditions, TableUse use, String column) {
        return Pattern.compile(column(use, column) + " ?(=|IN ?\\()").matcher(conditions).find();
    }

    private static boolean hasRange(String conditions, TableUse use, String column) {
        String col = column(use, column);
        if (Pattern.compile(col + " ?(=|IN ?\\(|BETWEEN\\b)").matcher(conditions).find()) {
            return true;
        }
        // 键集分页的行比较 (biz_date, line_id) < (?, ?) 也算一侧的界
        String row = "\\([^()]*" + col + "[^()]*\\)";
        boolean lower = Pattern.compile("(?:" + col + "|" + row + ") ?>=?").matcher(conditions).find();
        boolean upper = Pattern.compile("(?:" + col + "|" + row + ") ?<=?(?!>)").matcher(conditions).find();
        return lower && upper;
    }

    private static void checkEncryptedColumns(String text, String where, List<Violation> violations) {
        Pattern function = Pattern.compile("\\b(SUM|AVG|MIN|MAX|COUNT|ROUND|ABS|CAST|CONVERT|IFNULL|COALESCE) ?\\([^()]*_ENC\\b");
        Pattern arithmetic = Pattern.compile("\\b\\w+_ENC ?[-+*/]|[-+*/] ?(?:\\w+\\.)?\\w+_ENC\\b");
        boolean violated = function.matcher(text).find() || arithmetic.matcher(text).find();
        int whereAt = text.indexOf(" WHERE ");
        if (!violated && whereAt >= 0) {
            violated = Pattern.compile("\\b\\w+_ENC\\b(?! ?IS (NOT )?NULL)").matcher(text.substring(whereAt)).find();
        }
        if (!violated) {
            violated = Pattern.compile("\\b(ORDER|GROUP) BY [^()]*_ENC\\b").matcher(text).find();
        }
        if (violated) {
            violations.add(new Violation(GuardRule.SQL_ENCRYPTED_COMPUTE, where,
                    "加密列（_enc）是密文，不能在 SQL 里计算、比较、排序、分组；取出来在应用里解密后再算"));
        }
    }
}
