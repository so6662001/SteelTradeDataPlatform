package com.sdp.testsupport.guard;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 交易库迁移脚本的目录：把 deploy/migration/tidb 下各库的脚本按版本顺序读一遍，得到每张表现在的结构。
 * 守卫检查靠它知道哪些是大表、哪些按月分区、分区列是哪一列。
 */
public final class MigrationCatalog {

    /** 交易库的四个库，也是 deploy/migration/tidb 下的四个目录。 */
    public static final List<String> DATABASES = List.of("biz", "audit", "detail", "pool");

    /** 一个迁移脚本。 */
    record Script(String database, String fileName, List<SqlText.Statement> statements) {

        String where() {
            return database + "/" + fileName;
        }
    }

    private static final Pattern FILE_VERSION = Pattern.compile("^V(\\d+(?:[._]\\d+)*)__.*\\.sql$");
    private static final Pattern CREATE_TABLE = Pattern.compile(
            "^CREATE (?:TEMPORARY )?TABLE (?:IF NOT EXISTS )?([\\w.]+) ?(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern ALTER_TABLE = Pattern.compile("^ALTER TABLE ([\\w.]+) (.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CREATE_INDEX = Pattern.compile(
            "^CREATE (UNIQUE )?INDEX (?:IF NOT EXISTS )?(\\w+) ON ([\\w.]+) ?\\((.*)\\).*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DROP_INDEX = Pattern.compile("^DROP INDEX (?:IF EXISTS )?(\\w+) ON ([\\w.]+).*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DROP_TABLE = Pattern.compile("^DROP TABLE (?:IF EXISTS )?(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern RENAME_TABLE = Pattern.compile("^RENAME TABLE ([\\w.]+) TO ([\\w.]+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern COLUMN = Pattern.compile("^(\\w+) (\\w+)(?: ?\\((\\d+)[^)]*\\))?(.*)$");
    private static final Pattern PRIMARY_KEY = Pattern.compile("^(?:CONSTRAINT \\w* ?)?PRIMARY KEY ?\\((.*?)\\)(.*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIQUE_KEY = Pattern.compile(
            "^(?:CONSTRAINT (\\w+) )?UNIQUE(?: KEY| INDEX)? ?(\\w+)? ?\\((.*)\\).*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INDEX = Pattern.compile("^(?:KEY|INDEX) ?(\\w+)? ?\\((.*)\\).*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PARTITION_BY = Pattern.compile(
            "\\bPARTITION BY (RANGE COLUMNS|LIST COLUMNS|RANGE|LIST|HASH|KEY|LINEAR HASH|LINEAR KEY) ?\\(",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PARTITION = Pattern.compile("^PARTITION (\\w+)(?: VALUES (?:LESS THAN|IN) ?(.*))?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CHARSET = Pattern.compile("\\b(?:CHARSET|CHARACTER SET) ?=? ?(\\w+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGINE = Pattern.compile("\\bENGINE ?=? ?(\\w+)", Pattern.CASE_INSENSITIVE);

    private final List<Script> scripts = new ArrayList<>();
    private final Map<String, TableDef> tables = new LinkedHashMap<>();
    private final List<String> registeredPartitionTables = new ArrayList<>();

    private MigrationCatalog() {
    }

    /** 读 deploy/migration/tidb 目录。 */
    public static MigrationCatalog load(Path tidbMigrationDir) {
        Builder builder = builder();
        try {
            for (String database : DATABASES) {
                Path dir = tidbMigrationDir.resolve(database);
                if (!Files.isDirectory(dir)) {
                    throw new IllegalStateException("没有找到迁移脚本的目录 " + dir);
                }
                try (Stream<Path> files = Files.list(dir)) {
                    for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".sql")).toList()) {
                        builder.script(database, file.getFileName().toString(),
                                Files.readString(file, StandardCharsets.UTF_8));
                    }
                }
            }
            Path conf = tidbMigrationDir.resolve("partitions.conf");
            if (Files.exists(conf)) {
                builder.partitionsConf(Files.readString(conf, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("读不了迁移脚本 " + tidbMigrationDir, e);
        }
        return builder.build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /** 给测试和例子用：直接给脚本内容。 */
    public static final class Builder {

        private final List<String[]> scripts = new ArrayList<>();
        private String partitionsConf = "";

        private Builder() {
        }

        /** @param database biz、audit、detail、pool */
        public Builder script(String database, String fileName, String content) {
            if (!DATABASES.contains(database)) {
                throw new IllegalArgumentException("不认识的库 " + database);
            }
            scripts.add(new String[] {database, fileName, content});
            return this;
        }

        public Builder partitionsConf(String content) {
            this.partitionsConf = content;
            return this;
        }

        public MigrationCatalog build() {
            MigrationCatalog catalog = new MigrationCatalog();
            scripts.stream()
                    .sorted(Comparator.comparing((String[] s) -> DATABASES.indexOf(s[0]))
                            .thenComparing(s -> versionOf(s[1]), MigrationCatalog::compareVersions)
                            .thenComparing(s -> s[1]))
                    .forEach(s -> catalog.apply(new Script(s[0], s[1], SqlText.statements(s[2]))));
            for (String line : partitionsConf.split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    catalog.registeredPartitionTables.add(trimmed.split("\\s+")[0]);
                }
            }
            return catalog;
        }
    }

    List<Script> scripts() {
        return scripts;
    }

    /** 全部的表，键是“库.表”，例如 detail.sales_line。 */
    public Map<String, TableDef> tables() {
        return tables;
    }

    /** 某个库里的某张表。 */
    public Optional<TableDef> table(String database, String name) {
        return Optional.ofNullable(tables.get(database + "." + name.toLowerCase(Locale.ROOT)));
    }

    /** 不知道在哪个库时按表名找；几个库里有同名的表时，取其中的大表（守卫检查从严）。 */
    public Optional<TableDef> table(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return tables.values().stream().filter(t -> t.name().equals(lower))
                .max(Comparator.comparing(TableDef::big).thenComparing(TableDef::partitioned));
    }

    /** partitions.conf 里登记的表，形如 sdp_detail.sales_line。 */
    public List<String> registeredPartitionTables() {
        return registeredPartitionTables;
    }

    static List<Integer> versionOf(String fileName) {
        Matcher matcher = FILE_VERSION.matcher(fileName);
        List<Integer> version = new ArrayList<>();
        if (matcher.matches()) {
            for (String part : matcher.group(1).split("[._]")) {
                version.add(Integer.parseInt(part));
            }
        }
        return version;
    }

    static int compareVersions(List<Integer> a, List<Integer> b) {
        for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
            int x = i < a.size() ? a.get(i) : 0;
            int y = i < b.size() ? b.get(i) : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    private void apply(Script script) {
        scripts.add(script);
        for (SqlText.Statement statement : script.statements()) {
            String text = statement.text();
            Matcher matcher;
            if ((matcher = CREATE_TABLE.matcher(text)).matches()) {
                createTable(script, statement, matcher.group(1), matcher.group(2));
            } else if ((matcher = ALTER_TABLE.matcher(text)).matches()) {
                TableDef table = tables.get(key(script, matcher.group(1)));
                if (table != null) {
                    alterTable(script, table, matcher.group(2));
                }
            } else if ((matcher = CREATE_INDEX.matcher(text)).matches()) {
                TableDef table = tables.get(key(script, matcher.group(3)));
                if (table != null) {
                    (matcher.group(1) != null ? table.uniqueKeys() : table.indexes())
                            .put(lower(matcher.group(2)), indexColumns(matcher.group(4)));
                }
            } else if ((matcher = DROP_INDEX.matcher(text)).matches()) {
                TableDef table = tables.get(key(script, matcher.group(2)));
                if (table != null) {
                    table.uniqueKeys().remove(lower(matcher.group(1)));
                    table.indexes().remove(lower(matcher.group(1)));
                }
            } else if ((matcher = DROP_TABLE.matcher(text)).matches()) {
                for (String name : matcher.group(1).split(",")) {
                    tables.remove(key(script, name.trim()));
                }
            } else if ((matcher = RENAME_TABLE.matcher(text)).matches()) {
                TableDef old = tables.remove(key(script, matcher.group(1)));
                if (old != null) {
                    tables.put(key(script, matcher.group(2)), copy(old, simpleName(matcher.group(2))));
                }
            }
        }
    }

    private static String lower(String identifier) {
        return identifier.toLowerCase(Locale.ROOT);
    }

    private static String simpleName(String qualified) {
        String lower = lower(qualified);
        return lower.substring(lower.lastIndexOf('.') + 1);
    }

    private static String key(Script script, String tableName) {
        return script.database() + "." + simpleName(tableName);
    }

    private static TableDef copy(TableDef source, String newName) {
        TableDef copy = new TableDef(source.database(), newName, source.file());
        copy.columns().putAll(source.columns());
        copy.setPrimaryKey(source.primaryKey(), source.primaryKeyClustered());
        copy.uniqueKeys().putAll(source.uniqueKeys());
        copy.indexes().putAll(source.indexes());
        if (source.partitioned()) {
            copy.setPartition(source.partitionMethod(), source.partitionColumns());
            copy.partitions().addAll(source.partitions());
        }
        copy.setCharset(source.charset());
        copy.setEngine(source.engine());
        copy.setDeclaredBig(source.declaredBig());
        return copy;
    }

    private void createTable(Script script, SqlText.Statement statement, String name, String rest) {
        TableDef table = new TableDef(script.database(), simpleName(name), script.where());
        String comments = statement.leadingComments();
        if (comments.contains("sdp:big-table")) {
            table.setDeclaredBig(true);
        } else if (comments.contains("sdp:small-table")) {
            table.setDeclaredBig(false);
        }
        tables.put(key(script, name), table);
        if (!rest.startsWith("(")) {
            // CREATE TABLE ... LIKE / AS SELECT：结构读不出来，由 MigrationLint 按不支持的写法报出来
            return;
        }
        int close = SqlText.matchingParen(rest, 0);
        if (close < 0) {
            return;
        }
        for (String element : SqlText.splitTopLevel(rest.substring(1, close))) {
            tableElement(table, element);
        }
        String options = rest.substring(close + 1);
        Matcher partitionBy = PARTITION_BY.matcher(options);
        String tableOptions = options;
        if (partitionBy.find()) {
            tableOptions = options.substring(0, partitionBy.start());
            int open = partitionBy.end() - 1;
            int end = SqlText.matchingParen(options, open);
            if (end > 0) {
                List<String> columns = new ArrayList<>();
                for (String column : SqlText.splitTopLevel(options.substring(open + 1, end))) {
                    columns.add(lower(column));
                }
                table.setPartition(partitionBy.group(1).toUpperCase(Locale.ROOT), columns);
                int listOpen = options.indexOf('(', end + 1);
                int listClose = listOpen < 0 ? -1 : SqlText.matchingParen(options, listOpen);
                if (listClose > 0) {
                    for (String partition : SqlText.splitTopLevel(options.substring(listOpen + 1, listClose))) {
                        Matcher matcher = PARTITION.matcher(partition);
                        if (matcher.matches()) {
                            table.partitions().add(new TableDef.Partition(lower(matcher.group(1)),
                                    bound(statement, matcher.group(2))));
                        }
                    }
                }
            }
        }
        Matcher charset = CHARSET.matcher(tableOptions);
        if (charset.find()) {
            table.setCharset(lower(charset.group(1)));
        }
        Matcher engine = ENGINE.matcher(tableOptions);
        if (engine.find()) {
            table.setEngine(lower(engine.group(1)));
        }
    }

    private static String bound(SqlText.Statement statement, String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.startsWith("(") && value.endsWith(")")) {
            value = value.substring(1, value.length() - 1).trim();
        }
        return statement.literal(value);
    }

    private static void tableElement(TableDef table, String element) {
        Matcher matcher;
        String upper = element.toUpperCase(Locale.ROOT);
        if ((matcher = PRIMARY_KEY.matcher(element)).matches()) {
            table.setPrimaryKey(indexColumns(matcher.group(1)), clustered(matcher.group(2)));
        } else if (upper.startsWith("FULLTEXT") || upper.startsWith("SPATIAL") || upper.startsWith("CHECK")
                || upper.contains("FOREIGN KEY")) {
            // 不记进结构，MigrationLint 按语句文本报
            return;
        } else if ((matcher = UNIQUE_KEY.matcher(element)).matches()) {
            List<String> columns = indexColumns(matcher.group(3));
            String name = matcher.group(2) != null ? matcher.group(2) : matcher.group(1);
            table.uniqueKeys().put(name != null ? lower(name) : columns.get(0), columns);
        } else if ((matcher = INDEX.matcher(element)).matches()) {
            List<String> columns = indexColumns(matcher.group(2));
            table.indexes().put(matcher.group(1) != null ? lower(matcher.group(1)) : columns.get(0), columns);
        } else if (!upper.startsWith("CONSTRAINT") && (matcher = COLUMN.matcher(element)).matches()) {
            column(table, matcher);
        }
    }

    private static void column(TableDef table, Matcher matcher) {
        String name = lower(matcher.group(1));
        String rest = matcher.group(4).toUpperCase(Locale.ROOT);
        int length = matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3));
        table.columns().put(name, new TableDef.Column(name, matcher.group(2).toUpperCase(Locale.ROOT), length,
                rest.contains("AUTO_INCREMENT"), rest.contains("AUTO_RANDOM")));
        if (rest.contains("PRIMARY KEY")) {
            table.setPrimaryKey(List.of(name), clustered(rest));
        } else if (rest.matches(".*\\bUNIQUE\\b.*")) {
            table.uniqueKeys().put(name, List.of(name));
        }
    }

    private static Boolean clustered(String text) {
        String upper = text.toUpperCase(Locale.ROOT);
        if (upper.contains("NONCLUSTERED")) {
            return Boolean.FALSE;
        }
        return upper.contains("CLUSTERED") ? Boolean.TRUE : null;
    }

    /** 索引的列：去掉前缀长度和排序方向；表达式索引记成“(表达式)”。 */
    private static List<String> indexColumns(String text) {
        List<String> columns = new ArrayList<>();
        for (String part : SqlText.splitTopLevel(text)) {
            if (part.startsWith("(")) {
                columns.add("(表达式)");
            } else {
                columns.add(lower(part.replaceAll("\\(.*\\)", "").replaceAll("(?i)\\s+(ASC|DESC)$", "").trim()));
            }
        }
        return columns;
    }

    private void alterTable(Script script, TableDef table, String actions) {
        for (String action : SqlText.splitTopLevel(actions)) {
            String upper = action.toUpperCase(Locale.ROOT);
            Matcher matcher;
            if (upper.startsWith("ADD ")) {
                String body = action.substring(4).trim();
                String bodyUpper = body.toUpperCase(Locale.ROOT);
                if (bodyUpper.startsWith("PARTITION") || bodyUpper.contains("FOREIGN KEY")
                        || bodyUpper.startsWith("FULLTEXT") || bodyUpper.startsWith("SPATIAL")) {
                    continue;
                }
                if (bodyUpper.startsWith("COLUMN ")) {
                    body = body.substring(7).trim();
                }
                tableElement(table, body);
            } else if ((matcher = Pattern.compile("^DROP (?:INDEX|KEY) (\\w+)$", Pattern.CASE_INSENSITIVE)
                    .matcher(action)).matches()) {
                table.uniqueKeys().remove(lower(matcher.group(1)));
                table.indexes().remove(lower(matcher.group(1)));
            } else if ((matcher = Pattern.compile("^DROP (?:COLUMN )?(\\w+)$", Pattern.CASE_INSENSITIVE)
                    .matcher(action)).matches() && !upper.startsWith("DROP PARTITION")
                    && !upper.startsWith("DROP PRIMARY")) {
                table.columns().remove(lower(matcher.group(1)));
            } else if ((matcher = Pattern.compile("^MODIFY (?:COLUMN )?(.+)$", Pattern.CASE_INSENSITIVE)
                    .matcher(action)).matches()) {
                tableElement(table, matcher.group(1));
            } else if ((matcher = Pattern.compile("^CHANGE (?:COLUMN )?(\\w+) (.+)$", Pattern.CASE_INSENSITIVE)
                    .matcher(action)).matches()) {
                table.columns().remove(lower(matcher.group(1)));
                tableElement(table, matcher.group(2));
            } else if ((matcher = Pattern.compile("^RENAME (?:TO |AS )?([\\w.]+)$", Pattern.CASE_INSENSITIVE)
                    .matcher(action)).matches() && !upper.startsWith("RENAME COLUMN")
                    && !upper.startsWith("RENAME INDEX") && !upper.startsWith("RENAME KEY")) {
                tables.remove(key(script, table.name()));
                tables.put(key(script, matcher.group(1)), copy(table, simpleName(matcher.group(1))));
            }
        }
    }
}
