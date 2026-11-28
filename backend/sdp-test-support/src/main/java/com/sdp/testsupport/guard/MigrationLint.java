package com.sdp.testsupport.guard;

import com.sdp.common.crypto.FieldCrypto;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 检查交易库的迁移脚本：docs/dev/architecture.md 第 3.3、3.4 节里和建表、索引、分区有关的规则。
 * 只看脚本的文本，不连数据库。
 *
 * <pre>
 * Violation.assertNone(MigrationLint.check(MigrationCatalog.load(迁移脚本目录)));
 * </pre>
 */
public final class MigrationLint {

    /** 每张大表最多几个二级索引。 */
    public static final int MAX_SECONDARY_INDEXES = 3;

    private static final Pattern FILE_NAME = Pattern.compile("^V\\d+(?:[._]\\d+)*__[A-Za-z0-9_]+\\.sql$");
    private static final Pattern FOREIGN_KEY = Pattern.compile("\\b(FOREIGN KEY|REFERENCES)\\b");
    private static final String DEFINER = "(?: DEFINER ?= ?\\S+)?";
    private static final Pattern TRIGGER = Pattern.compile("\\bCREATE" + DEFINER + " TRIGGER\\b");
    private static final Pattern PROCEDURE = Pattern.compile(
            "\\bCREATE(?: OR REPLACE)?" + DEFINER + "(?: AGGREGATE)? (PROCEDURE|FUNCTION)\\b|^DELIMITER\\b");
    private static final Pattern EVENT = Pattern.compile("\\bCREATE" + DEFINER + " EVENT\\b");
    private static final Pattern FULLTEXT_SPATIAL = Pattern.compile("\\b(FULLTEXT|SPATIAL)\\b");
    private static final Pattern CTAS = Pattern.compile("^CREATE (?:TEMPORARY )?TABLE .*\\b(AS )?SELECT\\b");
    private static final Pattern ENGINE = Pattern.compile("\\bENGINE ?=? ?(\\w+)");
    private static final Pattern CHARSET = Pattern.compile("\\b(?:CHARSET|CHARACTER SET) ?=? ?(\\w+)");
    private static final Pattern SCOPE = Pattern.compile(
            "^USE \\w+|^(CREATE|DROP|ALTER) (DATABASE|SCHEMA|USER|ROLE)\\b|^(GRANT|REVOKE)\\b|^SET (GLOBAL|PASSWORD)\\b"
                    + "|\\b(SDP_BIZ|SDP_AUDIT|SDP_DETAIL|SDP_POOL|SDP_FACT|XXL_JOB|MYSQL)\\.\\w");
    private static final Pattern MONTH_PARTITION = Pattern.compile("^p(\\d{4})(\\d{2})$");

    private MigrationLint() {
    }

    public static List<Violation> check(MigrationCatalog catalog) {
        List<Violation> violations = new ArrayList<>();
        checkFiles(catalog, violations);
        for (MigrationCatalog.Script script : catalog.scripts()) {
            for (SqlText.Statement statement : script.statements()) {
                checkStatement(script.where(), statement.text().toUpperCase(Locale.ROOT), violations);
            }
        }
        for (TableDef table : catalog.tables().values()) {
            checkTable(table, violations);
        }
        checkRegistered(catalog, violations);
        return violations;
    }

    private static void checkFiles(MigrationCatalog catalog, List<Violation> violations) {
        Map<String, String> seen = new HashMap<>();
        for (MigrationCatalog.Script script : catalog.scripts()) {
            if (!FILE_NAME.matcher(script.fileName()).matches()) {
                violations.add(new Violation(GuardRule.DDL_FILE_NAME, script.where(),
                        "文件名不是 V<版本号>__<说明>.sql 的形式（说明只用字母、数字、下划线）"));
                continue;
            }
            String version = script.database() + ":" + MigrationCatalog.versionOf(script.fileName());
            String other = seen.putIfAbsent(version, script.fileName());
            if (other != null) {
                violations.add(new Violation(GuardRule.DDL_FILE_NAME, script.where(), "版本号和 " + other + " 重复"));
            }
        }
    }

    private static void checkStatement(String where, String upper, List<Violation> violations) {
        if (FOREIGN_KEY.matcher(upper).find()) {
            violations.add(new Violation(GuardRule.DDL_FOREIGN_KEY, where, "用了外键：" + head(upper)));
        }
        if (TRIGGER.matcher(upper).find()) {
            violations.add(new Violation(GuardRule.DDL_TRIGGER, where, "建了触发器：" + head(upper)));
        }
        if (PROCEDURE.matcher(upper).find()) {
            violations.add(new Violation(GuardRule.DDL_PROCEDURE, where, "建了存储过程或自定义函数：" + head(upper)));
        }
        if (EVENT.matcher(upper).find()) {
            violations.add(new Violation(GuardRule.DDL_EVENT, where, "建了事件：" + head(upper)));
        }
        if (FULLTEXT_SPATIAL.matcher(upper).find()) {
            violations.add(new Violation(GuardRule.DDL_UNSUPPORTED, where, "用了全文索引或空间索引：" + head(upper)));
        }
        if (CTAS.matcher(upper).find()) {
            violations.add(new Violation(GuardRule.DDL_UNSUPPORTED, where, "TiDB 不支持 CREATE TABLE ... SELECT：" + head(upper)));
        }
        Matcher engine = ENGINE.matcher(upper);
        while (engine.find()) {
            if (!engine.group(1).equals("INNODB")) {
                violations.add(new Violation(GuardRule.DDL_UNSUPPORTED, where, "存储引擎只能是 InnoDB：" + head(upper)));
            }
        }
        Matcher charset = CHARSET.matcher(upper);
        while (charset.find()) {
            if (!charset.group(1).equals("UTF8MB4")) {
                violations.add(new Violation(GuardRule.DDL_CHARSET, where,
                        "字符集只能是 utf8mb4，这里是 " + charset.group(1).toLowerCase(Locale.ROOT)));
            }
        }
        if (SCOPE.matcher(upper).find()) {
            violations.add(new Violation(GuardRule.DDL_SCOPE, where,
                    "迁移脚本只动自己的库，表名不带库名；账号和授权写在 deploy/init/tidb 下：" + head(upper)));
        }
    }

    private static void checkTable(TableDef table, List<Violation> violations) {
        String where = table.file() + " 的表 " + table.name();
        if (table.columns().isEmpty()) {
            violations.add(new Violation(GuardRule.DDL_UNSUPPORTED, where, "读不出表结构：建表请写完整的列定义，不用 LIKE、SELECT"));
            return;
        }
        if (table.charset() == null) {
            violations.add(new Violation(GuardRule.DDL_CHARSET, where, "建表语句没有写 DEFAULT CHARSET = utf8mb4"));
        }
        for (TableDef.Column column : table.columns().values()) {
            if (column.type().equals("FLOAT") || column.type().equals("DOUBLE") || column.type().equals("REAL")) {
                violations.add(new Violation(GuardRule.DDL_FLOAT, where, "列 " + column.name() + " 是 " + column.type()));
            }
        }
        for (TableDef.Column column : table.columns().values()) {
            String type = column.type();
            boolean wrong = type.equals("TIMESTAMP") || type.equals("TIME") || type.equals("YEAR")
                    || type.equals("DATETIME") && column.length() != 3;
            if (wrong) {
                violations.add(new Violation(GuardRule.DDL_TIME_TYPE, where, "列 " + column.name() + " 是 " + type
                        + (column.length() > 0 ? "(" + column.length() + ")" : "") + "，时间用 DATETIME(3)，日期用 DATE"));
            }
        }
        checkEncryptedColumns(table, where, violations);
        if (table.partitioned()) {
            checkPartition(table, where, violations);
        }
        if (table.big()) {
            checkBigTable(table, where, violations);
        }
    }

    private static void checkBigTable(TableDef table, String where, List<Violation> violations) {
        List<String> primaryKey = table.primaryKey();
        TableDef.Column first = primaryKey.isEmpty() ? null : table.columns().get(primaryKey.get(0));
        if (primaryKey.isEmpty()) {
            violations.add(new Violation(GuardRule.BIG_PRIMARY_KEY, where, "大表没有主键"));
        } else if (first != null && first.autoRandom()) {
            if (Boolean.FALSE.equals(table.primaryKeyClustered())) {
                violations.add(new Violation(GuardRule.BIG_PRIMARY_KEY, where, "主键写成了 NONCLUSTERED"));
            }
        } else if (!primaryKey.get(0).equals("enterprise_id")) {
            violations.add(new Violation(GuardRule.BIG_PRIMARY_KEY, where,
                    "大表的主键以 " + primaryKey.get(0) + " 开头，应当以 enterprise_id 开头"));
        } else if (!Boolean.TRUE.equals(table.primaryKeyClustered())) {
            violations.add(new Violation(GuardRule.BIG_PRIMARY_KEY, where, "大表的主键要写明 CLUSTERED"));
        }
        for (TableDef.Column column : table.columns().values()) {
            if (column.autoIncrement()) {
                violations.add(new Violation(GuardRule.BIG_AUTO_INCREMENT, where, "列 " + column.name() + " 用了 AUTO_INCREMENT"));
            }
        }
        if (first != null && first.isTime()) {
            violations.add(new Violation(GuardRule.BIG_TIME_LEADING_INDEX, where, "主键以时间列 " + first.name() + " 开头"));
        }
        Map<String, List<String>> secondary = new LinkedHashMap<>(table.uniqueKeys());
        secondary.putAll(table.indexes());
        secondary.forEach((name, columns) -> {
            TableDef.Column leading = table.columns().get(columns.get(0));
            if (leading != null && leading.isTime()) {
                violations.add(new Violation(GuardRule.BIG_TIME_LEADING_INDEX, where,
                        "索引 " + name + " 以时间列 " + leading.name() + " 开头"));
            }
        });
        if (table.secondaryIndexCount() > MAX_SECONDARY_INDEXES) {
            violations.add(new Violation(GuardRule.BIG_TOO_MANY_INDEXES, where,
                    "有 " + table.secondaryIndexCount() + " 个二级索引：" + secondary.keySet()));
        }
    }

    private static void checkPartition(TableDef table, String where, List<Violation> violations) {
        List<String> partitionColumns = table.partitionColumns();
        if (!table.primaryKey().containsAll(partitionColumns)) {
            violations.add(new Violation(GuardRule.PARTITION_KEY_COLUMNS, where, "主键不包含分区列 " + partitionColumns));
        }
        table.uniqueKeys().forEach((name, columns) -> {
            if (!columns.containsAll(partitionColumns)) {
                violations.add(new Violation(GuardRule.PARTITION_KEY_COLUMNS, where,
                        "唯一键 " + name + " 不包含分区列 " + partitionColumns));
            }
        });
        if (!"RANGE COLUMNS".equals(table.partitionMethod()) || partitionColumns.size() != 1) {
            violations.add(new Violation(GuardRule.PARTITION_FORM, where,
                    "分区要写成 PARTITION BY RANGE COLUMNS (业务日期列)，这里是 " + table.partitionMethod() + " " + partitionColumns));
            return;
        }
        TableDef.Column column = table.columns().get(partitionColumns.get(0));
        if (column == null || !(column.type().equals("DATE") || column.type().equals("DATETIME"))) {
            violations.add(new Violation(GuardRule.PARTITION_FORM, where, "分区列 " + partitionColumns.get(0) + " 不是日期列"));
        }
        if (table.partitions().isEmpty()) {
            violations.add(new Violation(GuardRule.PARTITION_FORM, where, "建表时至少建一个月的分区"));
        }
        for (TableDef.Partition partition : table.partitions()) {
            String problem = partitionProblem(partition);
            if (problem != null) {
                violations.add(new Violation(GuardRule.PARTITION_FORM, where, "分区 " + partition.name() + "：" + problem));
            }
        }
    }

    private static String partitionProblem(TableDef.Partition partition) {
        if (partition.upperBound().toUpperCase(Locale.ROOT).contains("MAXVALUE")) {
            return "不建 MAXVALUE 分区（有了它以后新月份的分区只能靠拆分来加）";
        }
        Matcher matcher = MONTH_PARTITION.matcher(partition.name());
        if (!matcher.matches()) {
            return "分区名要是 pYYYYMM";
        }
        try {
            YearMonth month = YearMonth.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
            String bound = partition.upperBound().length() > 10 ? partition.upperBound().substring(0, 10)
                    : partition.upperBound();
            if (!LocalDate.parse(bound).equals(month.plusMonths(1).atDay(1))) {
                return "上界应当是下个月的第一天 " + month.plusMonths(1).atDay(1) + "，这里是 " + partition.upperBound();
            }
        } catch (DateTimeException e) {
            return "分区名或上界不是合法的日期";
        }
        return null;
    }

    private static void checkEncryptedColumns(TableDef table, String where, List<Violation> violations) {
        List<String> indexed = new ArrayList<>(table.primaryKey());
        table.uniqueKeys().values().forEach(indexed::addAll);
        table.indexes().values().forEach(indexed::addAll);
        for (TableDef.Column column : table.columns().values()) {
            String name = column.name();
            if (name.endsWith("_enc")) {
                if (!column.type().equals("VARBINARY") || column.length() < FieldCrypto.DECIMAL_CIPHERTEXT_BYTES) {
                    violations.add(new Violation(GuardRule.ENCRYPTED_COLUMN, where, "加密列 " + name + " 要是 VARBINARY，长度不小于 "
                            + FieldCrypto.DECIMAL_CIPHERTEXT_BYTES + "（建议 VARBINARY(64)）"));
                }
                if (indexed.contains(name)) {
                    violations.add(new Violation(GuardRule.ENCRYPTED_COLUMN, where, "加密列 " + name + " 不能放进主键或索引"));
                }
            } else if (table.database().equals("detail") && column.type().equals("DECIMAL")
                    && (name.contains("price") || name.contains("amount"))) {
                violations.add(new Violation(GuardRule.ENCRYPTED_COLUMN, where,
                        "明细库的价格、金额列 " + name + " 是明文的 DECIMAL，应当加密后存成 " + name + "_enc VARBINARY(64)"));
            }
        }
    }

    private static void checkRegistered(MigrationCatalog catalog, List<Violation> violations) {
        List<String> registered = catalog.registeredPartitionTables();
        for (TableDef table : catalog.tables().values()) {
            String qualified = "sdp_" + table.database() + "." + table.name();
            if (table.partitioned() && !registered.contains(qualified)) {
                violations.add(new Violation(GuardRule.PARTITION_REGISTERED, table.file() + " 的表 " + table.name(),
                        "按月分区的表没有在 deploy/migration/tidb/partitions.conf 登记，没人给它提前建分区"));
            }
        }
        for (String qualified : registered) {
            boolean found = catalog.tables().values().stream()
                    .anyMatch(t -> t.partitioned() && ("sdp_" + t.database() + "." + t.name()).equals(qualified));
            if (!found) {
                violations.add(new Violation(GuardRule.PARTITION_REGISTERED, "partitions.conf",
                        "登记的 " + qualified + " 在迁移脚本里不存在，或者不是分区表"));
            }
        }
    }

    private static String head(String statement) {
        return statement.length() <= 80 ? statement : statement.substring(0, 80) + "…";
    }
}
